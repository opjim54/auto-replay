# EchoPilot v2.0 — Implementation Report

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
