// Grants (or removes) the Cloud Admin Panel role. Run by the Firebase project owner only:
//   GOOGLE_APPLICATION_CREDENTIALS=service-account.json node scripts/grant-admin.mjs you@gmail.com
//   node scripts/grant-admin.mjs you@gmail.com --revoke
// Admin is a server-side custom claim. Access keys (e.g. "jimtest") can NEVER grant it.
import { initializeApp, applicationDefault } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";

const [email, flag] = process.argv.slice(2);
if (!email || !email.includes("@")) {
  console.error("Usage: node scripts/grant-admin.mjs <email> [--revoke]");
  process.exit(1);
}
initializeApp({ credential: applicationDefault() });
const auth = getAuth();
const user = await auth.getUserByEmail(email); // the user must have signed in to the app once
const claims = { ...(user.customClaims ?? {}) };
if (flag === "--revoke") delete claims.admin;
else claims.admin = true;
await auth.setCustomUserClaims(user.uid, claims);
await auth.revokeRefreshTokens(user.uid); // forces a fresh ID token carrying the new claim
console.log(`${flag === "--revoke" ? "Removed" : "Granted"} admin for ${email} (uid ${user.uid}). Sign out/in on the phone to refresh.`);
