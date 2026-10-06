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
| `schemaVersion` | yes | Must be `1`. |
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

Unknown fields are rejected, so typos such as `"alias"` instead of `"aliases"`
fail loudly instead of being ignored.

### Review status → what the app does

| `reviewStatus` | Matched? | Video played? | Shown to the user as |
|---|---|---|---|
| `APPROVED` | yes | yes, if the file exists | **Translation** (only this status, with an existing file, produces one) |
| `PENDING_REVIEW` | yes | **never** | "The video has not been reviewed yet" |
| `DEMO_PLACEHOLDER` | yes | no | "Sign video not supplied yet" |
| `PLAYBACK_TEST` | yes | yes | "Playback test only, not sign language" (red banner) |
| `REJECTED` | **no** | no | Treated as unsupported text |

If a file named in `mediaPath` is missing, the app shows "video file not
found" and does not count the result as a translation.

### Validation (whole catalog is rejected on any error)

- duplicate or malformed IDs, or an unknown `reviewStatus`
- `APPROVED` without `mediaPath`, `reviewedBy` or a valid `reviewedOn`, or marked `demo`
- `DEMO_PLACEHOLDER` or `PLAYBACK_TEST` not marked `demo`
- an unsafe `mediaPath`
- the same phrase or alias (after Arabic normalization) used by two entries

Duplicate aliases inside one entry only produce a warning.

Matching normalization (used for both validation and matching) removes
tashkeel and tatweel, unifies `أ إ آ ٱ → ا`, `ى → ي` and `ة → ه`, and ignores
punctuation. Write phrases normally; you don't need to add spelling variants
that differ only in these respects.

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
