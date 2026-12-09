# JimPilot v3.0 — Implementation Report

> Scope: Google Drive backup/restore completion, configuration-freshness bug, AI character engine,
> assistant identity, group member personalization, secure Premium Access Key + admin provider-key
> sharing (new backend), Cloud Admin Panel, security fixes, new logo. v2.0 report kept at the end.

## 1. Root causes of the reported problems

| Symptom | Root cause found in the code |
|---|---|
| AI keeps chatting with the **old** notes/character after an edit | (a) `ReplyPipeline` cached `lastPersonality` per chat for 20 min and reused it whenever no strong keyword signal existed — switching *to* Friendly (or any non-keyword case) kept the old character. (b) The prompt showed the AI's last replies (written in the old style) both in the transcript and in "RECENT REPLIES", and models continue the voice they see. (c) A reply already being generated/delayed when you saved settings was sent with the old configuration. |
| Selecting a character doesn't change the style | In Adaptive mode (the default) keyword heuristics replaced the user's chosen character: words like "office", "project", "sir" forced *Professional*; sad/angry words forced *Supportive*. The character was a one-line trait buried mid-prompt with no example in the reply's script. |
| Literary / serious / gentleman voices not respected, slang ignored | No per-character contract (diction, rhythm, emoji, forbidden behaviour) and no post-generation check of the voice. No slang character existed (only a toggle that was silently blocked in many relationships). |
| Assistant sometimes implied it *was* the owner | Default `replyIdentity` was `OWNER` (texting as the owner in first person) with no honesty rule. |
| Group members could be confused | `matchMember` returned the first best score even when two members tied (e.g. two "Rafi"s). |
| Backups starved / duplicated during busy chats | Every change enqueued with `ExistingWorkPolicy.REPLACE`, which **cancels the running upload** and restarts the 20 s delay. Short-term chat memory never triggered a backup at all. "Backup Now" only enqueued a job (no real progress). |
| Restore could leave a half-restored app | Room was restored in one transaction, but DataStore settings were written afterwards; a failure there left mixed data. |
| Premium key sharing impossible securely | The app had **no backend**: accounts, the admin key and provider keys all lived on the device. Admin mode copied `BuildConfig` provider keys (compiled into every APK) into the device database. |
| Weak account security | Local passwords hashed with a static-salt SHA-256 (fast to brute-force from a leaked backup file); 4-character minimum; a hard-coded fallback admin key inside the APK. |

## 2. Bugs fixed (summary)
- Per-chat **configuration fingerprint** (profile + members + saved-memory version + persona settings) read fresh from the DB before every reply; on change the cached character is dropped, earlier replies are tagged `[old settings — do not imitate this tone]`, a top-priority "SETTINGS UPDATED" directive is added, and the reply is **regenerated if settings changed while it was being written** (`service/ReplyPipeline.kt`).
- Explicit characters (per-contact, or a non-default global choice) always stay the primary voice; distress only adds a *mood guard* (calm/no jokes) and a supportive nuance (`engine/Personality.kt`).
- Missing `SLANG_BUDDY` handling in localized names (would not compile once the character was added) fixed in `ui/i18n/AppStrings.kt`.
- Backup scheduler no longer cancels running uploads (KEEP + change counter + follow-up), lazy queue for chat-window changes, pending backups resume on app start.
- Restore is now all-or-nothing across Room **and** DataStore via a safety snapshot + automatic rollback.
- Member matching refuses to guess on ties.
- Premium providers are never disabled by the "no key → disable" seeding rule, never stripped on admin lock, and never written into backups.

## 3. Files and modules
**New**
- `engine/CharacterProfiles.kt` — fine-tuned spec for all 13 characters (register, diction, rhythm, emoji, "never" rules, calibration examples in Bangla/Banglish/English) + voice validators.
- `premium/PremiumBackend.kt` — Firebase Auth (Google) identity + callable-protocol client (ID token + App Check header).
- `premium/PremiumSync.kt` — entitlement sync, premium routing entries, cloud broadcasts, redeem/sign-out.
- `ui/screens/PremiumAccessSection.kt` — Premium Access card + **Access Key** section.
- `ui/screens/CloudAdminPanel.kt` — Users, Access Keys, Providers & Keys, Usage, Errors & Audit, Broadcast, Settings.
- `backend/` — Firebase Cloud Functions (TypeScript), Firestore rules/indexes, scripts, tests, README.
- Logo: `drawable/ic_launcher_background.xml`, `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml`, `ic_logo_mark.xml`, regenerated `mipmap-*/ic_launcher*.png`.
- Tests: `test/.../engine/CharacterEngineUpgradeTest.kt`, `backend/functions/test/core.test.ts`.

**Modified**
`engine/Personality.kt`, `engine/PromptComposer.kt`, `engine/ReplyQualityGuard.kt`, `engine/OfflineAssistant.kt`,
`service/ReplyPipeline.kt`, `service/PushNotificationDispatcher.kt`, `ai/AiFallbackEngine.kt`, `ai/ModelRouter.kt`,
`backup/BackupManager.kt`, `backup/DriveBackup.kt`, `data/EchoRepository.kt`, `data/local/Entities.kt`,
`data/local/AppDatabase.kt` (v8→v9 non-destructive migration), `data/local/SettingsPreferences.kt`, `core/SecurityUtils.kt`,
`EchoPilotApplication.kt`, `ui/EchoPilotViewModel.kt`, `ui/screens/AccountAdminTab.kt`, `BackupSection.kt`, `ProfilesTab.kt`,
`ProvidersSettingsScreen.kt`, `AuthGateScreen.kt`, `ui/theme/Theme.kt`, `ui/i18n/AppStrings.kt`, `app/build.gradle.kts`, `gradle.properties`,
`test/.../EngineLogicTest.kt` (3 assertions updated to the new, intended behaviour).

## 4. Google Drive backup & restore
- Connect from **Account Creation** (already present) and **Settings** (Account tab + Memory → Backup).
- Single file `app_backup.json` in the hidden `appDataFolder`, now **versioned**: `revision` in the JSON and as Drive `appProperties` (with checksum).
- Contents: every DataStore setting, all providers (Gemini/xKiro/Groq/OpenRouter/custom), chat memory, saved memory, memory change/delete history, contact & group profiles, group members (incl. new fields), group allow/block lists, blacklist, notes, trained tasks, offline topics, scheduled SMS, alarms, push notifications. API keys are included only **encrypted** (PBKDF2 + AES-256-GCM with the user's backup password); without a password they are left out and the UI says so. No auth tokens are exported.
- Automatic triggers: any portable setting, profile, member, memory (incl. short-term window via a 15-minute lazy queue), list, note, task, alarm, SMS, provider change → WorkManager (network constraint, exponential back-off, max 30 attempts, KEEP = no duplicates). Offline → pending flag, synced when connectivity returns or on next app start.
- **Backup Now** runs immediately with real staged progress: preparing → authorizing → uploading → **verifying (Drive MD5 vs local MD5)** → done; offline/re-auth/failed states are shown.
- New device: connecting the same Google account detects the backup, validates checksum/format, then auto-restores (fresh install + preference on) or shows the confirmation dialog ("existing settings and data may be overwritten…"). Restore is atomic with rollback.
- Manual export `Full_App_Backup_DD-MMM-YYYY.json` to Downloads (SAF fallback on Android 9) and import without Drive.

## 5. Character engine
- 13 characters incl. new **Slang / Adda Buddy**; each with a full behavioural contract and calibration example in the script the reply must use.
- The character block is the **last** section of the system prompt and the user prompt ends with "entirely in the X voice, in <script>". Only the active character is ever included.
- Post-generation checks (one corrective regeneration): slang in dignified voices, emoji limits, Literary without literary diction (Bangla and Banglish), jokes to an upset sender, "owner already read it" claims, triple word repeats; spacing hygiene that never rewrites words, slang or dialect (and skips URLs/emails). Existing spelling corrector kept.

## 6. Contact / group memory
- Fresh DB read + fingerprint before every reply (see §2). Memory, profiles and members are keyed by stable conversation keys and group profile ids; nothing is shared across chats.
- Group Members now also store **gender presentation, pronouns, communication/personality preference** (UI chips + fields; DB v9; backup). The active sender's details and the directory are injected only for that group.

## 7. Assistant identity
- Default identity is now **Assistant**. Disclosure text (Banglish) is exactly: *"{Name} ekhon offline. Ami tar assistant, tar hoye reply dicchi. Dorkari kichu thakle bolte paren, ami bishoyta note kore rakhbo. {Name} online hole apnar message dekhe nibe."* (Bangla and English equivalents too). {Name} = configured display name.
- Triggers on "tumi ke", "tumi ki pagol hoiso", "who are you", "is this {Name}", "ki sob bolteso", "auto reply naki", etc. Never claims to be the owner or that the owner has read the message (validator enforced). Important messages are still saved as topic notes (existing `offline_topics`), greetings are not.

## 8. Premium Access Key & secure provider sharing
- **Backend** (`backend/`): `getEntitlement`, `redeemAccessKey`, `adminApi`, `aiProxy` on Firebase (same project as the app).
- `jimtest` is created by the admin in the Cloud Admin Panel (or `npm run seed -- --access-key jimtest`); it is stored only as `HMAC-SHA256(pepper, key)`. Nothing about it is hard-coded in the app or the backend.
- Redemption (server-side, transactional, 5 failed tries/hour) sets **`badge = PREMIUM` + an AI entitlement**. Admin is a separate custom claim that no key can set.
- The app receives only provider names and allowed models; it calls `…/aiProxy/v1/p/{provider}/chat/completions` with a Firebase **ID token**. The server re-checks token (incl. revocation), account status, badge, expiry, provider, model, daily quota and a 30/min burst limit on **every** request, sanitizes the body, picks the healthiest admin key, retries the next key on 401/402/403/429/5xx, records usage per user, and never returns key material.
- Premium providers appear in the existing routing system as "Premium · Gemini/xKiro/Groq/OpenRouter" (read-only cards).

## 9. Admin Panel
- **Cloud Admin Panel** (server-verified admin claim only): user list with badge/status/usage, suspend (revokes tokens), grant/revoke Premium, per-user providers and limits; access keys create/revoke (+ optionally revoke all grants); provider config (enable, models, vision models, default, endpoint); provider keys add / test / rotate / revoke (masked `••••last4`); 7-day usage, top users, active key counts; provider error log; audit log; cloud broadcasts to all users (24 h); backend URL override.
- Local admin panel kept for device settings. It now warns when unlocked with the built-in fallback key and requires an 8+ character private key; `BuildConfig` provider keys are only used in **debug** builds.

## 10. Security improvements
PBKDF2 per-account-salt passwords (legacy hashes verified and upgraded on login; 6-char minimum) • server-side key validation with pepper • encrypted provider-key vault with AAD binding • deny-all Firestore rules • token revocation on suspension • request sanitization (no tools/streaming, capped tokens, inline images only) • key-related upstream errors never echoed • premium entries excluded from backups • release builds never load compiled-in keys.

## 11. UI / logo
- New logo (AI spark in a chat bubble, cyan→emerald on obsidian) as adaptive icon (background, foreground, **monochrome** themed layer) + legacy square/round PNGs for all densities; also shown on the sign-up screen.
- Consistent shape system (`EchoShapes`) applied app-wide through `MaterialTheme`; premium/admin badges on the profile card; backup progress bar; premium cards.

## 12. Tests performed (actual results)
| Test | How | Result |
|---|---|---|
| Engine tests (`EngineLogicTest` 6 + new `CharacterEngineUpgradeTest` 7) | Kotlin 2.0 compiler + JUnit 4 in this workspace (pure-JVM; 2 Android-only methods excluded) | **13/13 pass** |
| Backend core tests (12 groups: key hashing, redemption rules, admin-never-granted, merge, brute-force, vault tamper, entitlement checks, sanitization, key order, provider view, config validation) | `tsx --test` | **12/12 pass** |
| Backend type-check (index.ts + core + tests) | `tsc` with API stubs for firebase-functions/admin | **0 errors** |
| Whole Android project | Kotlin compiler over all sources, diagnostics diffed against the original zip | **0 syntax errors; no new error types** beyond missing Android/Compose/Firebase symbols (no Android SDK offline). Found and fixed 1 real compile error (`AppStrings` exhaustive `when`). |
| Icons | XML parsed; PNGs rendered and inspected under circle/rounded masks | OK |

Live end-to-end runs of spec items 1–21 (Drive flows, new-device restore, real AI replies per character, premium redemption, admin panel, launcher icon on a phone, all existing features) need a device, a deployed backend and real AI providers, and were **not** executed here. Items 8–15 are covered at the engine/prompt level by the unit tests above; items 16–18 by the backend unit tests.

## 13. Remaining limitations / to do on your side
1. Build once in Android Studio (`./gradlew assembleDebug`, `./gradlew :app:testDebugUnitTest`). New dependency: `firebase-auth` (BOM-managed). DB migrates v8→v9 automatically.
2. Deploy the backend (see `backend/README.md`): enable Google sign-in in Firebase Auth, Blaze plan, set `VAULT_KEY` and `ACCESS_KEY_PEPPER`, `firebase deploy`, run `grant-admin` for your Gmail, add provider models + keys, create the `jimtest` key.
3. Drive still needs the Android OAuth client (package + SHA-1) as before.
4. App Check enforcement is off by default on the backend; turn it on after configuring Play Integrity.
5. The local "admin key" fallback is still accepted until you set your own key (a warning is shown) — kept so existing installs are not locked out.
6. UI work was targeted (new logo, shapes, premium/admin/backup screens); not every existing screen was re-laid out.
7. LLM output quality is enforced by prompt contracts + validators + one regeneration; it cannot be guaranteed 100% for every model.

---

# (Previous) EchoPilot v2.0 — Implementation Report

## 1. Root causes discovered

| Symptom (screenshots) | Real root cause |
|---|---|
| **FAILED — Error (-)** | Reply was sent with the `PendingIntent` captured when the notification arrived, *after* a 6 s delay. Messenger/WhatsApp re-post the notification on every new message, which **cancels the old PendingIntent** → `PendingIntent.CanceledException`, whose message is `null` → log showed `Error (-)`. |
| Several replies fail / multiple users don't get replies | No aggregation: **every notification update started its own AI job** (dedupe key contained the growing text). Jobs for the same chat raced each other and invalidated each other's reply actions (two FAILED at the exact same second in the screenshot). |
| "Tumi toh **Tor Bondhu** jim-er sweet friend … offline ase …" | The Close-People preset "Best Friend → **Tor Bondhu**" was injected literally, and a **mandatory template** forced the AI to describe the relationship and offline status in every reply. |
| তুই / তোর used for friends | No addressing system at all; only a free-text label. |
| "Hellow", long paragraphs | No length control, no output validation. |
| "Group is not in your Allowed Groups whitelist" for a group that worked minutes earlier | Raw string comparison. Group titles carry **invisible Unicode** (bidi isolates U+2066–2069, VS16 U+FE0F, ZWJ) that differ between notification variants of the *same* group. |
| Telemetry/model confusion | Hardcoded model lists, no catalog verification, no free-cost verification. |
| Foreground guard dying | `dataSync` FGS type is capped at 6 h/day on Android 15. |
| API keys | Stored **plaintext** in Room. |

## 2. Bugs fixed
- Fresh reply action resolved from the *live* notification right before sending; one safe retry if it was replaced (nothing is ever sent twice).
- Per-conversation queue + debounce (default 3.5 s, max 15 s) → **one coherent reply** for "Hi / Kemon acho? / Kalke college jaba?".
- Stable message ids (sender + timestamp + text) + persistent `processed_messages` ledger → no duplicate replies, even after restart.
- Every log has: status, error category, HTTP status, message count, provider, model, AI latency, total processing time, scrubbed trace.
- Whitelist matching normalized (NFKC + strip format chars); one-tap **"Allow this group"** on skipped log entries; Block list added.
- তুমি/আপনি/তুই addressing system (instruction level) + validator that regenerates once; deterministic pronoun correction only as last resort.
- Removed the "Tor Bondhu" preset and the forced relationship/offline template (legacy Close People migrated to Contact Details *without* those labels).
- Owner replies / taps the notification → pending auto-reply cancelled.
- FGS uses `specialUse` on Android 14+ and handles `onTimeout`.

## 3. Files and modules
**New:** `engine/` (ChatIdentity, LanguageStyle, Addressing, Personality, MemoryBrain, PromptComposer, ReplyQualityGuard), `ai/ModelRouter.kt`, `ai/ErrorClassifier.kt`, `ai/MemoryService.kt`, `service/ReplyPipeline.kt`, `service/NotificationParser.kt`, `service/AlertVolumeController.kt`, `backup/BackupManager.kt`, `backup/DriveBackup.kt`, `core/CryptoUtils.kt`, `EchoPilotApplication.kt`, UI: `MyMemoryTab`, `ProfilesTab`, `BackupSection`, `AiBehaviorScreen`, `ModelRoutingScreen`, `DashboardExtras`, `components/UiKit`, test `EngineLogicTest`.
**Rewritten:** `AiFallbackEngine`, `OpenAiCompatibleClient`, `ReplyNotificationListenerService` (ReplyListenerBus API kept), `SmsAutoReplyReceiver`, `EchoRepository`, `LogsScreen`, `ControlHubScreen`, `AccountAdminTab`, `MemoryScreen` (top level).
**Extended:** `Entities`, `Daos`, `AppDatabase` (v5→v6 non-destructive migration), `SettingsPreferences`, `EchoPilotViewModel`, `MainActivity`, `DashboardScreen`, `AutoReplyForegroundService`, Manifest, Gradle.
**Removed:** `ClosePeopleTab.kt` (superseded by Contact Details; data migrated).

## 4. New components
- **Memory brain**: `chat_memory` (sliding window 10/chat), `saved_memory` (key/value, unique per chat), `delete_history`. Save/forget/recall detection in Banglish, বাংলা, English. AI extractor (tiny call, only on "mone rakho") with heuristic fallback. Long-term memory is loaded **only** for memory questions, ranked by keyword overlap.
- **Contact & Group Details** (`conversation_profiles`): relationship, form of address, language mode, writing style, character (fixed/adaptive), gender, tone levels, interests/context/notes, group purpose/members/jokes, reply frequency (Smart/Always/Mentions only), allowed senders, per-chat auto-reply/reactions/share toggles.
- **13 characters** incl. Mixed/Adaptive (deterministic, relationship-safe, consistent).
- **Language matching**: script detection keeps Banglish→Banglish, বাংলা→বাংলা.
- **Vision**: MessagingStyle image URIs + BigPicture, multi-image, resize/compress in memory (no temp files), consent-gated, honest "can't open the photo" for placeholder-only apps.
- **Backup**: Google Sign-In (AuthorizationClient, scope `drive.appdata`) + Drive REST v3, single `app_backup.json` overwritten, WorkManager (network constraint, exponential backoff, 30 attempts, pending flag), restore offer on new device, Download export `My_Memory_Backup_DD-MMM-YYYY.json`, import with "current settings overwrite , are you sure?", "Memory file Download hoye gese", "Memory Load success". SHA-256 checksum + all-or-nothing Room transaction.
- **Security**: API keys encrypted at rest (Android Keystore AES-GCM); in backups only with a user backup password (PBKDF2 → AES-256-GCM), otherwise left out.
- **Alert volume**: opt-in, ALARM/MEDIA, emergency/keywords/every reply, DND-aware, always restored (also after a crash).

## 5. Provider & model routing
- Catalog discovery per provider: OpenRouter `/api/v1/models` (+ `/key` quota), Gemini native `models` list, OpenAI-compatible `/models` for Groq/xKiro/custom. Configured candidates that the provider no longer lists are marked UNAVAILABLE.
- **Free-only by default**: zero cost only when verifiable — catalog pricing = 0, official `:free` variant (OpenRouter/xKiro), or a key the user confirms is on a no-billing plan (Gemini/Groq/xKiro). Groq priced models are never assumed free. "Allow paid models" is off and needs explicit confirmation.
- Lanes: FAST (greetings), NORMAL, REASONING, VISION; Balanced / Quality / Speed priority.
- Failure handling: 401/403 → key marked bad (rotate keys, never retried), 404/decommissioned → model unavailable 12 h, 402/quota → cooldown, 429 → Retry-After or exponential backoff, 5xx/timeout → circuit breaker after 3 failures. Network down → reply kept pending and retried when the network returns.
- Telemetry shows the model that actually answered.

## 6. Platform capabilities
Detected live per app (Platform compatibility card): incoming, sender, group, content, images, send reply, reactions. Works for any app exposing MessagingStyle + RemoteInput (SMS apps, Messenger, WhatsApp, Telegram, Instagram, …).

## 7. Limited by Android / third-party platforms
- **Quote-reply to a specific message** is not exposed through notifications → replies go to the correct conversation; the reply text names the person in busy groups.
- **Reactions** only where an app exposes a reaction action (most don't) — never faked, logged as "not sent".
- **Images**: WhatsApp/Messenger often show only "📷 Photo" → not accessible; the AI says so.
- After reboot, replies can only be recovered while the chat notification is still present.
- Drive backup needs an OAuth client (package + SHA-1) in Google Cloud for this app id.

## 8. Tests performed
- `EngineLogicTest` (53 checks) compiled and **executed here — all pass**: whitelist normalization, Banglish/বাংলা/English/mixed detection, তুমি/আপনি/তুই policy & validator, quality guard, memory save/forget/recall (Hafsa & class examples), adaptive personality safety, prompt composition, reactions.
- Whole project compiled with the Kotlin compiler: **0 syntax errors**; remaining diagnostics were only missing Android/Compose/Room/WorkManager classes (no Android SDK available offline here). A full Gradle build and on-device tests (notification flows, Drive, volume) **could not be run in this environment** and must be done in Android Studio.

## 9. Remaining issues / to verify on device
- Run `./gradlew assembleDebug` once (new deps: `work-runtime-ktx 2.10.1`, `play-services-auth 21.3.0`).
- Accept the AI data-sharing consent on the Command tab (replies stay PENDING until then).
- Mark Gemini/Groq keys as "free / no-billing plan" in Control → AI Engine → Free Models & Privacy, otherwise only OpenRouter free/`:free` models are eligible.
- OpenRouter is blocked for private chats by default (privacy policy); enable "Allow private chats" there if you accept it.
- versionCode is now 2 / versionName 2.0 (in-app updater compares these).
