# Device verification checklist

All entries pending. Record hardware, Android version, app version and actual result. Use test content and dedicated projects only.

- Install alongside 4.1. Confirm independent settings and titles. Open all five tabs, change fields, rotate, use enlarged text, and check Myanmar shaping and clipping on narrow and wide screens.
- Test add, duplicate rejection, replace, remove, relaunch, test one and test all. Inspect settings backup, restore, logs and recents for leaks. Verify the encrypted preferences contain no plaintext credentials. Test invalidated Keystore.
- Verify independent projects in AI Studio. Confirm configured model access, refusal, expired credentials, offline recovery, rate limiting and fallback behavior with controlled responses. Check cooldown and disabled failover.
- Deny, grant and revoke overlay, notification and projection permissions. Stop via notification, Home and system capture indicator. Start again with new consent.
- On Android 12 and newer, place the locked game subtitle over a visible game control. Tap directly through the subtitle 20 times, compare accepted actions with a baseline without overlay. Check logcat for blocked untrusted touches. Confirm the separate bubble receives input. Repeat in landscape, after unlocking, dragging, resizing and relocking, and with another overlay present.
- Compare manual and automatic OCR on static text, menu noise, wrapped sentences, name labels, scrolling paragraphs, scan zones and rotated displays. Check overlay text never recurs. Verify pause and resume. Measure scan intervals and battery consumption.
- Have a fluent Burmese speaker compare every sentence, emotional cue, pronoun, glossary term and protected name across all tones. Test long paragraphs and interrupted requests. Check partial text never appears or enters history/cache. Change settings and clear cache.
- Scroll a long novel subtitle and Reader independently. Verify font, copy, history, clear and backup round trip. Repeatedly start, rotate and stop sessions under memory profiling. Inspect retained bitmaps, OCR resources, surfaces and windows.


## Screenshot regression test — 4.2.1 PRO
- [ ] Open the main app screen and take a normal Android screenshot.
- [ ] Confirm screenshots are allowed on Home, Translate, API Keys overview, Appearance and Tools.
- [ ] Open the API-key entry dialog and confirm Android screenshot is blocked there to protect credentials.


## 4.2.2 PRO API key and model regression tests
- [ ] Upgrade from 4.2.1 PRO without clearing app data or uninstalling.
- [ ] Confirm existing Primary/Backup API keys remain saved after first-read migration.
- [ ] Confirm no Google Cloud Project ID field appears when adding/replacing a key.
- [ ] Add and test one Gemini API key.
- [ ] Confirm duplicate API keys are rejected across slots.
- [ ] Confirm default preferred model is `gemini-3.8-flash`.
- [ ] Confirm default fallback model is `gemini-3.5-flash-lite`.
- [ ] Translate game dialogue and a novel paragraph; check sentence completeness and Burmese naturalness.
