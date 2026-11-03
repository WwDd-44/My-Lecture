# Isharah educational previews

My-Lecture can show a small number of complete-sentence Saudi Sign Language
clips from the **Isharah** research dataset as clearly labelled
**educational previews**. This is for the university course project
(non-commercial, educational). It is **not** an approved translation feature.

## Terms of use (read before downloading)

Source: <https://snalyami.github.io/Isharah_CSLR/> (read 2026-10-20). Summary of
the official "Usage License" section. The page itself is authoritative.

- The dataset is made available **for academic research and educational
  purposes only**. Downloading or using it means you agree to the terms.
- Publications, reports and theses using it must cite the Isharah paper (below).
- The dataset, **or any substantial portion of it**, may **not** be
  redistributed, republished, sublicensed or hosted elsewhere **without prior
  written permission** from the dataset authors.
- No commercial use (products, services, commercial model development) without
  prior written permission.
- Do **not** try to identify, contact or determine the identity of anyone
  appearing in the dataset.
- For other uses, contact `snalyami@iau.edu.sa`.

What this means for the project:

- **Permission obtained.** The project has prior written permission from the
  dataset authors to include the 8 converted preview clips and their catalog
  entries in this repository and in the APK. They are bundled under
  `app/src/main/assets/content/` (`catalog.json` and `videos/isharah500.*.mp4`),
  so a fresh clone builds and runs with them. No device import is needed.
- The permission covers those bundled clips only. The raw dataset (signer zips,
  frames, annotation files) stays outside the repository; don't commit, upload or
  share it. Adding more clips to the bundle needs the same permission.
- Citation and the other terms (non-commercial, educational use, no attempt to
  identify signers) still apply to the bundled clips.
- Coming from a dataset is **provenance, not review**. Clips stay
  `EDUCATIONAL_PREVIEW` until fluent Deaf signers review them for this app.

Citation:

> S. Alyami, H. Luqman, S. Al-Azani, M. Alowaifeer, Y. Alharbi, Y. Alonaizan,
> "Isharah: A Large-Scale Multi-Scene Dataset for Continuous Sign Language
> Recognition," *IEEE Transactions on Multimedia*, 2026,
> doi:10.1109/TMM.2026.3664959.

## What the downloaded data looks like (verified)

| Item | Finding |
|---|---|
| Official sample (Google Drive "Download Sample") | `13_0508.mp4` (HEVC 1920×1080, rotation −90°, 9.0 s, mono AAC) and `annotation.txt` (UTF-8, `Gloss` / `Arabic` / `English` lines). `13_0508` is **not** in Isharah-500. |
| Isharah-500 share folder `isharah500_compressed` | `00.zip` … `14.zip` (one per signer, 1.0–3.4 GB each), `Isharah500 Readme.docx`, `Annotations/{SI,US}/{train,dev,test}.txt` |
| Annotation files | UTF-8, CRLF, header `id|gloss|text`. `text` = Arabic translation, `gloss` = sign glosses. 7,500 IDs = 15 signers × 500 sentences. The same sentence number has the same text for every signer. SI and US are two splits of the same clips. |
| Signer zip (checked `00.zip`, 1,049,056,029 bytes) | **No video files.** 500 folders `00/00_NNNN/` holding `frame0000.jpg`, `frame0001.jpg`, … 78,395 JPEGs in total. |
| Frames | 256×256, no EXIF orientation. Wider original frames appear to have been resized to the square by the dataset publishers; the original aspect is not recorded. |
| Frame rate | **Not stated** by the dataset or the paper. 30 fps is assumed (the official sample MP4 is 29.97 fps). This is recorded in each entry's `processing.notes`. |

## Steps (Windows)

These steps are only for **regenerating** the clips or making a different set.
The 8 example clips are already bundled in the APK, so a normal clone does not
need them.

1. Download from the official page into a folder **outside the repository**:
   - `Isharah500 Readme.docx` and the `Annotations` folder;
   - one signer zip, e.g. `00.zip` (the smallest, about 1 GB).

   Layout:
   ```
   %USERPROFILE%\Datasets\Isharah\isharah500\
     Annotations\SI\{train,dev,test}.txt
     Annotations\US\{train,dev,test}.txt
     00.zip
   ```
2. Extract only the sample folders you need (example IDs below):
   ```powershell
   cd $env:USERPROFILE\Datasets\Isharah\isharah500
   foreach ($id in '0366','0067','0246','0247','0248','0274','0091','0270') { tar -xf 00.zip "00/00_$id" }
   ```
3. Build the device catalog and clips (needs Python 3.9+ and ffmpeg; Pillow
   optional). The tool refuses to write inside the Git repository.
   ```powershell
   python tools\isharah_import.py `
     --dataset-root $env:USERPROFILE\Datasets\Isharah\isharah500 `
     --ids 00_0366,00_0067,00_0246,00_0247,00_0248,00_0274,00_0091,00_0270 `
     --out $env:USERPROFILE\Datasets\Isharah\app-content `
     --download-id "Isharah-500 share folder isharah500_compressed, file 00.zip" `
     --accessed-on 2026-10-20
   ```
   For each ID it copies the Arabic `text` and `gloss` **verbatim**, checks that
   frames are contiguous, of one size and without EXIF rotation, and encodes them
   unchanged (no resize, crop, rotation, trimming or concatenation, no audio) to
   H.264. It then writes `catalog.json` (schema 2) with `source` and `processing`
   records.
4. Copy to the emulator. Easiest, with checks first and nothing deleted:
   ```powershell
   powershell -ExecutionPolicy Bypass -File scripts\load-local-content.ps1 -ContentPath "$env:USERPROFILE\Datasets\Isharah\app-content"
   ```
   Or by hand (start the app once first, so its folder exists):
   ```powershell
   $R = "/sdcard/Android/data/org.signbridge.app/files/content"
   adb shell mkdir -p "$R/videos"
   adb push $env:USERPROFILE\Datasets\Isharah\app-content\catalog.json "$R/"
   Get-ChildItem $env:USERPROFILE\Datasets\Isharah\app-content\videos\*.mp4 | ForEach-Object { adb push $_.FullName "$R/videos/" }
   ```
   Restart the app or tap **إعادة تحميل المحتوى**. The device catalog
   *replaces* the bundled demo catalog while it is present. To go back to the
   bundled catalog, run `adb shell rm -r /sdcard/Android/data/org.signbridge.app/files/content`.

## How previews behave in the app

- The result says the phrase exists in a research dataset and can be viewed
  **as an educational preview only; this is not an approved translation**.
- The clip is **never auto-played**: the user must tap **عرض**.
- While it plays, a notice shows the disclaimer, dataset, sample ID, original
  Arabic text and citation.
- The video box takes the clip's own aspect ratio, and the player scales the
  clip to fit, so nothing is cropped. The larger view does the same on a black
  background; square clips stay square and are never stretched.
- The notice explains that the clip was **reconstructed from the dataset's
  still frames at an assumed frame rate** (`processing.assumedFrameRate`, 30),
  so the original signing speed is not verified and "1×" means the assumed rate.
- `APPROVED` content behaves exactly as before: only `APPROVED`, non-demo
  entries with an existing file produce a completed translation.

## Example IDs used for the course demo

Signer `00`, all listed in `Annotations/SI/train.txt` and `Annotations/US/train.txt`:
`00_0366`, `00_0067`, `00_0246`, `00_0247`, `00_0248`, `00_0274`, `00_0091`, `00_0270`.

These 8 clips are the ones bundled in the APK. Teammates get them by cloning;
they don't need the dataset unless they regenerate or extend the set.

Their Arabic texts and glosses are in the bundled `catalog.json` only, as part
of the permitted clips; the annotation files themselves stay with the dataset.
The import tool reads them verbatim from the annotation files. The dataset writes Arabic without hamza and often with ه where standard
spelling has ة. Matching ignores the hamza difference (`أين` matches `اين`) but
not `ة/ه`. Typing the standard spelling of such a sentence shows it as an
explicit **spelling-variant suggestion** to choose, not as a match. The dataset
text is stored and shown unchanged, and no aliases are added to preview entries
(see CONTENT_GUIDE.md).
