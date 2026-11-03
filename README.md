# محاضرتي · My-Lecture (prototype)

An Android app that turns short Arabic speech (or typed text) into text and
shows the matching **reviewed** sign-language video.

> **Scope.** This is a *phrase-based prototype*. It recognises a fixed list of
> approved Arabic phrases (plus explicitly approved aliases) and plays the sign
> video reviewed for that phrase. It is **not** general or linguistically
> complete speech-to-sign translation. It never builds sentences by joining
> word videos, and it never shows missing or unreviewed media as a translation.
>
> **Content status.** The target is **Saudi Sign Language**. **No reviewed sign
> videos have been supplied yet.** The bundled catalog contains only clearly
> labelled demo phrase records ("sign video not supplied") and one neutral
> test-pattern clip that exists only to prove playback works. That clip is
> labelled in the app as *not sign language*. All content must be validated by
> fluent Deaf signers before release.

## Quick start (Windows)

You need Windows 10/11 with virtualization enabled, Git, and about 15 GB of free
disk space. Android Studio is optional. Get the code, then run the scripts in
**PowerShell** from the repository folder:

```powershell
git clone https://github.com/WwDd-44/My-Lecture.git
cd My-Lecture
```

| When | Command |
|---|---|
| **First time** (finds or installs the JDK, SDK, emulator and a phone AVD) | `powershell -ExecutionPolicy Bypass -File scripts\setup-android.ps1` |
| **Then, and after every `git pull`** (builds, installs, opens the app in the emulator window) | `powershell -ExecutionPolicy Bypass -File scripts\run-android.ps1` |
| **Optional:** a different content pack you generated locally (the Isharah previews are already bundled) | `powershell -ExecutionPolicy Bypass -File scripts\load-local-content.ps1 -ContentPath "<your content folder>"` |

What the scripts do and don't do:

- **Setup** reads the required SDK, Gradle and JDK versions from the repository
  and reuses what is already installed. Android Studio's own JDK is skipped
  when it is too new for this Gradle. Missing tools are downloaded only after
  you confirm, and only from official sources (Adoptium for the JDK, Google for
  the SDK). Android SDK licences are shown for **you** to accept.
  Administrator-only steps, such as turning on virtualization or Windows
  Hypervisor Platform, and reboots are explained, not performed. An AVD is
  created only if no suitable one exists. Add `-CheckOnly` to only report.
- **Run** reuses a running emulator or starts the project AVD in a normal,
  visible window, with host microphone input allowed. The window stays open
  after the script ends. It waits for boot (up to 300 s), builds with the
  checked-in Gradle wrapper, installs with `adb install -r` so memos and
  content are kept, and starts the app. With several devices connected, pick
  one with `-Serial emulator-5556` or `-Avd <name>`. Overrides: `-SdkPath`,
  `-JdkPath`.
- **Load content** checks the pack first (JSON, schema, IDs, safe paths, every
  video present, checksums). It copies only `catalog.json` and the referenced
  videos, deletes nothing on the device, and restarts the app so it imports the
  pack, which replaces the bundled catalog while it is on the device. Without a
  pack the app uses its bundled catalog: the 8 Isharah educational previews
  (included with the dataset authors' written permission) plus the remaining
  demo placeholders. See [docs/ISHARAH_INTEGRATION.md](docs/ISHARAH_INTEGRATION.md).

Machine-specific state stays out of Git: `.local\android.json` (chosen SDK, JDK
and AVD), `.local\logs\` (Gradle, emulator, install and logcat logs) and
`local.properties`. SDKs, JDKs and AVDs stay in their usual per-user folders.
They are never wiped, and the app is never uninstalled.

### Quick-start troubleshooting

| Problem | What to do |
|---|---|
| "running scripts is disabled on this system" | Use the exact `powershell -ExecutionPolicy Bypass -File ...` commands above. They change nothing permanently. |
| No emulator window appears | The emulator only shows on the desktop of the computer it runs on. Over SSH, Remote PowerShell, a container or a service, the script stops and prints the command to run locally. Otherwise see `.local\logs\emulator-*.log`. If an Android Studio window already runs the same AVD, close that one first. |
| "Hardware acceleration is not available" / emulator never boots | Turn on virtualization (VT-x/AMD-V/SVM) in the BIOS/UEFI, then enable **Windows Hypervisor Platform** (*Turn Windows features on or off*, administrator), reboot, and rerun setup. |
| "No compatible JDK" or Gradle fails naming a Java version | This project's Gradle needs JDK 17–24. Android Studio 2026.2 ships JDK 25. Let setup install Temurin 17, or pass `-JdkPath <folder>`. |
| SDK not found / wrong SDK | Pass `-SdkPath <folder>` to setup once; it is remembered in `.local\android.json`. A Visual Studio SDK in `C:\Program Files (x86)\Android` lacks platform 36. |
| "signed with a different key" on install | The emulator has a copy built on another computer. Updating needs an uninstall, which **deletes memos and app data**, so the script stops and prints the command for you to decide. |
| Speech does nothing / "لا توجد خدمة تعرّف على الكلام" | Speech needs host microphone input (run the emulator through `run-android.ps1`, or turn on *Extended controls → Microphone → Virtual microphone uses host audio input*), a Google APIs/Play image and, usually, internet. Booting the emulator does **not** prove transcription works. Typed input always works. |
| Emulator stays "offline" or the window never shows Android | Its quick-boot snapshot may be damaged (e.g. the PC slept or the window was killed). Close the emulator window (or end `qemu-system-x86_64` in Task Manager) and cold-boot it once: `& "$env:LOCALAPPDATA\Android\Sdk\emulator\emulator.exe" -avd MyLecture_API36 -allow-host-audio -no-snapshot-load`. App data is kept. Then rerun `run-android.ps1`. |
| Paths with spaces or Arabic characters | Supported by the scripts (tested). If an Android tool itself fails on such a path, the setup script warns; move the SDK or set `ANDROID_AVD_HOME` to a plain path such as `C:\Android\avd`. |

## Features

| Area | What it does |
|---|---|
| Speech input | Large microphone button with idle / preparing / listening (level meter) / processing / error states. Microphone permission is requested only on first tap. One short utterance per tap (auto-stops after 15 s); tap again to finish early, or tap "إلغاء" to cancel. |
| Speech language | Selector above the microphone: **العربية** (default), **English** and, on Android 14+, **تلقائي** (Auto). Auto asks the recognizer to detect and switch between Arabic and English, but it is **experimental**: Google's online speech service ignored it in testing and kept recognizing Arabic, so pick English explicitly for English speech. The choice is remembered between launches and locked while recording. In Auto, the app shows the language it heard (the recognizer's report, else the alphabet of the result). |
| Recognition mode | Uses Android `SpeechRecognizer` with the selected language (`ar-SA` or `en-US`). On Android 13+ it uses the **on-device** recognizer when an Arabic model is installed. On Android 12 it tries on-device and falls back if Arabic is rejected. Otherwise it uses the **system recognition service** and tells the user it may send audio over the network. |
| Transcript | The final transcript goes into an editable field, with alternative hypotheses offered as chips. Nothing is translated until the user taps **ترجم**. A speech error leaves the typed text untouched. When a recognition result, a chosen sentence or a memo replaces existing text, the old text is shown with **تراجع** (undo). |
| Text input | Typing works without microphone permission or any recognition service. |
| English → Arabic | Sign clips exist for Arabic phrases only. Whenever the field contains English (Latin letters), **ترجمة إلى العربية** machine-translates it to Arabic with Google ML Kit's on-device translator and puts the result in the editable field (with undo and a "machine translation, review it" note). The user then taps **ترجم إلى لغة الإشارة** as usual. The English–Arabic model (about 30 MB) is downloaded on first use, which needs internet; after that translation runs offline and the text stays on the device. Machine translation is a suggestion, not a reviewed translation, and won't always match a catalog phrase word for word. |
| Matching | Whole-phrase, longest-first matching of approved phrases and aliases after conservative Arabic normalization (diacritics, punctuation and hamza alef forms only; `ة/ه` and `ى/ي` stay distinct, see [CONTENT_GUIDE.md](docs/CONTENT_GUIDE.md)). The result lists the matched content IDs and the unsupported text, in order. No words are dropped. |
| Result states | Complete translation · phrase known but no reviewed video · playback test only · educational preview · several separate phrases (not a sentence) · partial (unsupported words) · unsupported. |
| Unsupported sentences | Says clearly that no supported sentence matches, offers supported sentences that differ only in `ة/ه` or `ى/ي` spelling or share whole words with the input (labelled as alternatives, *not* a match or the same meaning) and opens a searchable list of all supported sentences. Choosing one only fills the text field (with undo); it never translates or plays by itself. Local rules only: no LLM, embeddings or remote service. |
| Video | Media3 ExoPlayer: play/pause, replay, speed 0.5× / 0.75× / 1×, and a larger view. The video keeps its own aspect ratio and the whole frame is shown, never cropped or stretched. Auto-plays only for a complete single-phrase result. |
| Memos | Local Arabic text notes (title, body, created and updated times): create from typed or recognized text, list, reopen, edit, delete with confirmation, and send a memo's text to the translation field. Saving text is not a translation. Stored in Room on the device only: no accounts, sync, cloud backup or audio. Kept across restarts, app updates and content reloads. |
| Lifecycle | Duplicate recognition sessions are blocked. Late results from cancelled sessions and translations for text that has since changed are discarded. When the app goes to the background the microphone is released and the player is released, then restored paused at the same position. |
| Research-dataset previews | Optional, for the course project: complete-sentence Saudi Sign Language clips from the Isharah dataset, converted with `tools/isharah_import.py` and bundled in the APK (`app/src/main/assets/content/`) with the dataset authors' written permission. They show as `EDUCATIONAL_PREVIEW`: played only on tap, always with the disclaimer, source and citation, and never counted as a translation. See [docs/ISHARAH_INTEGRATION.md](docs/ISHARAH_INTEGRATION.md), including the dataset's educational-use terms and what the permission covers. |
| Content | `catalog.json` is validated and imported into Room. A catalog can be bundled in the APK or pushed to the device folder without a rebuild. See [docs/CONTENT_GUIDE.md](docs/CONTENT_GUIDE.md). |
| UI | Arabic, forced RTL, Material 3 with a fixed deep-teal / warm-white / mint palette (light and dark; main text and button pairs meet WCAG AA contrast). Two destinations in a bottom bar: **الترجمة** and **مذكراتي**. Rounded cards, large microphone control, touch targets of at least 48dp, content descriptions on icon buttons and TalkBack live regions for status changes. The result and the playing video scroll into view automatically, and on small screens the video height is capped so the label, the whole video and its controls fit on screen together. |

No backend, accounts, paid APIs or avatar. The app's only network use is ML
Kit downloading the English–Arabic translation model on first use (ML Kit adds
the `INTERNET` and `ACCESS_NETWORK_STATE` permissions); the translated text
itself is never sent anywhere. The system speech service (outside the app) may
also use the network.

## Manual setup (alternative to the scripts)

The [Quick start](#quick-start-windows) scripts do all of this for you. These
manual steps are for Android Studio users, or for when a script can't run.
Run the commands in **PowerShell**; each step says how to check that it worked.

### What you need

| Tool | Version | Notes |
|---|---|---|
| Git | any recent | `winget install Git.Git` |
| Android Studio | current stable | Includes a JDK (JBR), SDK Manager, emulator and AVD Manager. `winget install Google.AndroidStudio` |
| JDK | **17 or 21** | Gradle 8.14.3 cannot run on Java 25. Android Studio 2026.2 bundles JDK 25, so point Gradle at a JDK 17/21 (step 4). Portable option: unzip Temurin 17 into `%USERPROFILE%\.jdks` |
| Android SDK Platform | 36 | installed in step 3 |
| Android SDK Build-Tools | 35.0.0 | AGP 8.13's default |
| Android SDK Platform-Tools, Emulator | latest | for `adb` and the emulator |
| Emulator system image | Android 16 (API 36), x86_64, **Google APIs** or **Google Play** | Plain AOSP images have no speech recognition service |
| Gradle | 8.14.3 | Downloaded automatically by `gradlew.bat`; don't install it |
| Disk / RAM | about 15 GB free, 16 GB RAM recommended | The system image alone unpacks to about 4.3 GB |

> The SDK at `C:\Program Files (x86)\Android\android-sdk` (installed by Visual
> Studio) contains only `platforms/android-35`. It is not enough. Use the SDK
> Android Studio installs.

### 1. Install Git and Android Studio

```powershell
winget install Git.Git
winget install Google.AndroidStudio
```

Open a **new** PowerShell window afterwards so `git` is on the PATH.
Check: `git --version` prints a version.

### 2. Clone the repository

> **Maintainer note:** the remote `https://github.com/WwDd-44/My-Lecture.git`
> exists and has the earlier commits, so cloning works. Teammates only receive
> changes that are committed and pushed. Until the latest work is pushed, a fresh
> clone won't contain it (for example the bundled Isharah previews).

```powershell
cd $HOME\source          # any short folder; avoid very deep paths (see step 5)
git clone https://github.com/WwDd-44/My-Lecture.git
cd My-Lecture
```

Check: the folder contains `gradlew.bat`, `settings.gradle.kts` and `app\`.

### 3. First Android Studio run: install the SDK

1. Start Android Studio and pick **Standard** setup. It installs the SDK to
   `%LOCALAPPDATA%\Android\Sdk`, plus the emulator and platform-tools.
2. Open **More Actions → SDK Manager** (or *Settings → Languages & Frameworks → Android SDK*):
   - **SDK Platforms:** tick **Android 16 ("Baklava", API 36)**.
   - **SDK Tools:** tick **Android SDK Build-Tools 35.0.0** (enable *Show
     Package Details*), **Android SDK Platform-Tools** and **Android Emulator**.
   - Click **Apply** and accept the licences.

Check: `%LOCALAPPDATA%\Android\Sdk\platforms\android-36` and
`%LOCALAPPDATA%\Android\Sdk\build-tools\35.0.0` exist.

### 4. Open the project

**File → Open →** the `My-Lecture` folder. Android Studio creates
`local.properties` (with `sdk.dir`) and runs a Gradle sync. The first sync
downloads Gradle and the dependencies, which takes a few minutes.
If the sync fails with only a Java version number such as `25.0.3`, open
**Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK**
and choose a JDK 17 or 21. Android Studio can download one from that list.

Check: the sync finishes without red errors in the *Build* tab.

### 5. Build, test and lint (optional for the command line)

To use the command line, point it at a JDK 17/21 and the SDK in the same
PowerShell window (adjust the JDK folder to the one you have):

```powershell
$env:JAVA_HOME    = "$env:USERPROFILE\.jdks\jdk-17.0.20.1+1"   # not Android Studio's JDK 25
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:Path         = "$env:ANDROID_HOME\platform-tools;$env:ANDROID_HOME\emulator;$env:Path"

.\gradlew.bat assembleDebug        # debug APK -> app\build\outputs\apk\debug\app-debug.apk
.\gradlew.bat testDebugUnitTest    # JVM unit tests -> app\build\reports\tests\
.\gradlew.bat lintDebug            # Android lint  -> app\build\reports\lint-results-debug.html
```

Check: each command ends with `BUILD SUCCESSFUL`.

**Path-length note.** If AAPT2 fails with `Daemon startup failed … Windows
Universal C Runtime`, the cause is Windows' 260-character path limit (a very
deep project folder or `GRADLE_USER_HOME`). Move the project to a shorter
path, enable Windows long paths, or add
`-Pandroid.aapt2FromMavenOverride=$env:ANDROID_HOME\build-tools\35.0.0\aapt2.exe`
to the Gradle command.

### 6. Create the emulator (AVD)

1. Check hardware acceleration:
   ```powershell
   emulator -accel-check
   ```
   Expect `WHPX ... is installed and usable`. If not, enable the Windows
   features **Windows Hypervisor Platform** and **Virtual Machine Platform**
   (*Turn Windows features on or off*), then reboot.
2. In Android Studio, open **Device Manager → + → Create Virtual Device**,
   choose **Pixel 6**, then the system image **API 36, x86_64, "Google APIs"**
   or **"Google Play"** (click the download arrow next to it). Finish.

Command-line alternative, after installing the image with the SDK Manager:
```powershell
avdmanager create avd -n sb36 -k "system-images;android-36;google_apis;x86_64" -d pixel_6
```

### 7. Prepare your laptop microphone (only for speech input)

1. **Settings → Privacy & security → Microphone**: turn on *Microphone access*
   and *Let desktop apps access your microphone*.
2. **Settings → System → Sound → Input**: choose your real microphone (for
   example *Microphone Array (Realtek)*) as the default input. The emulator
   records from the Windows **default** input device. Virtual devices such as
   *Steam Streaming Microphone* only give silence.

### 8. Start the emulator with microphone input

By default the emulator **sends silence** instead of your microphone audio.
Turn host audio on in one of these ways:

- **Command line (recommended):**
  ```powershell
  emulator -avd sb36 -allow-host-audio
  ```
  Use your AVD name; `emulator -list-avds` lists them. Do **not** add
  `-no-audio`, which disables audio completely.
- **From Android Studio:** start the AVD, then in the emulator toolbar open
  **⋯ (Extended controls) → Microphone** and turn on **Virtual microphone uses
  host audio input**. This switch resets every time the emulator restarts.

Wait until the Android home screen appears. Keep the emulator window open:
closing it shuts the virtual device down.

### 9. Install and start the app

In Android Studio, select the emulator in the device drop-down and press
**Run ▶**. Or from the command line:

```powershell
adb devices                                           # should list emulator-5554  device
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n org.signbridge.app/.MainActivity
```

### 10. Type Arabic in the emulator

Your laptop keyboard can't type Arabic into the emulator. Use one of these:

- **Easiest:** at the bottom of the app, tap **العبارات المدعومة** (supported
  phrases), search if you like, then tap a phrase. It is copied into the text field.
- **Paste from Windows:** copy Arabic text on the laptop, then in the emulator
  long-press the text field → **Paste**. The emulator shares the clipboard.
- **Arabic on-screen keyboard:** tap the text field, then open the keyboard's
  ⚙ settings (Gboard) → **Languages → Add keyboard → العربية**. Switch
  keyboards with the 🌐 key.

Then tap **ترجم إلى لغة الإشارة**.

### 11. Supported demo phrases (exact text)

All are demo records. No reviewed sign video exists yet, so the expected
result for each is **"العبارة معروفة، لكن فيديو الإشارة المعتمد غير متوفر بعد"**
(phrase known, sign video not supplied). The one exception is the playback
test.

| Phrase to type | Approved aliases (same result) | Content ID |
|---|---|---|
| `السلام عليكم` | `سلام عليكم` | `greeting.salam` |
| `وعليكم السلام` | – | `greeting.salam_reply` |
| `صباح الخير` | – | `greeting.good_morning` |
| `شكرا` | `شكرا لك` | `courtesy.thank_you` |
| `كيف حالك` | `كيف الحال`, `كيفك` | `question.how_are_you` |
| `أحتاج مساعدة` | `أحتاج إلى مساعدة` | `request.need_help` |
| `أين دورة المياه` | `وين دورة المياه` | `question.where_restroom` |
| `مع السلامة` | – | `farewell.goodbye` |
| `اختبار تشغيل الفيديو` | – | `demo.playback_test`: plays the test-pattern clip under a red "playback test only, not sign language" banner |

Diacritics, hamza alef forms (`أ إ آ ٱ → ا`) and punctuation are ignored. `ة/ه` and `ى/ي` are **not** (they can
distinguish different words); a sentence differing only in those is offered as an explicit suggestion. So
`السَّلامُ عليكم!` also matches. Other inputs to try:

| Input | Expected result |
|---|---|
| `السلام عليكم كيف حالك` | Two separate phrases, explicitly *not* a sentence translation |
| `السلام عليكم يا أحمد` | Partial: `يا أحمد` listed as unsupported |
| `أين المحطة` | Unsupported |
| `السلام` | Unsupported. A single word of a phrase is not matched on its own. |

### 12. Test real Arabic speech

1. Tap the microphone button. On the first tap, allow the permission (**While
   using the app**).
2. Say one short phrase from the table, for example *"السلام عليكم"*, then stop
   talking. Recording also stops after 15 seconds, or tap the button again.
3. Read the result carefully. These are **different** levels of success:

| What you see | What it proves |
|---|---|
| Red stop button, "أستمع إليك…", level bar | Only that a recognition session started. **Not** that audio arrives or that Arabic works. |
| The level bar **moves while you speak** | Your laptop's audio reaches the emulator |
| "جارٍ معالجة الكلام…" then **Arabic text appears in the text field** | **Real transcription worked.** Check that the text matches what you said. |
| `لم يُلتقط أي كلام` / `لم يُتعرَّف على كلام واضح` | The session ran but no usable speech was recognised (silence, wrong input device, or host audio off) |
| `اللغة العربية غير متاحة…` | The emulator's speech service does not offer Arabic |
| `تعذّر الاتصال بخدمة التعرف…` | The speech service needed the network and failed |
| `لا توجد خدمة تعرّف على الكلام…` | The system image has no recognition service (use a Google APIs / Google Play image) |

The small grey line under the button says which recognizer was used. On the
tested emulator image it reported that on-device recognition does not support
Arabic, so the **system service is used and may send audio over the network**.
The emulator needs internet access for that.

Typed input (steps 10–11) always works, even if speech does not.

### Troubleshooting

- **Level bar never moves, or "no speech captured" every time:** **both** steps
  7 and 8 are needed; either one alone still gives silence. Check that the
  emulator was started with `-allow-host-audio` or the Extended-controls switch
  is on (an emulator started from Android Studio has it off, and it resets on
  every restart), that the Windows default input is the real microphone and not
  a virtual one such as *Steam Streaming Microphone*, and that microphone
  privacy allows desktop apps. In logcat this shows up as
  `NO_SPEECH_DETECTED` from the speech service.
- **Offline Arabic is not available on the emulator:** the API 36 Google APIs
  image has no on-device Arabic pack (logcat: `MDD does not support locale:
  ar-SA`), so recognition always uses the online service and needs internet.
- **`adb` says "waiting for device" or "error: closed":** the emulator window
  was closed or the emulator stopped. Start it again (step 8).
- **Mic permission was denied permanently:** tap **فتح الإعدادات** in the app,
  or run `adb shell pm grant org.signbridge.app android.permission.RECORD_AUDIO`.

## Run on a phone (when one is available)

1. On the phone, enable **Developer options → USB debugging**, connect it, and
   accept the authorisation prompt.
2. Run `adb install -r app\build\outputs\apk\debug\app-debug.apk`, or press
   **Run** in Android Studio.
3. Speech input needs a recognition service with Arabic (on most phones, the
   Google app). For on-device recognition, download the Arabic offline speech
   pack in the phone's voice-input settings.

## Architecture

```
app/src/main/java/org/signbridge/app/
├── speech/        SpeechRecognitionEngine (interface) ← AndroidSpeechRecognitionEngine; SpeechLanguage + SpeechLanguagePreference
├── text/          ArabicNormalizer, TextScripts (Arabic / Latin / mixed) (pure Kotlin)
├── translation/   PhraseTranslator (interface) ← CatalogPhraseTranslator → PhraseMatcher; SupportedSentences (search/suggest)
│                  EnglishToArabicTranslator (interface) ← MlKitEnglishToArabicTranslator
│                  TranslationResult (matched IDs + unsupported text), TranslationOutcome/Verdict
│                  TranslationService (interface) ← DefaultTranslationService
├── media/         MediaResolver (interface) ← ContentMediaResolver; MediaPolicy (pure, single gate)
├── playback/      SignPlayer (interface) ← ExoSignPlayer (Media3)
├── content/       CatalogManifest/Parser/Validator, CatalogProvider ← RoomCatalogRepository, db/ (Room)
├── memo/          Memo, MemoDao/Entity (Room), MemoRepository ← RoomMemoRepository
├── ui/            TranslatorViewModel/Screen, MemosViewModel/Screen (Compose), theme/
├── SignBridgeApp  AppContainer: manual wiring; swap implementations here
└── MainActivity
```

Data flow: speech → editable transcript → `PhraseTranslator` (matching only)
→ `MediaResolver`/`MediaPolicy` (media only) → `TranslationOutcome` → UI →
`SignPlayer`. Each arrow crosses an interface, so you can replace speech
recognition (for example with an embedded model) or translation (for example a
reviewed sentence-level model) without touching the other layers.
`MediaPolicy` is the only place that decides whether a clip may play.

The Room database (`sign_catalog.db`, version 3) holds the catalog index and
the memos. Every version step has an explicit migration (1→2 adds the
provenance columns, 2→3 adds `memos`). There is no destructive fallback, so a
missing migration fails loudly instead of deleting memos. Catalog imports
only replace catalog tables. Migrations are tested on a device by
`app/src/androidTest/.../CatalogDatabaseMigrationTest.kt`. Run them with
`adb install -r -t` of the test APK and `am instrument`, not
`connectedAndroidTest`, which uninstalls the app and its data afterwards (see
[docs/DEMO_WALKTHROUGH.md](docs/DEMO_WALKTHROUGH.md)).

## Dependency versions

| Component | Version | Why |
|---|---|---|
| Android Gradle Plugin | 8.13.2 | Latest 8.x. The newest androidx releases (core 1.19, lifecycle 2.11, Compose UI 1.12) need AGP 9.1+ and compileSdk 37, so this project stays on the mature AGP 8 / SDK 36 line. |
| Gradle | 8.14.3 | Supported by AGP 8.13. Wrapper checksum verified. |
| Kotlin / KSP | 2.2.21 / 2.2.21-2.0.5 | Matching pair. All libraries below are built with Kotlin ≤ 2.2. |
| compileSdk / targetSdk / minSdk | 36 / 36 / 26 | |
| Compose BOM | 2026.06.01 | Compose UI 1.11.4, Material 3 1.4.0 (newest BOM accepting compileSdk 36) |
| core-ktx / activity-compose / lifecycle | 1.18.0 / 1.12.4 / 2.10.0 | Newest releases accepting compileSdk 36 |
| Room | 2.8.5 | via KSP |
| Media3 | 1.11.1 | |
| kotlinx-coroutines / serialization | 1.10.2 / 1.9.0 | |
| ML Kit Translate | 17.0.3 | Latest on Google's Maven (checked 2026-11-03). On-device English → Arabic. Adds a native library of about 17 MB per CPU type: the debug APK, which bundles all four, is about 81 MB; an App Bundle install only gets the phone's own type. |

Moving to AGP 9 means raising compileSdk to 37 and switching to AGP's built-in
Kotlin support. Treat that as a separate upgrade step.

## Verification status (2026-10-06)

The machine used for development had no JDK or Android SDK. Verification used
a portable Temurin JDK 17.0.20.1, Android SDK (platform 36, build-tools
35.0.0) and emulator installed in a temporary folder, with
`-Pandroid.aapt2FromMavenOverride` because of the long temp path (see the
path-length note above).

**Performed:**

| Check | Result |
|---|---|
| `assembleDebug` (clean) | ✅ `app-debug.apk` built. No Kotlin compiler warnings. |
| `testDebugUnitTest` | ✅ 55 tests, 0 failures: normalizer (6), phrase matcher incl. aliases / unsupported / partial / multi-phrase (11), media policy (4), translation outcome incl. missing & unreviewed media (10), catalog validator + bundled & example catalogs (12), ViewModel session / stale-result / lifecycle (12) |
| `lintDebug` | ✅ No issues found |
| Emulator (API 36 Google APIs x86_64, WHPX) | ✅ App launches without crashes; Arabic RTL layout; "sign video not supplied" result for `السلام عليكم`; playback-test clip plays with warning banner, pause/play, replay and 0.5× speed; mic permission requested on first tap; listening state with level meter and cancel; mode note correctly reported the system service (no on-device Arabic on that image); pressing Home stopped the active `VOICE_RECOGNITION` recording (confirmed in `dumpsys audio`) and the app came back idle. **Note:** that run used `-no-audio`, so it checked UI states and microphone release only, not speech. |
| Emulator with `-allow-host-audio` | ⚠️ Partial. Host microphone input enabled (emulator log: "Allowing host microphone input"), and a session opened an active `VOICE_RECOGNITION` recording through *Speech Services by Google*. The emulator was closed before a result came back, so Arabic transcription was not verified in that run. |
| Speech language selector and English → Arabic (2026-11-03, same AVD) | ✅ Tested by hand by the project owner: English speech is transcribed when **English** is selected, and **ترجمة إلى العربية** downloaded the ML Kit model and produced Arabic that could then be translated to sign language. ⚠️ **Auto** did not switch languages with the online Google recognizer (English speech stayed in Arabic), so it is marked experimental and Arabic is the default. 112 unit tests passed and lint reported no issues. |
| Live Arabic speech (2026-11-03, AVD `MyLecture_API36`, emulator started from Android Studio) | ✅ Arabic speech was transcribed and the flow worked end to end, tested by hand by the project owner on the laptop microphone. The app requested `ar-SA`; recognition ran through the **online** Google service, since the image has no offline Arabic pack. It needed both the Windows default input set to the real microphone and the emulator's *Virtual microphone uses host audio input* switch on. With either missing, the service returned `NO_SPEECH_DETECTED`. |

**Isharah educational previews (2026-10-21, AVD `MyLecture_API36`, API 36):**
8 clips imported from Isharah-500 signer `00` into the device folder. The device
catalog loaded with no errors. For each clip: preview verdict shown, no
auto-play, played after tapping عرض (screen motion measured in the video area
during playback), reached the end without errors. Square 256×256 clips are shown
uncropped. 64 unit tests passed, lint reported no issues.

**Milestone 3 (2026-10-21, same AVD):** see the acceptance table in
[docs/DEMO_WALKTHROUGH.md](docs/DEMO_WALKTHROUGH.md#what-was-verified-2026-10-21).
101 unit tests and 3 on-device migration tests passed, and lint reported no
issues. The quick-start scripts were run on this one development laptop only,
not on a second machine.

**Not verified here (needs your phone):**

- **Live Arabic speech on a physical phone.** Verified on the emulator only (online recognition, 2026-11-03, see above). Speech-error recovery is covered by unit tests only.
- **First-time setup on a second machine: unverified.** The download, licence and AVD-creation paths of `setup-android.ps1` have not been run on a machine without tooling.
- On-device recognition with an installed Arabic model (Android 13+).
- Physical-device performance, TalkBack walkthrough, rotation during listening, and typing Arabic with a real keyboard (adb cannot type Arabic, so the emulator test used the phrase list).
- Release (`assembleRelease`) build and signing. Not attempted.

## Remaining content dependencies

- Reviewed Saudi Sign Language videos for each phrase, recorded by and
  approved by fluent Deaf signers.
- Confirmation by the same reviewers of the phrase list and every alias. The
  current aliases are placeholders.
- A decision on who may sign off content (`reviewedBy`) and how review records
  are kept.

Until then every phrase resolves to "sign video not supplied", by design.
