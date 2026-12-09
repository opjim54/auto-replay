<div align="center">
<img width="1200" height="475" alt="GHBanner" src="https://ai.google.dev/static/site-assets/images/share-ais-513315318.png" />
</div>

# Run and deploy your AI Studio app

This contains everything you need to run your app locally.

View your app in AI Studio: https://ai.studio/apps/6ba424b9-8003-469f-b9a8-086e3c8a8fa8

## Run Locally

**Prerequisites:**  [Android Studio](https://developer.android.com/studio)


1. Open Android Studio
2. Select **Open** and choose the directory containing this project
3. Allow Android Studio to fix any incompatibilities as it imports the project.
4. Create a file named `.env` in the project directory and set `GEMINI_API_KEY` in that file to your Gemini API key (see `.env.example` for an example)
5. Remove this line from the app's `build.gradle.kts` file: `signingConfig = signingConfigs.getByName("debugConfig")`
6. Run the app on an emulator or physical device
7. If you have already published your app in AI Studio, please [request upload key reset](https://support.google.com/googleplay/android-developer/answer/9842756#zippy=%2Crequest-an-upload-key-reset) in Google Play Console.

## JimPilot v3.0 setup notes

1. Build in Android Studio (new dependency: `firebase-auth`; Room migrates v8→v9 automatically).
2. **Premium Access backend**: follow `backend/README.md` (deploy functions, set secrets, make yourself admin, add provider keys, create the `jimtest` access key in the Cloud Admin Panel).
3. In the app: Account → **Premium Access** → Sign in with Google → enter the access key.
4. Engine tests: `./gradlew :app:testDebugUnitTest`; backend tests: `cd backend/functions && npm install && npm test`.

See `IMPLEMENTATION_REPORT.md` for the full v3.0 change report.

## EchoPilot v2.0 setup notes

1. Build once in Android Studio (new deps: WorkManager, play-services-auth).
2. **Google Drive backup**: in Google Cloud Console enable *Google Drive API* and create an **Android OAuth client** for package `com.aistudio.echopilot.vqmzkw` with your signing SHA-1 (debug and release). `DriveAuth` requests `https://www.googleapis.com/auth/drive.appdata` and `https://www.googleapis.com/auth/userinfo.email` (with `https://www.googleapis.com/oauth2/v3/userinfo` fallback if Drive `about?fields=user(emailAddress)` omits the email).
3. In the app: Command tab → accept *AI data-sharing consent*; Control → AI Engine → *Free Models & Privacy* → confirm free-plan keys and tap **Refresh**.
4. Run engine tests: `./gradlew :app:testDebugUnitTest`.

See `IMPLEMENTATION_REPORT.md` for the full change report.
