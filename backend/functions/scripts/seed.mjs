// Optional one-time seeding (the Admin Panel in the app can do all of this too):
//   ACCESS_KEY_PEPPER=<same value as the secret> node scripts/seed.mjs --access-key jimtest --label "Jim test key"
// Creates the four provider config documents (disabled until you add models + keys) and, if
// --access-key is given, the premium access key (stored only as an HMAC hash).
import { createHmac } from "node:crypto";
import { initializeApp, applicationDefault } from "firebase-admin/app";
import { getFirestore } from "firebase-admin/firestore";

const args = Object.fromEntries(
  process.argv.slice(2).reduce((acc, cur, i, arr) => (cur.startsWith("--") ? [...acc, [cur.slice(2), arr[i + 1]]] : acc), [])
);
initializeApp({ credential: applicationDefault() });
const db = getFirestore();
const now = Date.now();
const providers = {
  gemini: ["Gemini", "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", 1],
  xkiro: ["xKiro", "https://api.kiro.ai/v1/chat/completions", 2],
  groq: ["Groq", "https://api.groq.com/openai/v1/chat/completions", 3],
  openrouter: ["OpenRouter", "https://openrouter.ai/api/v1/chat/completions", 4]
};
for (const [id, [displayName, baseUrl, priority]] of Object.entries(providers)) {
  const ref = db.collection("providers").doc(id);
  if (!(await ref.get()).exists) {
    await ref.set({ id, displayName, baseUrl, enabled: false, models: [], visionModels: [], defaultModel: "", priority, maxOutputTokens: 4096 });
    console.log(`provider ${id} created (disabled — add models and a key in the Admin Panel)`);
  }
}
if (args["access-key"]) {
  const pepper = process.env.ACCESS_KEY_PEPPER ?? "";
  if (pepper.length < 16) throw new Error("Set ACCESS_KEY_PEPPER to the same value as the deployed secret");
  const normalized = String(args["access-key"]).normalize("NFKC").trim().toLowerCase();
  const hash = createHmac("sha256", pepper).update(normalized, "utf8").digest("hex");
  const keyId = hash.slice(0, 24);
  await db.collection("accessKeys").doc(keyId).set({
    hash, label: args.label ?? "Premium access key", active: true, maxRedemptions: Number(args.max ?? 0), redemptions: 0,
    expiresAt: 0, providers: ["gemini", "xkiro", "groq", "openrouter"], dailyRequestLimit: Number(args.limit ?? 300),
    createdAt: now, createdBy: "seed-script", revokedAt: 0
  }, { merge: true });
  console.log(`access key stored as ${keyId} (hash only)`);
}
