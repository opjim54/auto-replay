import { createCipheriv, createDecipheriv, randomBytes } from "node:crypto";

/**
 * Provider API keys are stored encrypted (AES-256-GCM) with a master key that lives only in Secret
 * Manager (VAULT_KEY). Firestore never holds a plaintext provider key and clients never receive one.
 */
export function parseVaultKey(base64Key: string): Buffer {
  const key = Buffer.from(String(base64Key ?? "").trim(), "base64");
  if (key.length !== 32) throw new Error("VAULT_KEY must be 32 random bytes, base64-encoded");
  return key;
}

export function encryptSecret(masterKey: Buffer, plaintext: string, keyLabel = ""): string {
  const iv = randomBytes(12);
  const cipher = createCipheriv("aes-256-gcm", masterKey, iv);
  cipher.setAAD(Buffer.from(`jimpilot-provider-key:${keyLabel}`, "utf8"));
  const ct = Buffer.concat([cipher.update(plaintext, "utf8"), cipher.final()]);
  const tag = cipher.getAuthTag();
  return ["v1", iv.toString("base64"), tag.toString("base64"), ct.toString("base64"), keyLabel].join(":");
}

export function decryptSecret(masterKey: Buffer, stored: string): string {
  const parts = String(stored ?? "").split(":");
  if (parts.length !== 5 || parts[0] !== "v1") throw new Error("Unsupported vault payload");
  const [, ivB64, tagB64, ctB64, keyLabel] = parts;
  const decipher = createDecipheriv("aes-256-gcm", masterKey, Buffer.from(ivB64, "base64"));
  decipher.setAAD(Buffer.from(`jimpilot-provider-key:${keyLabel}`, "utf8"));
  decipher.setAuthTag(Buffer.from(tagB64, "base64"));
  return Buffer.concat([decipher.update(Buffer.from(ctB64, "base64")), decipher.final()]).toString("utf8");
}

/** What admins see in the panel: never more than the last 4 characters. */
export function maskKey(key: string): string {
  const clean = String(key ?? "").trim();
  if (clean.length <= 4) return "••••";
  return `••••${clean.slice(-4)}`;
}

export function last4(key: string): string {
  const clean = String(key ?? "").trim();
  return clean.length <= 4 ? "" : clean.slice(-4);
}

export function validateProviderKey(raw: string): string | null {
  const k = String(raw ?? "").trim();
  if (k.length < 16) return "API key looks too short.";
  if (k.length > 512) return "API key is too long.";
  if (/\s/.test(k)) return "API key must not contain spaces.";
  return null;
}
