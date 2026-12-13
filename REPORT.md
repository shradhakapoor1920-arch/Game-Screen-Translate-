# GameScreenTranslator 4.2 PRO development report

## Scope and source

The supplied 33-file v4.1 archive passed ZIP integrity checking. Its SHA-256 is 9ba992a095bbf1283aba88846e7960cc6aeb2055876e495c6c58a16679ee81a9. Work was performed in a separate PRO directory. See inspection.md for the original inventory. No screenshots, workflow, tests or Gradle wrapper were in the ZIP. The approved Liquid Glass specification and existing layouts guided the new design. The workflow is new.

## Implemented in the development copy

- Kotlin Android Views with five persistent navigation destinations, translucent navy cards, blue selections, cyan labels, live Myanmar sample, permission links, start/stop, quick controls and autosaved options. Existing overlay layouts and service were adapted.
- Translate settings for source, target, tone, protected names, glossary, gender and relationships, and recent dialogue memory. Game speaker heuristics and novel paragraph grouping retained.
- Three project slots with distinct user-entered project IDs and duplicate key rejection. AES-GCM using Android Keystore with per-write IV and slot/project authentication. Masked replacement, removal, individual and combined tests. Credentials excluded from settings exports and Android backups. No supplied credentials used.
- Configurable preferred and fallback models. Status per slot, 429 cooldown and routing, 401 invalidation, 403 configuration message, request errors without key deletion, bounded network/server retry. Status reflects the latest attempt, not continuous connectivity.
- Sentence batching with paragraph order, context across batches, JSON response cardinality, STOP and MAX_TOKENS handling, retries, script and length checks and all-or-nothing display. Settings and recent context enter cache fingerprints. Failed results bypass history and cache.
- Local ML Kit Latin OCR, automatic or manual start, adaptive intervals, optional filtering, custom scan rectangles, visible overlay exclusions, pause while editing/reading, and bitmap and recognizer cleanup. Game lock requests non-touchable windows with capped window alpha on Android 12+. Separate controls, reader, copy, history, scan zone, position/size adjustments and novel scrolling retained.
- Appearance controls include dark, white and blue themes, opacity, font size, dialogue, speaker and name colors, shadow and reset. Clipboard backup has an explicit settings allowlist.
- Java 17, Gradle 8.7, AGP 8.5.2, Kotlin 1.9.24 and SDK 34. GitHub Actions builds, tests, logs failures, checks the APK is nonempty and uploads it. No workflow was dispatched.

## Limitations and pending verification

No Android device was available. Installation, full v4.1 behavioral parity, navigation and visual layout, Burmese font rendering, Keystore operations, projection consent, rotation, OCR performance, overlay gestures, game touch-through, novel scrolling, memory and battery require the checks in DEVICE-TESTS.md. Android and individual games can restrict overlays. There was no live Gemini or Google Translate request. Confirm model availability and actual project membership in AI Studio. Independent quotas cannot be inferred from keys or manually supplied project IDs. Simulated routing tests exercise the policy, not a live HTTP connection.

OCR recognizes Latin source script. Burmese is an output language. OCR and speaker heuristics can miss or misclassify text. Overlay exclusion can hide source content beneath the subtitle. Move it outside the scan area. Automatic completeness checks cannot prove meaning, emotional fidelity or glossary compliance. Conservative checks can reject valid short, name-only or unchanged passages. The optional inherited no-key Google web service has limited target support and lacks Gemini context and glossary behavior. See README.md for data handling and startup.

## Confirmed results

The final Gradle invocation with --offline testDebugUnitTest assembleDebug succeeded. Six JUnit tests executed with zero failures, errors or skips. They cover HTTP mapping, simulated routing with failover on and off, chunk preservation, incomplete output rejection and cache fingerprint changes. No failed test cases. The initial sandbox-only offline invocation could not bind a network interface. The authorized rerun succeeded. Android platform-tools were unavailable. The bundled ML Kit native library was packaged unstripped.

apksigner verified APK Signature Scheme v2 and zipalign verified 4-byte alignment. aapt confirmed com.personal.gametranslator.pro, version 4.2 PRO, code 17, minimum SDK 26, target SDK 34 and the MainActivity launcher. The APK contains arm64-v8a, armeabi-v7a, x86 and x86_64 libraries.

APK SHA-256 bbbda337ec26ac739d738fefb4688df8b5d39885ae2df57131d4ec82332a44a8


## 2026-12-13 screenshot restriction fix — 4.2.1 PRO

The main `MainActivity` window previously enabled `WindowManager.LayoutParams.FLAG_SECURE`, which blocks Android screenshots and screen recording of that app window. This global flag was removed so users can capture ordinary app screenshots. The API-key entry dialog intentionally retains its own `FLAG_SECURE` protection. Application version was incremented to versionCode 18 / versionName 4.2.1 PRO, and the GitHub ZIP-build workflow metadata check was updated accordingly.

**Verification status:** Source inspection confirms the main activity no longer enables `FLAG_SECURE`, while the API-key dialog still does. ZIP integrity and workflow YAML syntax are checked during packaging. A full Android build and on-device screenshot test remain pending; do not treat the fix as device-verified until the new APK is installed and tested.


## 2026-12-13 — 4.2.2 PRO API key simplification and model refresh

Source changes:
- Removed the user-facing Google Cloud Project ID input. The app calls `generativelanguage.googleapis.com` with the `x-goog-api-key` header; the key is already associated with its Google Cloud project.
- Kept three optional encrypted key slots for primary/backup failover. Duplicate API keys are rejected.
- Added backward-compatible migration: existing ciphertext is decrypted with the old slot + Project ID AAD, then re-encrypted with slot-only AAD; the legacy Project ID preference is removed. The same key is preserved.
- Updated preferred/fallback defaults to `gemini-3.8-flash` and `gemini-3.5-flash-lite`. Existing saved values equal to the old 2.5 defaults are migrated automatically; user-custom model IDs are preserved.
- Version incremented to 4.2.2 PRO / code 19.

Evidence distinction:
- Source inspection confirms the app uses the Gemini Developer API endpoint and API-key header; it does not send a Google Cloud Project ID in requests.
- Google Cloud Gemini Platform lifecycle documentation lists Gemini 2.5 Flash and 2.5 Flash-Lite retirement on 20 October 2026, with Gemini 3.8 Flash and Gemini 3.5 Flash-Lite as replacements.
- Google AI Developer Forum states Gemini 2.5 Flash requests are routed to Gemini 3.5 Flash-Lite from 1 December 2026. Developer API and Cloud/Agent Platform model availability can differ, so the app defaults now use newer documented model IDs.
- Full Gradle build, six unit tests, live API calls and Android device verification remain pending in GitHub Actions / on-device. Do not label these as PASS until run.

Migration and install safety:
- The source migration preserves old encrypted API keys if Android permits an in-place app update.
- GitHub-hosted debug builds may be signed with a different ephemeral debug key between runs. If Android reports `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, do not uninstall or clear the old app. Uninstalling would remove its private encrypted API keys and app data. Plan key re-entry or stable signing before replacing it.
