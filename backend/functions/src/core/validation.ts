import { DEFAULT_PROVIDER_CONFIGS, ProviderConfigDoc, ProviderId } from "./types";

/** Small, dependency-free input validators for callable payloads (never trust the client). */

export function str(v: unknown, max = 500): string {
  return typeof v === "string" ? v.trim().slice(0, max) : "";
}

export function int(v: unknown, min: number, max: number, fallback: number): number {
  const n = typeof v === "number" ? v : typeof v === "string" ? Number(v) : NaN;
  if (!Number.isFinite(n)) return fallback;
  return Math.min(max, Math.max(min, Math.floor(n)));
}

export function bool(v: unknown, fallback = false): boolean {
  return typeof v === "boolean" ? v : fallback;
}

export function modelList(v: unknown): string[] {
  if (!Array.isArray(v)) return [];
  const out = v
    .filter((x): x is string => typeof x === "string")
    .map((x) => x.trim())
    .filter((x) => x.length > 0 && x.length <= 200 && !/\s/.test(x));
  return Array.from(new Set(out)).slice(0, 50);
}

/** Only https endpoints that look like OpenAI-compatible chat completions are accepted. */
export function validBaseUrl(v: unknown): string | null {
  const s = str(v, 400);
  if (!s) return null;
  let u: URL;
  try {
    u = new URL(s);
  } catch {
    return null;
  }
  if (u.protocol !== "https:") return null;
  if (!u.pathname.endsWith("/chat/completions")) return null;
  if (u.username || u.password) return null;
  return u.toString();
}

/** Merges an admin update into the current (or default) provider config. */
export function mergeProviderConfig(id: ProviderId, current: ProviderConfigDoc | null, patch: Record<string, unknown>): { ok: true; config: ProviderConfigDoc } | { ok: false; message: string } {
  const base: ProviderConfigDoc = { ...(current ?? DEFAULT_PROVIDER_CONFIGS[id]), id };
  const next: ProviderConfigDoc = { ...base };
  if (patch.displayName !== undefined) next.displayName = str(patch.displayName, 60) || base.displayName;
  if (patch.baseUrl !== undefined) {
    const url = validBaseUrl(patch.baseUrl);
    if (!url) return { ok: false, message: "baseUrl must be an https URL ending in /chat/completions." };
    next.baseUrl = url;
  }
  if (patch.enabled !== undefined) next.enabled = bool(patch.enabled, base.enabled);
  if (patch.models !== undefined) next.models = modelList(patch.models);
  if (patch.visionModels !== undefined) next.visionModels = modelList(patch.visionModels);
  if (patch.defaultModel !== undefined) next.defaultModel = str(patch.defaultModel, 200);
  if (patch.priority !== undefined) next.priority = int(patch.priority, 0, 99, base.priority);
  if (patch.maxOutputTokens !== undefined) next.maxOutputTokens = int(patch.maxOutputTokens, 64, 32768, base.maxOutputTokens);
  if (next.defaultModel && !next.models.includes(next.defaultModel) && !next.visionModels.includes(next.defaultModel)) {
    return { ok: false, message: "defaultModel must be one of the enabled models." };
  }
  if (next.enabled && next.models.length === 0 && next.visionModels.length === 0) {
    return { ok: false, message: "Add at least one model before enabling the provider." };
  }
  return { ok: true, config: next };
}
