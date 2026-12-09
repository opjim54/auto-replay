import { ProviderConfigDoc, ProviderId, ProviderKeyDoc, UsageDayDoc, UserDoc, isProviderId } from "./types";

/** "/v1/p/groq/chat/completions" (any prefix such as "/aiProxy" is tolerated). */
export function parseProxyPath(path: string): ProviderId | null {
  const m = /\/v1\/p\/([a-z]+)\/chat\/completions\/?$/.exec(String(path ?? ""));
  return m && isProviderId(m[1]) ? m[1] : null;
}

export function utcDayKey(now: number): string {
  const d = new Date(now);
  const mm = String(d.getUTCMonth() + 1).padStart(2, "0");
  const dd = String(d.getUTCDate()).padStart(2, "0");
  return `${d.getUTCFullYear()}${mm}${dd}`;
}

export type AccessDenial =
  | "NO_ACCOUNT"
  | "SUSPENDED"
  | "NOT_PREMIUM"
  | "ENTITLEMENT_EXPIRED"
  | "PROVIDER_NOT_ALLOWED"
  | "PROVIDER_DISABLED"
  | "MODEL_NOT_ALLOWED"
  | "QUOTA_EXCEEDED";

export type AccessDecision = { ok: true } | { ok: false; reason: AccessDenial; httpStatus: number; message: string };

function deny(reason: AccessDenial, httpStatus: number, message: string): AccessDecision {
  return { ok: false, reason, httpStatus, message };
}

/**
 * Account-level entitlement check performed on EVERY proxied request (never trusted from the client).
 */
export function checkAccess(
  user: UserDoc | null,
  provider: ProviderConfigDoc | null,
  providerId: ProviderId,
  model: string,
  needsVision: boolean,
  usageToday: UsageDayDoc | null,
  now: number
): AccessDecision {
  if (!user) return deny("NO_ACCOUNT", 403, "No premium account found. Redeem an access key first.");
  if (user.status !== "ACTIVE") return deny("SUSPENDED", 403, "This account is suspended.");
  const ent = user.entitlement;
  if (user.badge !== "PREMIUM" || !ent || !ent.premiumAi) return deny("NOT_PREMIUM", 403, "Premium access is not active for this account.");
  if (ent.expiresAt > 0 && now >= ent.expiresAt) return deny("ENTITLEMENT_EXPIRED", 403, "Premium access has expired.");
  if (!ent.providers.includes(providerId)) return deny("PROVIDER_NOT_ALLOWED", 403, `Provider ${providerId} is not included in your plan.`);
  if (!provider || !provider.enabled) return deny("PROVIDER_DISABLED", 503, `Provider ${providerId} is currently disabled by the administrator.`);
  const allowed = needsVision ? provider.visionModels : [...provider.models, ...provider.visionModels];
  if (!model || !allowed.includes(model)) return deny("MODEL_NOT_ALLOWED", 403, `Model "${model}" is not enabled for ${provider.displayName}.`);
  const used = usageToday?.requests ?? 0;
  if (used >= ent.dailyRequestLimit) return deny("QUOTA_EXCEEDED", 429, `Daily limit reached (${ent.dailyRequestLimit} requests). Resets at 00:00 UTC.`);
  return { ok: true };
}

export interface SanitizedChatBody {
  model: string;
  messages: unknown[];
  temperature?: number;
  top_p?: number;
  max_tokens: number;
  needsVision: boolean;
}

const MAX_MESSAGES = 60;
const MAX_TEXT_CHARS = 120_000;
const MAX_IMAGES = 6;

/**
 * Only forwards the fields the app actually uses. Strips tools, function calls, streaming and any
 * other parameter a modified client could use to abuse the shared keys.
 */
export function sanitizeChatBody(body: unknown, maxOutputTokensCap: number): { ok: true; body: SanitizedChatBody } | { ok: false; message: string } {
  if (!body || typeof body !== "object") return { ok: false, message: "Body must be a JSON object." };
  const b = body as Record<string, unknown>;
  const model = typeof b.model === "string" ? b.model.trim() : "";
  if (!model || model.length > 200) return { ok: false, message: "A valid model is required." };
  if (!Array.isArray(b.messages) || b.messages.length === 0) return { ok: false, message: "messages must be a non-empty array." };
  if (b.messages.length > MAX_MESSAGES) return { ok: false, message: `At most ${MAX_MESSAGES} messages are allowed.` };

  let textChars = 0;
  let images = 0;
  const messages: unknown[] = [];
  for (const raw of b.messages) {
    if (!raw || typeof raw !== "object") return { ok: false, message: "Invalid message entry." };
    const m = raw as Record<string, unknown>;
    const role = m.role;
    if (role !== "system" && role !== "user" && role !== "assistant") return { ok: false, message: "Unsupported message role." };
    if (typeof m.content === "string") {
      textChars += m.content.length;
      messages.push({ role, content: m.content });
    } else if (Array.isArray(m.content)) {
      const parts: unknown[] = [];
      for (const p of m.content) {
        if (!p || typeof p !== "object") return { ok: false, message: "Invalid content part." };
        const part = p as Record<string, unknown>;
        if (part.type === "text" && typeof part.text === "string") {
          textChars += part.text.length;
          parts.push({ type: "text", text: part.text });
        } else if (part.type === "image_url" && part.image_url && typeof part.image_url === "object") {
          const url = (part.image_url as Record<string, unknown>).url;
          if (typeof url !== "string" || !url.startsWith("data:image/")) return { ok: false, message: "Only inline data:image URLs are accepted." };
          images += 1;
          parts.push({ type: "image_url", image_url: { url } });
        } else {
          return { ok: false, message: "Unsupported content part." };
        }
      }
      messages.push({ role, content: parts });
    } else {
      return { ok: false, message: "Message content must be text or parts." };
    }
  }
  if (textChars > MAX_TEXT_CHARS) return { ok: false, message: "Request text is too large." };
  if (images > MAX_IMAGES) return { ok: false, message: `At most ${MAX_IMAGES} images per request.` };

  const cap = Math.max(16, Math.floor(maxOutputTokensCap || 4096));
  const requested = typeof b.max_tokens === "number" && Number.isFinite(b.max_tokens) ? Math.floor(b.max_tokens) : cap;
  const out: SanitizedChatBody = {
    model,
    messages,
    max_tokens: Math.min(Math.max(16, requested), cap),
    needsVision: images > 0
  };
  if (typeof b.temperature === "number" && Number.isFinite(b.temperature)) out.temperature = Math.min(Math.max(b.temperature, 0), 2);
  if (typeof b.top_p === "number" && Number.isFinite(b.top_p)) out.top_p = Math.min(Math.max(b.top_p, 0), 1);
  return { ok: true, body: out };
}

export function upstreamPayload(s: SanitizedChatBody): Record<string, unknown> {
  const payload: Record<string, unknown> = { model: s.model, messages: s.messages, max_tokens: s.max_tokens, stream: false };
  if (s.temperature !== undefined) payload.temperature = s.temperature;
  if (s.top_p !== undefined) payload.top_p = s.top_p;
  return payload;
}

/** Healthiest keys first: fewer recent failures, then least used (spreads load across keys). */
export function orderKeys<T extends Pick<ProviderKeyDoc, "active" | "revokedAt" | "failures" | "uses">>(keys: Array<{ id: string; doc: T }>): Array<{ id: string; doc: T }> {
  return keys
    .filter((k) => k.doc.active && !(k.doc.revokedAt > 0))
    .sort((a, b) => (a.doc.failures - b.doc.failures) || (a.doc.uses - b.doc.uses) || a.id.localeCompare(b.id));
}

/** Upstream statuses where trying the NEXT key of the same provider makes sense. */
export function shouldTryNextKey(status: number): boolean {
  return status === 401 || status === 403 || status === 429 || status === 402 || status >= 500;
}

/** Statuses that mean the key itself is bad (counted as a key failure). */
export function isKeyFault(status: number): boolean {
  return status === 401 || status === 403 || status === 402;
}

export function extractUsage(json: unknown): { prompt: number; completion: number } {
  const u = (json as { usage?: { prompt_tokens?: unknown; completion_tokens?: unknown } } | null)?.usage;
  const n = (v: unknown) => (typeof v === "number" && Number.isFinite(v) ? Math.max(0, Math.floor(v)) : 0);
  return { prompt: n(u?.prompt_tokens), completion: n(u?.completion_tokens) };
}

/** Error body in OpenAI format so the app's existing error classifier understands it. */
export function openAiError(message: string, type: string, code: string): Record<string, unknown> {
  return { error: { message, type, code } };
}

/** Client view of a provider: everything needed to route, nothing secret. */
export function publicProviderView(p: ProviderConfigDoc, hasActiveKey: boolean) {
  return {
    id: p.id,
    displayName: p.displayName,
    enabled: p.enabled && hasActiveKey,
    models: p.models,
    visionModels: p.visionModels,
    defaultModel: p.defaultModel || p.models[0] || "",
    priority: p.priority,
    proxyPath: `/v1/p/${p.id}/chat/completions`
  };
}
