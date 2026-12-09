# JimPilot secure backend

Firebase Cloud Functions + Firestore for **Premium Access Keys**, **admin-managed AI provider keys**
(Gemini, xKiro, Groq, OpenRouter) and the **Cloud Admin Panel**. Provider keys are stored encrypted
on the server and are never sent to Android clients — premium users reach the providers only through
the authenticated `aiProxy`.

## One-time setup (project `gen-lang-client-0974217234`)

1. Firebase Console → **Authentication → Sign-in method → enable Google**. Upgrade the project to the
   Blaze plan (Cloud Functions needs it).
2. Create the two secrets (generate fresh random values — never commit them):
   ```bash
   cd backend
   openssl rand -base64 32 | firebase functions:secrets:set VAULT_KEY --data-file=-
   openssl rand -hex 32    | firebase functions:secrets:set ACCESS_KEY_PEPPER --data-file=-
   ```
3. Deploy:
   ```bash
   cd functions && npm install && npm test && cd ..
   firebase deploy --only functions:jimpilot,firestore
   ```
4. Sign in once in the app (Account → Premium Access → Sign in with Google), then make yourself admin:
   ```bash
   cd functions
   GOOGLE_APPLICATION_CREDENTIALS=/path/service-account.json npm run grant-admin -- you@gmail.com
   ```
   Sign out/in on the phone. The **Cloud Admin Panel** appears in Account.
5. In the Cloud Admin Panel: for each provider add models (enable it) and add at least one API key.
6. Create the access key **jimtest** in *Cloud Admin → Access Keys* (or
   `ACCESS_KEY_PEPPER=<same secret> npm run seed -- --access-key jimtest --label "Jim test"`).

## Endpoints

| Function | Type | Who | Purpose |
|---|---|---|---|
| `getEntitlement` | callable | signed-in user | badge, entitlement, today's usage, allowed providers/models (no keys), broadcasts |
| `redeemAccessKey` | callable | signed-in user | HMAC-verified redemption → **PREMIUM badge + AI entitlement only** |
| `adminApi` | callable | `admin` custom claim | users, premium, access keys, provider keys (add/revoke/rotate/test), providers, usage, errors, audit, broadcasts |
| `aiProxy` | HTTPS | premium user (Firebase ID token) | OpenAI-compatible `/v1/p/{provider}/chat/completions` |

## Security model

* Access keys are stored only as `HMAC-SHA256(ACCESS_KEY_PEPPER, key)`; 5 failed attempts/hour per account.
* A redeemed key sets `badge=PREMIUM` and an `entitlement`. Admin rights come **only** from the
  `admin` custom claim set by `grant-admin.mjs`; no code path lets a key set it.
* Provider keys: AES-256-GCM with `VAULT_KEY` (Secret Manager), document id bound as AAD; admins
  only ever see `••••last4`. Revoke / rotate at any time; rotation is atomic.
* Every proxied request re-checks: valid & non-revoked ID token, account ACTIVE, PREMIUM, not expired,
  provider in plan, provider enabled, model allow-listed, daily quota + 30 req/min burst limit.
  Request bodies are sanitized (no tools/streaming, capped `max_tokens`, inline images only).
* Suspending a user revokes their refresh tokens, so the proxy rejects them immediately.
* Firestore rules deny all direct client access.
* Optional hardening: enable App Check enforcement (`enforceAppCheck: true`) once App Check
  (Play Integrity) is configured for the Android app.

## Tests

`npm test` runs the core unit tests (key hashing/redemption, brute-force guard, vault, entitlement
checks, request sanitization, key rotation order, provider config validation).
