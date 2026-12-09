import { test } from "node:test";
import assert from "node:assert/strict";
import { randomBytes } from "node:crypto";

import {
  attemptsBlocked,
  entitlementFromKey,
  evaluateRedemption,
  hashAccessKey,
  keyIdFromHash,
  mergeEntitlement,
  normalizeAccessKey,
  recordFailedAttempt,
  validateNewAccessKey,
  MAX_FAILED_ATTEMPTS
} from "../src/core/accessKeys";
import { decryptSecret, encryptSecret, maskKey, parseVaultKey, validateProviderKey } from "../src/core/vault";
import {
  checkAccess,
  extractUsage,
  orderKeys,
  parseProxyPath,
  publicProviderView,
  sanitizeChatBody,
  shouldTryNextKey,
  upstreamPayload,
  utcDayKey
} from "../src/core/proxy";
import { mergeProviderConfig, validBaseUrl } from "../src/core/validation";
import { AccessKeyDoc, DEFAULT_PROVIDER_CONFIGS, ProviderConfigDoc, UserDoc } from "../src/core/types";

const PEPPER = "test-pepper-0123456789-abcdefghij";
const NOW = Date.UTC(2026, 11, 9, 12, 0, 0);

function keyDoc(over: Partial<AccessKeyDoc> = {}): AccessKeyDoc {
  return {
    hash: hashAccessKey(PEPPER, "jimtest"),
    label: "Jim test key",
    active: true,
    maxRedemptions: 0,
    redemptions: 0,
    expiresAt: 0,
    providers: ["gemini", "xkiro", "groq", "openrouter"],
    dailyRequestLimit: 300,
    createdAt: NOW - 1000,
    createdBy: "admin",
    revokedAt: 0,
    ...over
  };
}

function premiumUser(over: Partial<UserDoc> = {}): UserDoc {
  return {
    email: "u@example.com",
    displayName: "U",
    badge: "PREMIUM",
    status: "ACTIVE",
    entitlement: { premiumAi: true, providers: ["groq"], dailyRequestLimit: 10, grantedBy: "ACCESS_KEY:x", grantedAt: NOW, expiresAt: 0 },
    createdAt: NOW,
    lastSeenAt: NOW,
    ...over
  };
}

const GROQ: ProviderConfigDoc = { ...DEFAULT_PROVIDER_CONFIGS.groq, enabled: true, models: ["llama-x"], visionModels: ["llama-vision"] };

test("access keys are normalized, peppered and never stored raw", () => {
  assert.equal(normalizeAccessKey("  JimTest "), "jimtest");
  const h1 = hashAccessKey(PEPPER, "jimtest");
  const h2 = hashAccessKey(PEPPER, " JIMTEST");
  assert.equal(h1, h2);
  assert.notEqual(h1, hashAccessKey(PEPPER + "x", "jimtest"), "different pepper -> different hash");
  assert.ok(!h1.includes("jimtest"));
  assert.equal(keyIdFromHash(h1).length, 24);
  assert.throws(() => hashAccessKey("short", "jimtest"), /PEPPER/);
});

test("new access key shape validation", () => {
  assert.equal(validateNewAccessKey("jimtest"), null);
  assert.match(String(validateNewAccessKey("abc")), /at least 6/);
  assert.match(String(validateNewAccessKey("has space")), /only contain/);
});

test("redemption: valid, wrong, revoked, expired, exhausted, suspended, repeat", () => {
  const good = hashAccessKey(PEPPER, "jimtest");
  assert.deepEqual(evaluateRedemption(keyDoc(), good, NOW, false, false), { ok: true, alreadyRedeemed: false });
  const wrong = evaluateRedemption(keyDoc(), hashAccessKey(PEPPER, "jimtest2"), NOW, false, false);
  assert.equal(wrong.ok, false);
  assert.equal(evaluateRedemption(null, good, NOW, false, false).ok, false);
  assert.deepEqual((evaluateRedemption(keyDoc({ active: false }), good, NOW, false, false) as { error: string }).error, "REVOKED");
  assert.deepEqual((evaluateRedemption(keyDoc({ expiresAt: NOW - 1 }), good, NOW, false, false) as { error: string }).error, "EXPIRED");
  assert.deepEqual((evaluateRedemption(keyDoc({ maxRedemptions: 2, redemptions: 2 }), good, NOW, false, false) as { error: string }).error, "EXHAUSTED");
  assert.deepEqual((evaluateRedemption(keyDoc(), good, NOW, false, true) as { error: string }).error, "ACCOUNT_SUSPENDED");
  // A user who already redeemed an exhausted key keeps access (idempotent re-activation on a new device).
  assert.deepEqual(evaluateRedemption(keyDoc({ maxRedemptions: 1, redemptions: 1 }), good, NOW, true, false), { ok: true, alreadyRedeemed: true });
});

test("access key grants PREMIUM AI entitlement only — never admin", () => {
  const ent = entitlementFromKey(keyDoc(), "kid", NOW);
  assert.equal(ent.premiumAi, true);
  assert.deepEqual(ent.providers, ["gemini", "xkiro", "groq", "openrouter"]);
  assert.equal(ent.grantedBy, "ACCESS_KEY:kid");
  assert.ok(!("admin" in ent) && !("isAdmin" in ent) && !("roles" in ent), "entitlement carries no admin field");
});

test("redeeming never downgrades an existing richer entitlement", () => {
  const existing = { premiumAi: true, providers: ["gemini" as const], dailyRequestLimit: 5000, grantedBy: "ADMIN:a", grantedAt: 1, expiresAt: 0 };
  const merged = mergeEntitlement(existing, entitlementFromKey(keyDoc({ providers: ["groq"], dailyRequestLimit: 100 }), "k", NOW), NOW);
  assert.deepEqual(merged.providers.sort(), ["gemini", "groq"]);
  assert.equal(merged.dailyRequestLimit, 5000);
  assert.equal(merged.grantedBy, "ADMIN:a");
});

test("brute-force guard blocks after max failures within the window", () => {
  let w = null as ReturnType<typeof recordFailedAttempt> | null;
  for (let i = 0; i < MAX_FAILED_ATTEMPTS; i++) w = recordFailedAttempt(w, NOW + i);
  assert.equal(attemptsBlocked(w, NOW + 10), true);
  assert.equal(attemptsBlocked(w, NOW + 61 * 60 * 1000), false, "window expires");
});

test("vault round-trip, tamper detection and masking", () => {
  const master = parseVaultKey(randomBytes(32).toString("base64"));
  const secret = "gsk_live_1234567890abcdefWXYZ";
  const enc = encryptSecret(master, secret, "doc1");
  assert.ok(!enc.includes(secret));
  assert.equal(decryptSecret(master, enc), secret);
  const parts = enc.split(":");
  parts[4] = "doc2"; // moved to another document -> AAD mismatch
  assert.throws(() => decryptSecret(master, parts.join(":")));
  assert.throws(() => decryptSecret(parseVaultKey(randomBytes(32).toString("base64")), enc));
  assert.equal(maskKey(secret), "••••WXYZ");
  assert.throws(() => parseVaultKey("tooshort"));
  assert.match(String(validateProviderKey("abc")), /short/);
  assert.equal(validateProviderKey(secret), null);
});

test("proxy routing and per-request entitlement checks", () => {
  assert.equal(parseProxyPath("/v1/p/groq/chat/completions"), "groq");
  assert.equal(parseProxyPath("/aiProxy/v1/p/openrouter/chat/completions"), "openrouter");
  assert.equal(parseProxyPath("/v1/p/evil/chat/completions"), null);
  assert.equal(utcDayKey(NOW), "20261209");

  assert.equal(checkAccess(premiumUser(), GROQ, "groq", "llama-x", false, null, NOW).ok, true);
  const denials: Array<[string, ReturnType<typeof checkAccess>]> = [
    ["NO_ACCOUNT", checkAccess(null, GROQ, "groq", "llama-x", false, null, NOW)],
    ["SUSPENDED", checkAccess(premiumUser({ status: "SUSPENDED" }), GROQ, "groq", "llama-x", false, null, NOW)],
    ["NOT_PREMIUM", checkAccess(premiumUser({ badge: "FREE" }), GROQ, "groq", "llama-x", false, null, NOW)],
    ["PROVIDER_NOT_ALLOWED", checkAccess(premiumUser(), { ...GROQ, id: "gemini" }, "gemini", "llama-x", false, null, NOW)],
    ["PROVIDER_DISABLED", checkAccess(premiumUser(), { ...GROQ, enabled: false }, "groq", "llama-x", false, null, NOW)],
    ["MODEL_NOT_ALLOWED", checkAccess(premiumUser(), GROQ, "groq", "gpt-paid", false, null, NOW)],
    ["MODEL_NOT_ALLOWED", checkAccess(premiumUser(), GROQ, "groq", "llama-x", true, null, NOW)],
    ["QUOTA_EXCEEDED", checkAccess(premiumUser(), GROQ, "groq", "llama-x", false, { requests: 10, promptTokens: 0, completionTokens: 0, byProvider: {} }, NOW)],
    ["ENTITLEMENT_EXPIRED", checkAccess(premiumUser({ entitlement: { ...premiumUser().entitlement!, expiresAt: NOW - 1 } }), GROQ, "groq", "llama-x", false, null, NOW)]
  ];
  for (const [reason, d] of denials) {
    assert.equal(d.ok, false, reason);
    assert.equal((d as { reason: string }).reason, reason);
  }
  assert.equal((denials[7][1] as { httpStatus: number }).httpStatus, 429);
});

test("request sanitization strips tools/streaming and caps tokens", () => {
  const r = sanitizeChatBody(
    {
      model: "llama-x",
      stream: true,
      tools: [{ type: "function" }],
      max_tokens: 999999,
      temperature: 9,
      messages: [
        { role: "system", content: "sys" },
        { role: "user", content: [{ type: "text", text: "hi" }, { type: "image_url", image_url: { url: "data:image/jpeg;base64,AAAA" } }] }
      ]
    },
    4096
  );
  assert.equal(r.ok, true);
  assert.ok(r.ok);
  const body = r.body;
  assert.equal(body.max_tokens, 4096);
  assert.equal(body.temperature, 2);
  assert.equal(body.needsVision, true);
  const up = upstreamPayload(body);
  assert.equal(up.stream, false);
  assert.ok(!("tools" in up));
  assert.equal(sanitizeChatBody({ model: "m", messages: [{ role: "tool", content: "x" }] }, 100).ok, false);
  assert.equal(sanitizeChatBody({ model: "m", messages: [{ role: "user", content: [{ type: "image_url", image_url: { url: "https://evil/x.png" } }] }] }, 100).ok, false);
  assert.equal(sanitizeChatBody({ messages: [] }, 100).ok, false);
});

test("key rotation order and retry policy", () => {
  const ordered = orderKeys([
    { id: "b", doc: { active: true, revokedAt: 0, failures: 0, uses: 9 } },
    { id: "a", doc: { active: true, revokedAt: 0, failures: 2, uses: 0 } },
    { id: "c", doc: { active: true, revokedAt: 0, failures: 0, uses: 1 } },
    { id: "r", doc: { active: false, revokedAt: 5, failures: 0, uses: 0 } }
  ]);
  assert.deepEqual(ordered.map((k) => k.id), ["c", "b", "a"]);
  assert.equal(shouldTryNextKey(429), true);
  assert.equal(shouldTryNextKey(401), true);
  assert.equal(shouldTryNextKey(400), false);
  assert.deepEqual(extractUsage({ usage: { prompt_tokens: 12, completion_tokens: 3 } }), { prompt: 12, completion: 3 });
});

test("client provider view never contains secrets", () => {
  const view = publicProviderView(GROQ, true);
  const json = JSON.stringify(view);
  assert.ok(!/key|secret|cipher/i.test(Object.keys(view).join(",")));
  assert.ok(json.includes("/v1/p/groq/chat/completions"));
  assert.equal(publicProviderView(GROQ, false).enabled, false, "provider without an active key is hidden");
});

test("admin provider config validation", () => {
  assert.equal(validBaseUrl("http://api.groq.com/openai/v1/chat/completions"), null, "https only");
  assert.equal(validBaseUrl("https://user:pw@x.com/v1/chat/completions"), null);
  const ok = mergeProviderConfig("groq", null, { enabled: true, models: ["a", "a", "bad model"], defaultModel: "a" });
  assert.equal(ok.ok, true);
  assert.deepEqual((ok as { config: ProviderConfigDoc }).config.models, ["a"]);
  assert.equal(mergeProviderConfig("groq", null, { enabled: true }).ok, false, "cannot enable without models");
  assert.equal(mergeProviderConfig("groq", null, { models: ["a"], defaultModel: "b" }).ok, false);
});
