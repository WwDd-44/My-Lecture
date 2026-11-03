# Demo walkthrough (university presentation)

A short sequence for presenting My-Lecture with the eight Isharah educational
previews. Plan about 8 minutes.

> **What the audience should take away:** the app recognises a small set of
> complete Arabic sentences and shows a matching Saudi Sign Language clip *from
> a research dataset*, clearly labelled as an **educational preview, not an
> approved translation**. It does not translate arbitrary Arabic.

## Before the presentation

Prepared steps. Do them on the presenting laptop the day before.

1. `powershell -ExecutionPolicy Bypass -File scripts\setup-android.ps1`, then
   `powershell -ExecutionPolicy Bypass -File scripts\run-android.ps1`.
2. The 8 Isharah previews are bundled in the APK, so nothing needs loading.
   The phrase list should show them with source **مدمج في التطبيق**. If an
   older device pack is still on the emulator it takes priority; remove it with
   `adb shell rm -r /sdcard/Android/data/org.signbridge.app/files/content`.
3. Set Windows' default **input** device to the real microphone, not a virtual
   one such as *Steam Streaming Microphone*. Run the emulator through
   `run-android.ps1` so host audio is allowed, or, if you start it from Android
   Studio, turn on **⋯ → Microphone → Virtual microphone uses host audio input**
   (it resets on every restart). Both are needed. Keep internet on: the
   emulator has no offline Arabic. Speak one sentence as a rehearsal, and keep
   the typed fallback ready.
   Leave the language on **العربية** (the default); **تلقائي** (Auto) did not
   switch to English with the online recognizer. For English, select
   **English**.
   Also rehearse **ترجمة إلى العربية** once with an English sentence, so the
   English–Arabic translation model (about 30 MB) is downloaded before the demo.
4. Keep the emulator window open. Closing it shuts the virtual phone down;
   rerunning `run-android.ps1` reopens it with memos and content kept.
5. Typing Arabic: the laptop keyboard can't type Arabic into the emulator.
   Copy the sentences below on Windows and paste them into the field
   (long-press → Paste), or pick them from the supported list.

Supported sentences use the dataset's own spelling. The matcher also accepts
a hamza that the dataset omits (`أين الحمام؟` matches). It does **not** treat
`ة/ه` or `ى/ي` as equal: typing `مع السلامة` for a dataset sentence written with
ه shows it as a spelling-variant suggestion to choose, which is good to show
on purpose.

## Presentation sequence

| # | Step | What to do | What to point out |
|---|---|---|---|
| 1 | Supported spoken sentence | Tap the mic and say «صباح الخير». Wait for the text in **النص**. | The transcript is editable and nothing happens until **ترجم إلى لغة الإشارة**. The grey note says which recognizer was used and whether audio may go over the network. |
| 2 | Correcting a transcript | Edit the field so it reads exactly the intended sentence (e.g. remove an extra word such as «يا صديقي» from «أين الحمام يا صديقي»), then tap **ترجم**. | Before correcting: a *partial* result listing the unsupported words. After: the dataset's sentence matches even though the dataset spells it without hamza. The original dataset text is shown unchanged. |
| 3 | Playing a clip and changing speed | Tap **عرض**. Pause, resume, tap **↻**, choose **0.5×**, then the larger-view button. | Nothing auto-plays. The label "not an approved translation" stays right above the video. Open **المصدر والتفاصيل** to show dataset, sample ID, original text, citation, and that the clip was rebuilt from frames at an **assumed 30 fps**, so 1× is not a verified signing speed. The whole frame is shown, uncropped, with controls below it rather than over the signer. |
| 4 | Unsupported sentence → supported alternative | Enter «أنا بحاجة إلى طبيب» and tap **ترجم**. Tap **استخدام** next to the offered sentence, or search the list (e.g. «شكرا»). | "Not supported" is said plainly. The offered sentences only share words with the input and are labelled *not necessarily the same meaning*. Choosing one only fills the field, with **تراجع** (undo); nothing plays until you ask. |
| 5 | Saving and reopening a memo | Tap **حفظ كمذكرة**, add a title, **حفظ**. Go back to the list in the **مذكراتي** tab and reopen it by tapping its card. Optionally tap **استخدام في الترجمة**. | Memos are local text only, with no account, sync or audio. Saving text is *not* a translation. Created and updated times are shown. Deleting asks for confirmation. |
| 6 | Typed input and playback offline | Emulator: swipe down → turn on **Airplane mode**. Paste «صباح الخير», **ترجم**, **عرض**. Turn airplane mode off afterwards. | Matching and clip playback are fully local. Speech recognition on the emulator uses the system service and generally needs the network, so use typing offline. |

If speech fails during the talk, say so and use typing: an error message
appears and the typed text stays usable.

## What was verified (2026-10-21)

Development laptop only: Windows 11 x64, emulator 37.2.12, AVD
`MyLecture_API36` (API 36, Google APIs, x86_64, WHPX). No second laptop or
physical phone was tested. "Passed" means it was observed in that environment.

| Requirement | Result | Evidence |
|---|---|---|
| Typed input → editable transcript → matching preview with explicit **عرض** | Passed | UI automation: preview verdict, play button shown, no auto-play |
| Correcting a transcript (partial → corrected → match) | Passed | «أين الحمام يا صديقي» gave a partial result. After deleting two words, «أين الحمام» matched the dataset's hamza-less spelling. |
| Speech-error recovery (typed text kept and editable) | Unit-tested; **emulator verification pending** | `TranslatorViewModelTest`; no recognition error was triggered on the emulator |
| English speech (language set to English) and English → Arabic machine translation | **Passed on 2026-11-03** | Tested by hand by the project owner. Auto language detection did not switch with the online recognizer, so it is experimental and Arabic is the default. |
| Live Arabic transcription | **Passed on 2026-11-03** (emulator, online recognition) | Tested by hand by the project owner with the laptop microphone. Needed host audio on in the emulator and the real mic as the Windows default input; without them the service returned `NO_SPEECH_DETECTED`. Not tested on a physical phone. |
| Microphone permission prompt | **Not reverified in this run** | Tested in an earlier milestone. In this run the permission was granted with `adb shell pm grant`, so the prompt wasn't shown. |
| Conservative normalization: diacritics, punctuation and hamza alef forms only; ة≠ه, ى≠ي | Passed | `ArabicNormalizerTest` (incl. documented alef ambiguity and ة/ه regression pairs), `PhraseMatcherTest`, `CatalogValidatorTest` |
| ة/ه or ى/ي spelling differences offered as explicit suggestions, never matched | Passed | `SupportedSentencesTest`, `TranslatorViewModelTest`. Emulator: «مع السلامة» → unsupported plus a spelling-variant suggestion with the dataset text unchanged. Choosing it filled the field without playing; then it matched as a preview. The exact dataset spelling and a hamza-only difference still match. |
| Unsupported message + suggestions labelled as alternatives | Passed | «أنا بحاجة إلى طبيب» offered the dataset's request-for-help sentence (shared words). «متى يبدأ الدرس» showed "no supported sentence shares words". |
| Searchable supported list; choosing fills the field, with undo, no playback | Passed | Search «شكرا» → 2 entries; picked one; undo restored the old text; no playback |
| Pause / resume / replay / 0.5× · 0.75× · 1× | Passed | Pixel-change measurement in the video area: motion while playing, zero while paused. 0.5× ran visibly longer than 1×; timings are approximate. |
| Aspect ratio, whole frame, larger view | Passed | 256×256 clips shown square, uncropped, in both views; the larger view opens on the first frame when the clip has ended |
| Assumed-frame-rate explanation | Passed | Shown in the preview notice from `processing.assumedFrameRate` |
| Memos: create from text, list, reopen, edit, delete with confirmation, send to field | Passed | UI automation plus a database check |
| Memos persist across app restart, `adb install -r` update and catalog re-imports | Passed | Memo kept after force-stop, after reinstall via `run-android.ps1`, and after two forced catalog re-imports |
| Room migration, no destructive fallback | Passed | The installed v2 database was upgraded in place to v3 (8 entries kept). On the device, 3 `CatalogDatabaseMigrationTest` tests passed (1→3, 2→3, memos survive a catalog replace and reopen). |
| Offline typed input + local playback | Passed | Airplane mode, no active network, ping failed. «صباح الخير» matched and the clip played. |
| App without local content | Passed | Device catalog temporarily renamed: bundled demo catalog (9 phrases) with the "how to load content" hint; then restored |
| UI polish (theme, two tabs, cards, grouped controls, expandable provenance) | Passed | Before/after screenshots of the translation screen, preview playback, unsupported input and memos. Small screen (360×640 dp) at 1.3× font: label, whole video and all controls visible together while playing; no clickable control smaller than 48dp. Dark mode checked. |
| Full docked on-screen keyboard | Passed | Gboard → Physical keyboard → **Show on-screen keyboard** turned on (this Android 16 image has no system-level toggle). Text was entered only through on-screen input, because hardware key events switch Gboard back to its floating toolbar. Transcript: when the keyboard opens, the field, «ترجم» and «حفظ كمذكرة» are all above it; editing works; Translate closes the keyboard. Search: field and results above the keyboard; picking a result closes it and shows the transcript. Memo: title, body and **حفظ** above the keyboard. No empty band between content and keyboard. On a 360×640 dp screen at 1.3× font the field is visible and the buttons are reached by scrolling with the keyboard open. |
| Accessibility labels | Passed | No unlabelled clickable controls (uiautomator `NAF`) on the translation, result, list, memos and editor screens. The «مذكرة جديدة» floating button was unlabelled and is fixed. |
| Build / unit tests / lint | Passed | `assembleDebug`; 101 unit tests, 0 failures; `lintDebug` (fresh run): no issues |
| `setup-android.ps1` on this laptop | Passed | Reused the existing SDK, Temurin 17 and AVD, skipped Android Studio's JDK 25, and wrote untracked settings |
| First-time SDK/JDK download and setup on a second machine | **Unverified** | The download, licence and AVD-creation paths were never run, and no second machine was tested |
| `run-android.ps1` | Passed on this laptop | Reused a running emulator (built, installed with data kept, launched). From a stopped emulator, it started the AVD in a visible window ("Android Emulator - MyLecture_API36:5554") with `-allow-host-audio` (log: "Allowing host microphone input"), waited for boot, installed and launched. The memo and content were kept. Run directly, with output captured (`$out = … 2>&1`) and piped (`| Select-String`), it returns as soon as it finishes: the timeout path exits with code 1 after about 6 s, and success paths exit with code 0. The emulator keeps running in its window. Before the fix, a captured or piped run waited until the emulator or adb server exited. |
| `load-local-content.ps1` | Passed | A broken pack was rejected before copying. A good pack was loaded from a folder whose path contains spaces and Arabic. |
| SDK/JDK overrides | Passed | JDK 25 and missing folders rejected with clear messages; junction paths with spaces and Arabic accepted |

Instrumented tests: don't use `gradlew connectedAndroidTest` on the demo
emulator, because it uninstalls the app afterwards, deleting memos and the
pushed content. Instead:

```powershell
.\gradlew.bat assembleDebug assembleDebugAndroidTest
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb install -r -t app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk
adb shell am instrument -w org.signbridge.app.test/androidx.test.runner.AndroidJUnitRunner
```
