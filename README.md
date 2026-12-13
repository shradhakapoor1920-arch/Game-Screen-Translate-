# GameScreenTranslator 4.2 PRO

Development application ID `com.personal.gametranslator.pro`. The Kotlin namespace remains unchanged. Install side by side with 4.1. API 26 or newer is required.

## Build

Use JDK 17, Android SDK 34, build tools 34.0.0 and Gradle 8.7. Set ANDROID_HOME. Run `gradle testDebugUnitTest assembleDebug`. The workflow in .github/workflows/android.yml provisions the toolchain and uploads app/build/outputs/apk/debug/app-debug.apk. Debug builds use local debug signing. Unrelated CI signing keys can require uninstalling the development app before switching builds, erasing its settings.

## Start a session

1. In API Keys, enter one AI Studio API key (up to two optional backup keys). No Google Cloud Project ID is required. Test each key against the preferred model. A successful request verifies access to that model. Check key ownership, billing and quotas in Google AI Studio / Google Cloud. Backups never transfer credentials.
2. Choose Game or Novel / Web. Set the source, target, tone, protected names, glossary and relationships under Translate. ML Kit reads Latin script locally. Burmese output depends on device Unicode font support.
3. Under Tools, configure manual start, adaptive timing, menu filtering and an optional zone. Grant overlay access. Start on Home and accept Android screen capture for this session. Reauthorize after stopping.
4. Drag the AUTO bubble to move the controls. Tap to translate, hold to switch AUTO / TAP. The eye pauses capture processing. Unlock to position and resize the subtitle and optional zone, then lock again. In game mode the locked subtitle requests touch-through unless scrolling is enabled. The floating controls receive touches. Use the book for long text and the scroll icon for session history.
5. Stop from the notification or Home. Restart after changing capture options. Avoid capturing private text. Pause before entering credentials in other apps.

## Data handling

Screens stay on the device. Gemini receives recognized text, instructions, names, glossary and enabled context. The Google Translate web fallback is off by default. It can be switched on in API Keys and is then used only when no API keys are saved. It sends extracted text to Google and lacks Gemini style, relationship and glossary handling. There is no automatic provider change on Gemini errors. Settings-only clipboard backups include personal glossary and character fields. Reader copy puts the displayed translation on the clipboard. Clear sensitive clipboard contents after use.


## GitHub ZIP-only build

The repository must first contain `.github/workflows/android.yml` (use the supplied `GITHUB_BUILD_FROM_ZIP.yml`). GitHub cannot execute a workflow that exists only inside an uploaded ZIP. After this one-time setup, upload or replace only `GameScreenTranslator-v4.2-PRO-UPDATED.zip` at the repository root. The workflow extracts the source, runs unit tests, builds the debug APK, verifies its metadata/signature/alignment, and uploads the APK artifact. See `GITHUB_UPLOAD_GUIDE_MYANMAR.txt`.


## Android SDK setup troubleshooting

The ZIP-build workflow uses `android-actions/setup-android@v4`, explicitly installs only `platform-tools` in the setup action, and retries Android 34 platform/build-tools package installation up to three times. If changing the workflow in an existing GitHub repository, replace `.github/workflows/android.yml` with `GITHUB_BUILD_FROM_ZIP-v2.yml` before uploading the updated source ZIP.


## Screenshot behavior — 4.2.1 PRO

The main app window no longer sets `FLAG_SECURE`, so normal Android screenshots of the app are allowed. The API-key entry dialog intentionally retains `FLAG_SECURE` to protect credentials from screenshots and screen recording.


## Version 4.2.2 PRO — API key simplification and model refresh

- Removed the user-facing Google Cloud Project ID field. This app calls the Gemini Developer API with an AI Studio API key; the key is already associated with its Cloud project.
- Retained three optional encrypted API-key slots: Primary, Backup 1, and Backup 2. The slots are useful for key failover; separate quotas require keys from genuinely separate Cloud projects.
- Existing encrypted keys from previous versions are migrated on first read: the old Project-ID-bound AES-GCM associated data is verified, then the same key is re-encrypted under slot-only associated data. The legacy Project ID preference is removed.
- New default models: `gemini-3.8-flash` (preferred) and `gemini-3.5-flash-lite` (fallback). Previously saved default 2.5 model values are migrated automatically; custom model IDs are preserved.
- Version: 4.2.2 PRO (versionCode 19).
- Keep the old installed app until the new APK is confirmed working. A debug APK from a different GitHub runner can have a different signing certificate and may not install as an in-place update. If Android reports a signature conflict, do not uninstall the old app before planning how to preserve/re-enter API keys.

## Version 4.2.3 PRO — fallback policy and source build

- Google Translate fallback is now off by default and is used only when no API keys are saved and the user has switched it on. A Gemini error no longer silently changes provider.
- Source code is now built directly from the repository by `.github/workflows/build.yml`; uploading a ZIP is no longer required for a build.
- Signed release builds are supported when these GitHub Secrets are configured: `RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, and `RELEASE_KEY_PASSWORD`. Without them, CI builds and uploads the debug APK only. Keep a secure backup of the release keystore; losing it can prevent in-place updates.
- Version: 4.2.3 PRO (versionCode 20).
