/**
 * JimPilot backend (Firebase Cloud Functions v2).
 *
 *  - getEntitlement   (callable)  : the signed-in user's badge, entitlement, usage and the provider
 *                                   catalog they may use — never any API key.
 *  - redeemAccessKey  (callable)  : validates an access key server-side (HMAC + pepper, brute-force
 *                                   guard) and grants the PREMIUM badge + AI-provider entitlement.
 *                                   It can never grant admin rights.
 *  - adminApi         (callable)  : Admin Panel backend. Requires the `admin` custom claim (set only
 *                                   by the project owner with scripts/grant-admin.mjs).
 *  - aiProxy          (https)     : OpenAI-compatible proxy. Verifies the Firebase ID token, checks the
 *                                   entitlement + quota on every request, then calls the provider with
 *                                   an admin key decrypted from the vault. Keys never leave the server.
 */
import { onCall, onRequest, HttpsError, CallableRequest } from "firebase-functions/v2/https";
import { setGlobalOptions } from "firebase-functions/v2";
import { defineSecret } from "firebase-functions/params";
import * as logger from "firebase-functions/logger";
import { initializeApp } from "firebase-admin/app";
import { getFirestore, FieldValue, Transaction, DocumentReference } from "firebase-admin/firestore";
import { getAuth } from "firebase-admin/auth";

import {
  AccessKeyDoc,
  DEFAULT_PROVIDER_CONFIGS,
  PROVIDER_IDS,
  ProviderConfigDoc,
  ProviderId,
  ProviderKeyDoc,
  UsageDayDoc,
  UserDoc,
  isProviderId
} from "./core/types";
import {
  AttemptWindow,
  attemptsBlocked,
  entitlementFromKey,
  evaluateRedemption,
  hashAccessKey,
  keyIdFromHash,
  mergeEntitlement,
  recordFailedAttempt,
  redemptionError,
  sanitizeProviders,
  validateNewAccessKey
} from "./core/accessKeys";
import { decryptSecret, encryptSecret, last4, maskKey, parseVaultKey, validateProviderKey } from "./core/vault";
import {
  checkAccess,
  extractUsage,
  isKeyFault,
  openAiError,
  orderKeys,
  parseProxyPath,
  publicProviderView,
  sanitizeChatBody,
  shouldTryNextKey,
  upstreamPayload,
  utcDayKey
} from "./core/proxy";
import { bool, int, mergeProviderConfig, str } from "./core/validation";

initializeApp();
setGlobalOptions({ region: "us-central1", maxInstances: 20 });

const db = getFirestore();
const ACCESS_KEY_PEPPER = defineSecret("ACCESS_KEY_PEPPER");
const VAULT_KEY = defineSecret("VAULT_KEY");

const MAX_KEYS_PER_REQUEST = 3;
const UPSTREAM_TIMEOUT_MS = 90_000;
const PER_MINUTE_LIMIT = 30;

// ---------------------------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------------------------

function requireAuth(request: CallableRequest<unknown>): { uid: string; email: string; name: string; isAdmin: boolean } {
  const auth = request.auth;
  if (!auth) throw new HttpsError("unauthenticated", "Sign in with Google first.");
  const token = auth.token as Record<string, unknown>;
  return {
    uid: auth.uid,
    email: typeof token.email === "string" ? token.email : "",
    name: typeof token.name === "string" ? token.name : "",
    isAdmin: token.admin === true
  };
}

function requireAdmin(request: CallableRequest<unknown>) {
  const who = requireAuth(request);
  if (!who.isAdmin) throw new HttpsError("permission-denied", "Administrator access required.");
  return who;
}

async function audit(actor: string, action: string, target: string, detail: Record<string, unknown> = {}): Promise<void> {
  try {
    await db.collection("audit").add({ at: Date.now(), actor, action, target, detail });
  } catch (e) {
    logger.warn("audit write failed", e as Error);
  }
}

async function loadProviderConfig(id: ProviderId): Promise<ProviderConfigDoc> {
  const snap = await db.collection("providers").doc(id).get();
  return snap.exists ? ({ ...DEFAULT_PROVIDER_CONFIGS[id], ...(snap.data() as Partial<ProviderConfigDoc>), id } as ProviderConfigDoc) : DEFAULT_PROVIDER_CONFIGS[id];
}

async function activeKeyCounts(): Promise<Record<string, number>> {
  const snap = await db.collection("providerKeys").where("active", "==", true).get();
  const out: Record<string, number> = {};
  snap.forEach((d) => {
    const p = (d.data() as ProviderKeyDoc).provider;
    out[p] = (out[p] ?? 0) + 1;
  });
  return out;
}

function usageRef(uid: string, day: string): DocumentReference {
  return db.collection("usage").doc(uid).collection("days").doc(day);
}

// ---------------------------------------------------------------------------------------------
// User callables
// ---------------------------------------------------------------------------------------------

export const getEntitlement = onCall({ enforceAppCheck: false }, async (request) => {
  const who = requireAuth(request);
  const now = Date.now();
  const data = (request.data ?? {}) as Record<string, unknown>;
  const userRef = db.collection("users").doc(who.uid);
  const snap = await userRef.get();
  let user = snap.exists ? (snap.data() as UserDoc) : null;
  if (!user) {
    user = { email: who.email, displayName: who.name, badge: "FREE", status: "ACTIVE", entitlement: null, createdAt: now, lastSeenAt: now };
    await userRef.set({ ...user, appVersion: str(data.appVersion, 40) });
  } else {
    await userRef.set({ lastSeenAt: now, email: who.email || user.email, appVersion: str(data.appVersion, 40) }, { merge: true });
  }

  const ent = user.entitlement;
  const active = user.status === "ACTIVE" && user.badge === "PREMIUM" && !!ent?.premiumAi && !(ent.expiresAt > 0 && now >= ent.expiresAt);
  const usage = (await usageRef(who.uid, utcDayKey(now)).get()).data() as UsageDayDoc | undefined;

  let providers: ReturnType<typeof publicProviderView>[] = [];
  if (active && ent) {
    const counts = await activeKeyCounts();
    const configs = await Promise.all(ent.providers.filter(isProviderId).map((id) => loadProviderConfig(id)));
    providers = configs.map((c) => publicProviderView(c, (counts[c.id] ?? 0) > 0)).filter((p) => p.enabled);
  }

  const broadcastsSnap = await db.collection("broadcasts").where("expiresAt", ">", now).orderBy("expiresAt", "desc").limit(10).get();
  const broadcasts = broadcastsSnap.docs.map((d) => ({ id: d.id, ...(d.data() as Record<string, unknown>) }));

  return {
    uid: who.uid,
    email: who.email,
    badge: active ? "PREMIUM" : "FREE",
    status: user.status,
    isAdmin: who.isAdmin,
    entitlement: active && ent
      ? { providers: ent.providers, dailyRequestLimit: ent.dailyRequestLimit, expiresAt: ent.expiresAt, grantedBy: ent.grantedBy.split(":")[0] }
      : null,
    usageToday: { requests: usage?.requests ?? 0, promptTokens: usage?.promptTokens ?? 0, completionTokens: usage?.completionTokens ?? 0 },
    providers,
    broadcasts,
    serverTime: now
  };
});

export const redeemAccessKey = onCall({ secrets: [ACCESS_KEY_PEPPER], enforceAppCheck: false }, async (request) => {
  const who = requireAuth(request);
  const raw = str((request.data as Record<string, unknown> | null)?.key, 200);
  if (!raw) throw new HttpsError("invalid-argument", "Enter an access key.");
  const now = Date.now();
  const hash = hashAccessKey(ACCESS_KEY_PEPPER.value(), raw);
  const keyId = keyIdFromHash(hash);

  const attemptsRef = db.collection("keyAttempts").doc(who.uid);
  const userRef = db.collection("users").doc(who.uid);
  const keyRef = db.collection("accessKeys").doc(keyId);
  const redemptionRef = keyRef.collection("redemptions").doc(who.uid);

  const result = await db.runTransaction(async (tx: Transaction) => {
    const [attSnap, userSnap, keySnap, redSnap] = await tx.getAll(attemptsRef, userRef, keyRef, redemptionRef);
    const attempts = attSnap.exists ? (attSnap.data() as AttemptWindow) : null;
    if (attemptsBlocked(attempts, now)) return redemptionError("TOO_MANY_ATTEMPTS");

    const user = userSnap.exists ? (userSnap.data() as UserDoc) : null;
    const key = keySnap.exists ? (keySnap.data() as AccessKeyDoc) : null;
    const decision = evaluateRedemption(key, hash, now, redSnap.exists, user?.status === "SUSPENDED");
    if (!decision.ok) {
      if (decision.error !== "ACCOUNT_SUSPENDED") tx.set(attemptsRef, recordFailedAttempt(attempts, now));
      return decision;
    }
    const entitlement = mergeEntitlement(user?.entitlement ?? null, entitlementFromKey(key as AccessKeyDoc, keyId, now), now);
    tx.set(
      userRef,
      {
        email: who.email || user?.email || "",
        displayName: who.name || user?.displayName || "",
        badge: "PREMIUM", // badge only — admin rights are a separate custom claim this function never touches
        status: user?.status ?? "ACTIVE",
        entitlement,
        createdAt: user?.createdAt ?? now,
        lastSeenAt: now
      },
      { merge: true }
    );
    if (!decision.alreadyRedeemed) {
      tx.update(keyRef, { redemptions: FieldValue.increment(1) });
      tx.set(redemptionRef, { at: now, email: who.email });
    }
    if (attSnap.exists) tx.delete(attemptsRef);
    return decision;
  });

  if (!result.ok) {
    await audit(who.uid, "ACCESS_KEY_REJECTED", keyId, { reason: result.error });
    return { ok: false, error: result.error, message: result.message };
  }
  await audit(who.uid, "ACCESS_KEY_REDEEMED", keyId, { email: who.email, again: result.alreadyRedeemed });
  return { ok: true, badge: "PREMIUM", message: result.alreadyRedeemed ? "Premium access is already active on this account." : "Premium access activated." };
});

// ---------------------------------------------------------------------------------------------
// Admin API (single callable, action-routed)
// ---------------------------------------------------------------------------------------------

type AdminHandler = (p: Record<string, unknown>, actor: { uid: string; email: string }) => Promise<unknown>;

const adminActions: Record<string, AdminHandler> = {
  async whoami(_p, actor) {
    return { uid: actor.uid, email: actor.email, isAdmin: true };
  },

  async listUsers(p) {
    const limit = int(p.limit, 1, 100, 50);
    let q = db.collection("users").orderBy("lastSeenAt", "desc").limit(limit);
    if (p.filter === "PREMIUM") q = db.collection("users").where("badge", "==", "PREMIUM").orderBy("lastSeenAt", "desc").limit(limit);
    const snap = await q.get();
    const uids = snap.docs.map((d) => d.id);
    const claims: Record<string, boolean> = {};
    if (uids.length > 0) {
      const res = await getAuth().getUsers(uids.map((uid) => ({ uid })));
      res.users.forEach((u) => (claims[u.uid] = u.customClaims?.admin === true));
    }
    const today = utcDayKey(Date.now());
    const usages = await Promise.all(uids.map((uid) => usageRef(uid, today).get()));
    return snap.docs.map((d, i) => {
      const u = d.data() as UserDoc;
      return {
        uid: d.id,
        email: u.email,
        displayName: u.displayName,
        badge: u.badge,
        status: u.status,
        isAdmin: claims[d.id] === true,
        entitlement: u.entitlement,
        lastSeenAt: u.lastSeenAt,
        createdAt: u.createdAt,
        appVersion: u.appVersion ?? "",
        requestsToday: (usages[i].data() as UsageDayDoc | undefined)?.requests ?? 0
      };
    });
  },

  async updateUser(p, actor) {
    const uid = str(p.uid, 128);
    if (!uid) throw new HttpsError("invalid-argument", "uid is required.");
    const ref = db.collection("users").doc(uid);
    const snap = await ref.get();
    if (!snap.exists) throw new HttpsError("not-found", "User not found.");
    const current = snap.data() as UserDoc;
    const patch: Record<string, unknown> = {};
    if (p.status === "ACTIVE" || p.status === "SUSPENDED") {
      patch.status = p.status;
      if (p.status === "SUSPENDED") await getAuth().revokeRefreshTokens(uid); // proxy rejects immediately
    }
    if (p.premium === false) {
      patch.badge = "FREE";
      patch.entitlement = null;
    } else if (p.premium === true || p.providers !== undefined || p.dailyRequestLimit !== undefined || p.expiresAt !== undefined) {
      const base = current.entitlement;
      patch.badge = "PREMIUM";
      patch.entitlement = {
        premiumAi: true,
        providers: p.providers !== undefined ? sanitizeProviders(p.providers) : base?.providers ?? [...PROVIDER_IDS],
        dailyRequestLimit: p.dailyRequestLimit !== undefined ? int(p.dailyRequestLimit, 0, 100_000, 300) : base?.dailyRequestLimit ?? 300,
        grantedBy: base?.grantedBy ?? `ADMIN:${actor.uid}`,
        grantedAt: base?.grantedAt ?? Date.now(),
        expiresAt: p.expiresAt !== undefined ? int(p.expiresAt, 0, Number.MAX_SAFE_INTEGER, 0) : base?.expiresAt ?? 0
      };
    }
    if (Object.keys(patch).length === 0) throw new HttpsError("invalid-argument", "Nothing to update.");
    await ref.set(patch, { merge: true });
    await audit(actor.uid, "USER_UPDATED", uid, patch);
    return { ok: true };
  },

  async listAccessKeys() {
    const snap = await db.collection("accessKeys").orderBy("createdAt", "desc").limit(100).get();
    return snap.docs.map((d) => {
      const k = d.data() as AccessKeyDoc;
      return {
        keyId: d.id, label: k.label, active: k.active && !(k.revokedAt > 0), redemptions: k.redemptions,
        maxRedemptions: k.maxRedemptions, expiresAt: k.expiresAt, providers: k.providers,
        dailyRequestLimit: k.dailyRequestLimit, createdAt: k.createdAt, revokedAt: k.revokedAt
      };
    });
  },

  async createAccessKey(p, actor) {
    const raw = str(p.key, 200);
    const err = validateNewAccessKey(raw);
    if (err) throw new HttpsError("invalid-argument", err);
    const hash = hashAccessKey(ACCESS_KEY_PEPPER.value(), raw);
    const keyId = keyIdFromHash(hash);
    const ref = db.collection("accessKeys").doc(keyId);
    const doc: AccessKeyDoc = {
      hash,
      label: str(p.label, 80) || "Premium access key",
      active: true,
      maxRedemptions: int(p.maxRedemptions, 0, 1_000_000, 0),
      redemptions: 0,
      expiresAt: int(p.expiresAt, 0, Number.MAX_SAFE_INTEGER, 0),
      providers: sanitizeProviders(p.providers),
      dailyRequestLimit: int(p.dailyRequestLimit, 0, 100_000, 300),
      createdAt: Date.now(),
      createdBy: actor.uid,
      revokedAt: 0
    };
    try {
      await ref.create(doc);
    } catch {
      throw new HttpsError("already-exists", "This access key already exists. Revoke it first or choose another key.");
    }
    await audit(actor.uid, "ACCESS_KEY_CREATED", keyId, { label: doc.label });
    return { ok: true, keyId };
  },

  async revokeAccessKey(p, actor) {
    const keyId = str(p.keyId, 64);
    if (!keyId) throw new HttpsError("invalid-argument", "keyId is required.");
    await db.collection("accessKeys").doc(keyId).set({ active: false, revokedAt: Date.now() }, { merge: true });
    let affected = 0;
    if (bool(p.revokeGrants)) {
      const users = await db.collection("users").where("entitlement.grantedBy", "==", `ACCESS_KEY:${keyId}`).get();
      const batch = db.batch();
      users.forEach((u) => {
        batch.set(u.ref, { badge: "FREE", entitlement: null }, { merge: true });
        affected++;
      });
      if (affected > 0) await batch.commit();
    }
    await audit(actor.uid, "ACCESS_KEY_REVOKED", keyId, { revokeGrants: bool(p.revokeGrants), affected });
    return { ok: true, affectedUsers: affected };
  },

  async listProviders() {
    const counts = await activeKeyCounts();
    const configs = await Promise.all(PROVIDER_IDS.map((id) => loadProviderConfig(id)));
    return configs.map((c) => ({ ...c, activeKeys: counts[c.id] ?? 0 }));
  },

  async updateProvider(p, actor) {
    const id = p.id;
    if (!isProviderId(id)) throw new HttpsError("invalid-argument", "Unknown provider.");
    const current = await loadProviderConfig(id);
    const merged = mergeProviderConfig(id, current, p);
    if (!merged.ok) throw new HttpsError("invalid-argument", merged.message);
    await db.collection("providers").doc(id).set(merged.config);
    await audit(actor.uid, "PROVIDER_UPDATED", id, { enabled: merged.config.enabled, models: merged.config.models.length });
    return merged.config;
  },

  async listProviderKeys(p) {
    let q = db.collection("providerKeys").orderBy("createdAt", "desc").limit(200);
    if (isProviderId(p.provider)) q = db.collection("providerKeys").where("provider", "==", p.provider).orderBy("createdAt", "desc").limit(200);
    const snap = await q.get();
    return snap.docs.map((d) => {
      const k = d.data() as ProviderKeyDoc;
      return {
        id: d.id, provider: k.provider, label: k.label, masked: k.last4 ? `••••${k.last4}` : "••••", active: k.active,
        createdAt: k.createdAt, revokedAt: k.revokedAt, uses: k.uses, failures: k.failures, lastUsedAt: k.lastUsedAt,
        lastError: k.lastError, rotatedFrom: k.rotatedFrom
      };
    });
  },

  async addProviderKey(p, actor) {
    if (!isProviderId(p.provider)) throw new HttpsError("invalid-argument", "Unknown provider.");
    const key = str(p.key, 600);
    const err = validateProviderKey(key);
    if (err) throw new HttpsError("invalid-argument", err);
    const vault = parseVaultKey(VAULT_KEY.value());
    const ref = db.collection("providerKeys").doc();
    const doc: ProviderKeyDoc = {
      provider: p.provider, label: str(p.label, 60) || `${p.provider} key`, cipher: encryptSecret(vault, key, ref.id),
      last4: last4(key), active: true, createdAt: Date.now(), createdBy: actor.uid, revokedAt: 0, rotatedFrom: "",
      uses: 0, failures: 0, lastUsedAt: 0, lastError: ""
    };
    await ref.set(doc);
    await audit(actor.uid, "PROVIDER_KEY_ADDED", ref.id, { provider: p.provider, masked: maskKey(key) });
    return { ok: true, id: ref.id, masked: maskKey(key) };
  },

  async revokeProviderKey(p, actor) {
    const id = str(p.id, 64);
    if (!id) throw new HttpsError("invalid-argument", "id is required.");
    await db.collection("providerKeys").doc(id).set({ active: false, revokedAt: Date.now() }, { merge: true });
    await audit(actor.uid, "PROVIDER_KEY_REVOKED", id);
    return { ok: true };
  },

  async rotateProviderKey(p, actor) {
    const id = str(p.id, 64);
    const key = str(p.key, 600);
    const err = validateProviderKey(key);
    if (!id) throw new HttpsError("invalid-argument", "id is required.");
    if (err) throw new HttpsError("invalid-argument", err);
    const oldRef = db.collection("providerKeys").doc(id);
    const old = await oldRef.get();
    if (!old.exists) throw new HttpsError("not-found", "Key not found.");
    const prev = old.data() as ProviderKeyDoc;
    const vault = parseVaultKey(VAULT_KEY.value());
    const newRef = db.collection("providerKeys").doc();
    const batch = db.batch();
    batch.set(newRef, {
      ...prev, cipher: encryptSecret(vault, key, newRef.id), last4: last4(key), active: true, createdAt: Date.now(),
      createdBy: actor.uid, revokedAt: 0, rotatedFrom: id, uses: 0, failures: 0, lastUsedAt: 0, lastError: ""
    } as ProviderKeyDoc);
    batch.set(oldRef, { active: false, revokedAt: Date.now() }, { merge: true });
    await batch.commit();
    await audit(actor.uid, "PROVIDER_KEY_ROTATED", id, { newId: newRef.id, masked: maskKey(key) });
    return { ok: true, id: newRef.id, masked: maskKey(key) };
  },

  async testProviderKey(p) {
    const id = str(p.id, 64);
    const snap = await db.collection("providerKeys").doc(id).get();
    if (!snap.exists) throw new HttpsError("not-found", "Key not found.");
    const k = snap.data() as ProviderKeyDoc;
    const cfg = await loadProviderConfig(k.provider);
    const model = str(p.model, 200) || cfg.defaultModel || cfg.models[0] || "";
    if (!model) throw new HttpsError("failed-precondition", "Configure at least one model for this provider first.");
    const secret = decryptSecret(parseVaultKey(VAULT_KEY.value()), k.cipher);
    const started = Date.now();
    const res = await fetch(cfg.baseUrl, {
      method: "POST",
      headers: upstreamHeaders(k.provider, secret),
      body: JSON.stringify({ model, messages: [{ role: "user", content: "Reply with only: OK" }], max_tokens: 16, stream: false }),
      signal: AbortSignal.timeout(30_000)
    });
    const text = await res.text();
    return { status: res.status, ok: res.ok, latencyMs: Date.now() - started, model, preview: res.ok ? "" : text.slice(0, 300) };
  },

  async usageSummary(p) {
    const days = int(p.days, 1, 31, 7);
    const now = Date.now();
    const keys = Array.from({ length: days }, (_, i) => utcDayKey(now - i * 86_400_000));
    const snaps = await Promise.all(keys.map((k) => db.collection("usageDaily").doc(k).get()));
    const daily = keys.map((k, i) => ({ day: k, ...((snaps[i].data() as UsageDayDoc | undefined) ?? { requests: 0, promptTokens: 0, completionTokens: 0, byProvider: {} }) }));
    const top = await db.collectionGroup("days").where("day", "==", keys[0]).orderBy("requests", "desc").limit(10).get();
    const topUsers = top.docs.map((d) => ({ uid: d.ref.parent.parent?.id ?? "", requests: (d.data() as UsageDayDoc).requests }));
    const keyCounts = await activeKeyCounts();
    return { daily, topUsers, activeKeys: keyCounts };
  },

  async listErrors(p) {
    const snap = await db.collection("errors").orderBy("at", "desc").limit(int(p.limit, 1, 200, 50)).get();
    return snap.docs.map((d) => ({ id: d.id, ...(d.data() as Record<string, unknown>) }));
  },

  async listAudit(p) {
    const snap = await db.collection("audit").orderBy("at", "desc").limit(int(p.limit, 1, 200, 50)).get();
    return snap.docs.map((d) => ({ id: d.id, ...(d.data() as Record<string, unknown>) }));
  },

  async sendBroadcast(p, actor) {
    const title = str(p.title, 120);
    const body = str(p.body, 1000);
    if (!title || !body) throw new HttpsError("invalid-argument", "Title and message are required.");
    const url = str(p.url, 400);
    if (url && !/^https:\/\//i.test(url)) throw new HttpsError("invalid-argument", "Link must start with https://");
    const now = Date.now();
    const ref = await db.collection("broadcasts").add({ title, body, url, sentAt: now, expiresAt: now + 24 * 3_600_000, sentBy: actor.uid });
    await audit(actor.uid, "BROADCAST_SENT", ref.id, { title });
    return { ok: true, id: ref.id };
  },

  async deleteBroadcast(p, actor) {
    const id = str(p.id, 64);
    if (!id) throw new HttpsError("invalid-argument", "id is required.");
    await db.collection("broadcasts").doc(id).delete();
    await audit(actor.uid, "BROADCAST_DELETED", id);
    return { ok: true };
  }
};

export const adminApi = onCall({ secrets: [ACCESS_KEY_PEPPER, VAULT_KEY], enforceAppCheck: false }, async (request) => {
  const actor = requireAdmin(request);
  const data = (request.data ?? {}) as Record<string, unknown>;
  const action = str(data.action, 60);
  const handler = adminActions[action];
  if (!handler) throw new HttpsError("invalid-argument", `Unknown admin action: ${action}`);
  const payload = (data.payload && typeof data.payload === "object" ? data.payload : {}) as Record<string, unknown>;
  try {
    return { result: await handler(payload, actor) };
  } catch (e) {
    if (e instanceof HttpsError) throw e;
    logger.error(`adminApi.${action} failed`, e as Error);
    throw new HttpsError("internal", `Admin action ${action} failed.`);
  }
});

// ---------------------------------------------------------------------------------------------
// AI proxy
// ---------------------------------------------------------------------------------------------

function upstreamHeaders(provider: ProviderId, apiKey: string): Record<string, string> {
  const h: Record<string, string> = { Authorization: `Bearer ${apiKey}`, "Content-Type": "application/json" };
  if (provider === "openrouter") {
    h["HTTP-Referer"] = "https://jimpilot.app";
    h["X-Title"] = "JimPilot";
  }
  return h;
}

/** Reserves one request in today's quota (and the per-minute burst limit) atomically. */
async function reserveQuota(uid: string, day: string, limit: number, providerId: ProviderId): Promise<{ ok: boolean; message: string }> {
  const ref = usageRef(uid, day);
  const minute = Math.floor(Date.now() / 60_000);
  return db.runTransaction(async (tx: Transaction) => {
    const snap = await tx.get(ref);
    const cur = (snap.data() ?? {}) as Partial<UsageDayDoc> & { minute?: number; minuteCount?: number };
    const requests = cur.requests ?? 0;
    if (requests >= limit) return { ok: false, message: `Daily limit reached (${limit} requests). Resets at 00:00 UTC.` };
    const minuteCount = cur.minute === minute ? cur.minuteCount ?? 0 : 0;
    if (minuteCount >= PER_MINUTE_LIMIT) return { ok: false, message: "Too many requests per minute. Slow down." };
    tx.set(
      ref,
      {
        day,
        requests: FieldValue.increment(1),
        minute,
        minuteCount: minuteCount + 1,
        byProvider: { [providerId]: FieldValue.increment(1) }
      },
      { merge: true }
    );
    return { ok: true, message: "" };
  });
}

async function recordProxyResult(uid: string, day: string, providerId: ProviderId, ok: boolean, tokens: { prompt: number; completion: number }) {
  const batch = db.batch();
  if (ok) {
    batch.set(usageRef(uid, day), { promptTokens: FieldValue.increment(tokens.prompt), completionTokens: FieldValue.increment(tokens.completion) }, { merge: true });
    batch.set(
      db.collection("usageDaily").doc(day),
      {
        requests: FieldValue.increment(1),
        promptTokens: FieldValue.increment(tokens.prompt),
        completionTokens: FieldValue.increment(tokens.completion),
        byProvider: { [providerId]: FieldValue.increment(1) }
      },
      { merge: true }
    );
  } else {
    // Refund the reserved request: a request that never reached a working provider is not billed.
    batch.set(usageRef(uid, day), { requests: FieldValue.increment(-1), byProvider: { [providerId]: FieldValue.increment(-1) } }, { merge: true });
  }
  await batch.commit();
}

export const aiProxy = onRequest(
  { secrets: [VAULT_KEY], timeoutSeconds: 120, memory: "512MiB", concurrency: 40, cors: false },
  async (req, res) => {
    if (req.method !== "POST") {
      res.status(405).json(openAiError("Method not allowed", "invalid_request_error", "method_not_allowed"));
      return;
    }
    const providerId = parseProxyPath(req.path);
    if (!providerId) {
      res.status(404).json(openAiError("Unknown proxy route", "invalid_request_error", "not_found"));
      return;
    }
    const header = String(req.headers.authorization ?? "");
    const idToken = header.startsWith("Bearer ") ? header.slice(7).trim() : "";
    let uid = "";
    try {
      uid = (await getAuth().verifyIdToken(idToken, true)).uid;
    } catch {
      res.status(401).json(openAiError("Sign-in expired or invalid. Sign in again in the app.", "authentication_error", "invalid_token"));
      return;
    }

    const now = Date.now();
    const day = utcDayKey(now);
    const [userSnap, provider, usageSnap] = await Promise.all([
      db.collection("users").doc(uid).get(),
      loadProviderConfig(providerId),
      usageRef(uid, day).get()
    ]);
    const user = userSnap.exists ? (userSnap.data() as UserDoc) : null;

    const sanitized = sanitizeChatBody(req.body, provider.maxOutputTokens);
    if (!sanitized.ok) {
      res.status(400).json(openAiError(sanitized.message, "invalid_request_error", "bad_request"));
      return;
    }
    const access = checkAccess(user, provider, providerId, sanitized.body.model, sanitized.body.needsVision, (usageSnap.data() as UsageDayDoc | undefined) ?? null, now);
    if (!access.ok) {
      const type = access.httpStatus === 429 ? "rate_limit_error" : "permission_error";
      res.status(access.httpStatus).json(openAiError(access.message, type, access.reason.toLowerCase()));
      return;
    }
    const reserved = await reserveQuota(uid, day, user!.entitlement!.dailyRequestLimit, providerId);
    if (!reserved.ok) {
      res.status(429).json(openAiError(reserved.message, "rate_limit_error", "quota_exceeded"));
      return;
    }

    const keySnap = await db.collection("providerKeys").where("provider", "==", providerId).where("active", "==", true).get();
    const keys = orderKeys(keySnap.docs.map((d) => ({ id: d.id, doc: d.data() as ProviderKeyDoc }))).slice(0, MAX_KEYS_PER_REQUEST);
    if (keys.length === 0) {
      await recordProxyResult(uid, day, providerId, false, { prompt: 0, completion: 0 });
      res.status(503).json(openAiError(`No active ${provider.displayName} key is configured by the administrator.`, "api_error", "no_provider_key"));
      return;
    }

    const vault = parseVaultKey(VAULT_KEY.value());
    const payload = JSON.stringify(upstreamPayload(sanitized.body));
    let lastStatus = 502;
    let lastBody = "";
    for (const k of keys) {
      let status = 0;
      let text = "";
      try {
        const secret = decryptSecret(vault, k.doc.cipher);
        const upstream = await fetch(provider.baseUrl, {
          method: "POST",
          headers: upstreamHeaders(providerId, secret),
          body: payload,
          signal: AbortSignal.timeout(UPSTREAM_TIMEOUT_MS)
        });
        status = upstream.status;
        text = await upstream.text();
      } catch (e) {
        status = 504;
        text = JSON.stringify(openAiError(`Upstream ${provider.displayName} did not respond`, "api_error", "upstream_timeout"));
        logger.warn("upstream fetch failed", { provider: providerId, key: k.id, error: (e as Error).message });
      }

      if (status >= 200 && status < 300) {
        let json: unknown = null;
        try {
          json = JSON.parse(text);
        } catch {
          status = 502;
        }
        if (json) {
          const tokens = extractUsage(json);
          await Promise.all([
            recordProxyResult(uid, day, providerId, true, tokens),
            db.collection("providerKeys").doc(k.id).set({ uses: FieldValue.increment(1), lastUsedAt: now, failures: 0, lastError: "" }, { merge: true })
          ]);
          res.status(200).json(json);
          return;
        }
      }

      lastStatus = status;
      lastBody = text;
      await db.collection("providerKeys").doc(k.id).set(
        { failures: isKeyFault(status) ? FieldValue.increment(1) : FieldValue.increment(0), lastError: `HTTP ${status}`, lastUsedAt: now },
        { merge: true }
      );
      await db.collection("errors").add({ at: now, uid, provider: providerId, model: sanitized.body.model, status, keyId: k.id, message: text.slice(0, 300) });
      if (!shouldTryNextKey(status)) break;
    }

    await recordProxyResult(uid, day, providerId, false, { prompt: 0, completion: 0 });
    // Pass the upstream error through in OpenAI format (never any key material).
    let body: unknown;
    if (isKeyFault(lastStatus)) {
      // Never echo key-related upstream messages (some providers include a masked key fragment).
      body = openAiError(`${provider.displayName} rejected the shared key — the administrator has been notified.`, "api_error", "provider_key_error");
      lastStatus = 503;
    } else {
      try {
        body = JSON.parse(lastBody);
      } catch {
        body = openAiError(`${provider.displayName} error (HTTP ${lastStatus})`, "api_error", "upstream_error");
      }
    }
    res.status(lastStatus >= 400 ? lastStatus : 502).json(body);
  }
);
