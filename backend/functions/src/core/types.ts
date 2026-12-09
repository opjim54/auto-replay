/** Shared backend data model (Firestore documents). All timestamps are epoch milliseconds. */

export type ProviderId = "gemini" | "xkiro" | "groq" | "openrouter";

export const PROVIDER_IDS: readonly ProviderId[] = ["gemini", "xkiro", "groq", "openrouter"];

export type Badge = "FREE" | "PREMIUM";
export type UserStatus = "ACTIVE" | "SUSPENDED";

export interface Entitlement {
  /** Access to the admin-configured AI providers through the proxy. */
  premiumAi: boolean;
  providers: ProviderId[];
  /** Max proxied AI requests per UTC day (0 = blocked). */
  dailyRequestLimit: number;
  /** "ACCESS_KEY:<keyId>" or "ADMIN:<uid>". */
  grantedBy: string;
  grantedAt: number;
  /** Optional expiry of the entitlement itself (0 = none). */
  expiresAt: number;
}

export interface UserDoc {
  email: string;
  displayName: string;
  /** Premium is a BADGE only. Admin rights come exclusively from the `admin` custom claim. */
  badge: Badge;
  status: UserStatus;
  entitlement: Entitlement | null;
  createdAt: number;
  lastSeenAt: number;
  appVersion?: string;
}

export interface AccessKeyDoc {
  /** Full HMAC-SHA256(pepper, normalizedKey) hex. The raw key is never stored. */
  hash: string;
  label: string;
  active: boolean;
  /** 0 = unlimited. */
  maxRedemptions: number;
  redemptions: number;
  /** 0 = never expires. */
  expiresAt: number;
  providers: ProviderId[];
  dailyRequestLimit: number;
  createdAt: number;
  createdBy: string;
  revokedAt: number;
}

export interface ProviderConfigDoc {
  id: ProviderId;
  displayName: string;
  /** OpenAI-compatible chat/completions endpoint. */
  baseUrl: string;
  enabled: boolean;
  models: string[];
  visionModels: string[];
  defaultModel: string;
  /** Lower = preferred by clients. */
  priority: number;
  /** Hard cap on max_tokens forwarded upstream. */
  maxOutputTokens: number;
}

export interface ProviderKeyDoc {
  provider: ProviderId;
  label: string;
  /** Vault ciphertext ("v1:<iv>:<tag>:<ct>", base64 parts). */
  cipher: string;
  last4: string;
  active: boolean;
  createdAt: number;
  createdBy: string;
  revokedAt: number;
  rotatedFrom: string;
  uses: number;
  failures: number;
  lastUsedAt: number;
  lastError: string;
}

export interface UsageDayDoc {
  requests: number;
  promptTokens: number;
  completionTokens: number;
  byProvider: Partial<Record<ProviderId, number>>;
}

export const DEFAULT_PROVIDER_CONFIGS: Record<ProviderId, ProviderConfigDoc> = {
  gemini: {
    id: "gemini",
    displayName: "Gemini",
    baseUrl: "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
    enabled: false,
    models: [],
    visionModels: [],
    defaultModel: "",
    priority: 1,
    maxOutputTokens: 4096
  },
  xkiro: {
    id: "xkiro",
    displayName: "xKiro",
    baseUrl: "https://api.kiro.ai/v1/chat/completions",
    enabled: false,
    models: [],
    visionModels: [],
    defaultModel: "",
    priority: 2,
    maxOutputTokens: 4096
  },
  groq: {
    id: "groq",
    displayName: "Groq",
    baseUrl: "https://api.groq.com/openai/v1/chat/completions",
    enabled: false,
    models: [],
    visionModels: [],
    defaultModel: "",
    priority: 3,
    maxOutputTokens: 4096
  },
  openrouter: {
    id: "openrouter",
    displayName: "OpenRouter",
    baseUrl: "https://openrouter.ai/api/v1/chat/completions",
    enabled: false,
    models: [],
    visionModels: [],
    defaultModel: "",
    priority: 4,
    maxOutputTokens: 4096
  }
};

export function isProviderId(value: unknown): value is ProviderId {
  return typeof value === "string" && (PROVIDER_IDS as readonly string[]).includes(value);
}
