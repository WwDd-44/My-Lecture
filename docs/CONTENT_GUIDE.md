# Adding reviewed phrases and sign videos

The app's behaviour is driven entirely by one content catalog (`catalog.json`)
plus video files. Adding, correcting or withdrawing content never requires
changing Kotlin code.

## Ground rules

1. **Target language:** Saudi Sign Language (ISO 639-3 `sdl`). Every phrase,
   alias and video must be validated by fluent Deaf signers of Saudi Sign
   Language before it is marked `APPROVED`.
2. **No invented signs.** Do not add videos made by non-signers, generated
   avatars, or clips from other sign languages unless reviewers have approved
   them for this purpose.
3. **Phrase level only.** Each entry is one complete phrase with its own
   reviewed video. The app never builds a sentence by joining word videos. If a
   longer utterance is needed, record and review it as its own entry.
4. **Aliases mean the same thing.** An alias is another wording with the
   *same meaning and the same sign*. Wording with a different meaning gets its
   own entry and video.

## Catalog file

| Field | Required | Notes |
|---|---|---|
| `schemaVersion` | yes | `1`, or `2` to use `source`, `processing` or `EDUCATIONAL_PREVIEW`. Schema-1 catalogs stay valid. |
| `catalogVersion` | yes | Integer ≥ 1. Increase it on every content release. |
| `signLanguage` | yes | `sdl`. Can be overridden per entry. |
| `signLanguageName` | no | Shown in the app. |
| `notice` | no | Free text for maintainers. |
| `entries[].id` | yes | Stable ID, lower-case ASCII words joined by `.` `_` or `-` (e.g. `greeting.salam`). Never reuse an ID for a different meaning. |
| `entries[].phraseAr` | yes | Canonical Arabic phrase. |
| `entries[].aliases` | no | Approved alternative wordings with the same meaning. |
| `entries[].mediaPath` | for `APPROVED` | Relative to the catalog folder, e.g. `videos/greeting.salam.v1.mp4`. Must not contain `..`, a drive letter, or a leading `/`. |
| `entries[].contentVersion` | yes | Increase it when the video or the wording changes. |
| `entries[].reviewStatus` | yes | See below. |
| `entries[].reviewedBy` | for `APPROVED` | Reviewer or panel identifier. |
| `entries[].reviewedOn` | for `APPROVED` | `YYYY-MM-DD`. |
| `entries[].reviewNotes` | no | Signer, session, reviewer comments. |
| `entries[].demo` | no | `true` only for demo and playback-test records. |
| `entries[].source` | schema 2; required for `EDUCATIONAL_PREVIEW` | Provenance of third-party content: `dataset`, `downloadId`, `sampleId`, `annotationFile`, `originalText`, `originalGloss`, `citation`, `doi`, `termsUrl`, `accessedOn` (`YYYY-MM-DD`). Copied verbatim from the source. |
| `entries[].processing` | schema 2, optional | `sourceFile`, `sourceSha256`, `outputSha256`, `command`, `notes`, `assumedFrameRate`: what was done to the original media. Set `assumedFrameRate` (frames per second, > 0 and ≤ 120) when the clip was encoded from still frames whose real rate is unknown; the app then tells viewers the speed is not verified. |

Unknown fields are rejected, so typos such as `"alias"` instead of `"aliases"`
fail loudly instead of being ignored.

### Review status → what the app does

| `reviewStatus` | Matched? | Video played? | Shown to the user as |
|---|---|---|---|
| `APPROVED` | yes | yes, if the file exists | **Translation** (only this status, with an existing file, produces one) |
| `PENDING_REVIEW` | yes | **never** | "The video has not been reviewed yet" |
| `DEMO_PLACEHOLDER` | yes | no | "Sign video not supplied yet" |
| `PLAYBACK_TEST` | yes | yes | "Playback test only, not sign language" (red banner) |
| `EDUCATIONAL_PREVIEW` | yes | **only when the user taps عرض**, never auto-played | "Educational preview, not an approved translation", with source and citation shown. Never a completed translation. |
| `REJECTED` | **no** | no | Treated as unsupported text |

If a file named in `mediaPath` is missing, the app shows "video file not
found" and does not count the result as a translation.

### Validation (whole catalog is rejected on any error)

- duplicate or malformed IDs, or an unknown `reviewStatus`
- `APPROVED` without `mediaPath`, `reviewedBy` or a valid `reviewedOn`, or marked `demo`
- `DEMO_PLACEHOLDER` or `PLAYBACK_TEST` not marked `demo`
- an unsafe `mediaPath`
- the same phrase or alias (after Arabic normalization) used by two entries

- `EDUCATIONAL_PREVIEW` without `source` or `mediaPath`, with aliases, with
  `reviewedBy`/`reviewedOn`, marked `demo`, or whose `phraseAr` differs from
  `source.originalText` (after normalization)
- `source`, `processing` or `EDUCATIONAL_PREVIEW` in a schema-1 catalog

Duplicate aliases inside one entry only produce a warning.

Provenance is not review. A dataset clip only becomes `APPROVED` after fluent
Deaf signers review it for this app (then `reviewedBy`/`reviewedOn` are
filled in, and `source` can stay). For the Isharah workflow see
[ISHARAH_INTEGRATION.md](ISHARAH_INTEGRATION.md).

Matching normalization (used for both validation and matching) is deliberately
small. It only:

- removes tashkeel and tatweel, and ignores punctuation;
- unifies the hamza/madda alef forms `أ` (U+0623), `إ` (U+0625), `آ` (U+0622)
  and `ٱ` (U+0671) to `ا` (U+0627), in any position in a word.

**Known ambiguity of the alef rule:** words that differ only in that letter
become equal, for example the particles `إن`/`أن`, `أكل` (ate) / `آكل` (I eat)
and `إمام` (imam) / `أمام` (in front of). It is kept because keyboards,
recognizers and datasets often drop the hamza (`انا`/`أنا`, `اين`/`أين`), and
catalog entries are whole sentences, so one merged word can't by itself match
a different sentence. `ArabicNormalizerTest` pins down this behaviour.

It does **not** treat `ة`/`ه` or `ى`/`ي` as equal, because those merge
different words (`كتابة` writing / `كتابه` his book, `عمة` aunt / `عمه` his
uncle, `على` on / `علي` Ali). There is no stemming, synonym or fuzzy matching,
and the stored phrase text is never changed.

When input differs from a supported sentence *only* in `ة/ه` or `ى/ي` (for
example `في المدرسة` typed for a catalog sentence written `في المدرسه`), the app
does **not** call it a match. It shows the result as unsupported and offers that
sentence as a **spelling-variant suggestion** the user must choose explicitly.
Choosing it puts the catalog's own text in the field; nothing plays until the
user asks. Don't add such spellings as aliases to `EDUCATIONAL_PREVIEW` entries:
aliases must be reviewed, and previews may not have any.

## Video recommendations

- MP4 (H.264, `yuv420p`), 720p or lower, 24–30 fps. Audio is not needed.
- Plain background, the signer's full signing space visible, consistent framing and lighting.
- File name `<id>.v<contentVersion>.mp4` so a revised video never overwrites a reviewed one.

## Path A: bundle content in the APK (release builds)

1. Copy the videos into `app/src/main/assets/content/videos/`.
2. Edit `app/src/main/assets/content/catalog.json`:
   - replace the demo record with a reviewed entry (see `docs/catalog.example.json`),
     set `"demo": false`, `reviewStatus`, `reviewedBy`, `reviewedOn` and `mediaPath`;
   - increase `catalogVersion`.
3. Run the content checks and rebuild:
   ```powershell
   .\gradlew.bat testDebugUnitTest assembleDebug
   ```
   `CatalogValidatorTest` validates the bundled catalog and checks that every
   `mediaPath` exists.
   > **Update this test when you add real content.** Its last case asserts that
   > the bundled catalog contains *no* `APPROVED` entries and only demo records,
   > which keeps the prototype honest. Once reviewed videos are added, remove
   > those two assertions and keep the validity and media-exists checks.
4. Install the new APK. On start-up the app sees the changed catalog and
   re-imports it into its local Room database.

## Path B: load content on a device without rebuilding (review sessions)

The app first looks for a catalog in its app-specific folder:

```
/sdcard/Android/data/org.signbridge.app/files/content/catalog.json
/sdcard/Android/data/org.signbridge.app/files/content/videos/...
```

```powershell
adb shell mkdir -p /sdcard/Android/data/org.signbridge.app/files/content/videos
adb push catalog.json /sdcard/Android/data/org.signbridge.app/files/content/
adb push videos\. /sdcard/Android/data/org.signbridge.app/files/content/videos/
```

Then tap **إعادة تحميل المحتوى** (reload content) at the bottom of the screen.
If the device catalog has errors, it is rejected in full, the bundled catalog
is used instead, and the errors are listed on screen. This folder is deleted
when the app is uninstalled.

## Changing or withdrawing content

- **Corrected video:** add a new file (`…v2.mp4`), point `mediaPath` at it,
  increase `contentVersion`, and get it reviewed again. Use `PENDING_REVIEW`
  until it is approved.
- **Withdraw:** set `reviewStatus` to `REJECTED`. Keep the ID so it is never reused.
