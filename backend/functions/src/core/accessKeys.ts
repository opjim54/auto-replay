import { createHmac, timingSafeEqual } from "node:crypto";
import { AccessKeyDoc, Entitlement, PROVIDER_IDS, ProviderId, isProviderId } from "./types";

/** Keys are case-insensitive and whitespace-tolerant ("  JimTest " == "jimtest"). */
export function normalizeAccessKey(raw: string): string {
  return String(raw ?? "").normalize("NFKC").trim().toLowerCase();
}

/** Validates the SHAPE of a key the admin wants to create (not whether it exists). */
export function validateNewAccessKey(raw: string): string | null {
  const key = normalizeAccessKey(raw);
  if (key.length < 6) return "Access key must be at least 6 characters.";
  if (key.length > 128) return "Access key must be at most 128 characters.";
  if (!/^[\p{L}\p{N}._\-]+$/u.test(key)) return "Access key may only contain letters, digits, dot, dash and underscore.";
  return null;
}

/** HMAC with a server-only pepper: a leaked database cannot be brute-forced offline without the secret. */
export function hashAccessKey(pepper: string, raw: string): string {
  if (!pepper || pepper.length < 16) throw new Error("ACCESS_KEY_PEPPER secret is missing or too short");
  return createHmac("sha256", pepper).update(normalizeAccessKey(raw), "utf8").digest("hex");
}

/** Document id derived from the hash (lookup without scanning; still reveals nothing about the key). */
export function keyIdFromHash(hash: string): string {
  return hash.slice(0, 24);
}

export function hashesEqual(a: string, b: string): boolean {
  const ba = Buffer.from(a, "hex");
  const bb = Buffer.from(b, "hex");
  return ba.length === bb.length && ba.length > 0 && timingSafeEqual(ba, bb);
}

export type RedemptionError =
  | "NOT_FOUND"
  | "REVOKED"
  | "EXPIRED"
  | "EXHAUSTED"
  | "ACCOUNT_SUSPENDED"
  | "TOO_MANY_ATTEMPTS";

export type RedemptionDecision =
  | { ok: true; alreadyRedeemed: boolean }
  | { ok: false; error: RedemptionError; message: string };

const MESSAGES: Record<RedemptionError, string> = {
  NOT_FOUND: "This access key is not valid.",
  REVOKED: "This access key has been revoked.",
  EXPIRED: "This access key has expired.",
  EXHAUSTED: "This access key has reached its redemption limit.",
  ACCOUNT_SUSPENDED: "This account is suspended. Contact the administrator.",
  TOO_MANY_ATTEMPTS: "Too many invalid attempts. Try again later."
};

export function redemptionError(error: RedemptionError): RedemptionDecision {
  return { ok: false, error, message: MESSAGES[error] };
}

/**
 * Decides whether [key] can be redeemed by a user. Pure: the caller loads the documents inside a
 * Firestore transaction and applies the result atomically.
 */
export function evaluateRedemption(
  key: AccessKeyDoc | null,
  candidateHash: string,
  now: number,
  alreadyRedeemedByUser: boolean,
  userSuspended: boolean
): RedemptionDecision {
  if (userSuspended) return redemptionError("ACCOUNT_SUSPENDED");
  if (!key || !hashesEqual(key.hash, candidateHash)) return redemptionError("NOT_FOUND");
  if (!key.active || key.revokedAt > 0) return redemptionError("REVOKED");
  if (key.expiresAt > 0 && now >= key.expiresAt) return redemptionError("EXPIRED");
  if (alreadyRedeemedByUser) return { ok: true, alreadyRedeemed: true };
  if (key.maxRedemptions > 0 && key.redemptions >= key.maxRedemptions) return redemptionError("EXHAUSTED");
  return { ok: true, alreadyRedeemed: false };
}

/**
 * The entitlement an access key grants: Premium AI provider access ONLY. It deliberately has no
 * field that could carry admin rights — admin is a separate, server-side custom claim.
 */
export function entitlementFromKey(key: AccessKeyDoc, keyId: string, now: number): Entitlement {
  const providers = (key.providers ?? []).filter(isProviderId);
  return {
    premiumAi: true,
    providers: providers.length > 0 ? providers : [...PROVIDER_IDS],
    dailyRequestLimit: Math.max(0, Math.floor(key.dailyRequestLimit || 300)),
    grantedBy: `ACCESS_KEY:${keyId}`,
    grantedAt: now,
    expiresAt: key.expiresAt > 0 ? key.expiresAt : 0
  };
}

export function sanitizeProviders(value: unknown): ProviderId[] {
  if (!Array.isArray(value)) return [...PROVIDER_IDS];
  const out = value.filter(isProviderId);
  return out.length > 0 ? Array.from(new Set(out)) : [...PROVIDER_IDS];
}

/** Sliding-window brute-force guard for key redemption (per user). */
export interface AttemptWindow {
  windowStart: number;
  failures: number;
}

export const MAX_FAILED_ATTEMPTS = 5;
export const ATTEMPT_WINDOW_MS = 60 * 60 * 1000;

export function attemptsBlocked(w: AttemptWindow | null, now: number): boolean {
  if (!w) return false;
  if (now - w.windowStart >= ATTEMPT_WINDOW_MS) return false;
  return w.failures >= MAX_FAILED_ATTEMPTS;
}

export function recordFailedAttempt(w: AttemptWindow | null, now: number): AttemptWindow {
  if (!w || now - w.windowStart >= ATTEMPT_WINDOW_MS) return { windowStart: now, failures: 1 };
  return { windowStart: w.windowStart, failures: w.failures + 1 };
}

/**
 * Combines a newly granted entitlement with an existing one so redeeming a key never DOWNGRADES a
 * user (e.g. an admin already granted more providers or a higher limit).
 */
export function mergeEntitlement(existing: Entitlement | null, incoming: Entitlement, now: number): Entitlement {
  if (!existing || !existing.premiumAi || (existing.expiresAt > 0 && existing.expiresAt <= now)) return incoming;
  const providers = Array.from(new Set([...existing.providers, ...incoming.providers])) as ProviderId[];
  const expiresAt = existing.expiresAt === 0 || incoming.expiresAt === 0 ? 0 : Math.max(existing.expiresAt, incoming.expiresAt);
  return {
    premiumAi: true,
    providers,
    dailyRequestLimit: Math.max(existing.dailyRequestLimit, incoming.dailyRequestLimit),
    grantedBy: existing.grantedBy.startsWith("ADMIN:") ? existing.grantedBy : incoming.grantedBy,
    grantedAt: existing.grantedAt,
    expiresAt
  };
}
