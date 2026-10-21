#!/usr/bin/env python3
"""Build a device-folder content catalog from locally downloaded Isharah clips.

Isharah (https://snalyami.github.io/Isharah_CSLR/) is a Saudi Sign Language
research dataset licensed for non-commercial academic research and education
only; redistribution, republishing or hosting of the dataset or any
substantial portion of it needs prior written permission from its authors.
This script only converts files the user has already downloaded, and writes
the result OUTSIDE this Git repository. It never downloads, uploads or
redistributes anything. See docs/ISHARAH_INTEGRATION.md.

What it does, per selected sample ID (e.g. 00_0366):
  * reads the Arabic text and gloss verbatim from the official annotation files
    (Annotations/{SI,US}/{train,dev,test}.txt, format `id|gloss|text`);
  * checks the frame folder <dataset-root>/<signer>/<id>/frameNNNN.jpg
    (contiguous numbering, identical dimensions, no EXIF rotation);
  * encodes the frames, unchanged in size and order, to H.264 MP4 at --fps
    (the frame rate is not stated in the dataset, so it is recorded as an
    assumption); no resizing, cropping, rotation, trimming or concatenation;
  * writes videos/<entry-id>.mp4 and a schema-2 catalog.json whose entries are
    EDUCATIONAL_PREVIEW with full provenance and processing records.

Requirements: Python 3.9+, ffmpeg and ffprobe on PATH (or --ffmpeg/--ffprobe).
Pillow is optional; with it, EXIF orientation is checked for every frame.
"""

from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import os
import re
import shlex
import subprocess
import sys
from pathlib import Path

DATASET_TERMS_URL = "https://snalyami.github.io/Isharah_CSLR/"
CITATION = (
    "Alyami, S., Luqman, H., Al-Azani, S., Alowaifeer, M., Alharbi, Y., Alonaizan, Y. "
    "Isharah: A Large-Scale Multi-Scene Dataset for Continuous Sign Language Recognition. "
    "IEEE Transactions on Multimedia, 2026."
)
DOI = "10.1109/TMM.2026.3664959"
SAMPLE_ID = re.compile(r"^(\d{2})_(\d{4})$")
FRAME_NAME = re.compile(r"^frame(\d{4})\.jpg$")


def fail(msg: str) -> None:
    sys.exit(f"error: {msg}")


def load_annotations(root: Path) -> dict[str, dict]:
    """Returns id -> {gloss, text, files}; fails if two files disagree about an ID."""
    rows: dict[str, dict] = {}
    files = sorted((root / "Annotations").glob("*/*.txt"))
    if not files:
        fail(f"no annotation files under {root / 'Annotations'}")
    for f in files:
        rel = f.relative_to(root).as_posix()
        lines = f.read_text(encoding="utf-8-sig").splitlines()
        if not lines or lines[0].strip() != "id|gloss|text":
            fail(f"{rel}: unexpected header {lines[:1]}")
        for n, line in enumerate(lines[1:], start=2):
            if not line.strip():
                continue
            parts = line.split("|")
            if len(parts) != 3:
                fail(f"{rel}:{n}: expected 3 fields, got {len(parts)}")
            sid, gloss, text = parts
            row = rows.setdefault(sid, {"gloss": gloss, "text": text, "files": []})
            if (row["gloss"], row["text"]) != (gloss, text):
                fail(f"{sid}: annotation differs between {row['files']} and {rel}")
            row["files"].append(rel)
    return rows


def frame_files(folder: Path) -> list[Path]:
    if not folder.is_dir():
        fail(f"frame folder not found: {folder} (extract it from the signer zip first)")
    frames = sorted(p for p in folder.iterdir() if p.is_file())
    numbers = []
    for p in frames:
        m = FRAME_NAME.match(p.name)
        if not m:
            fail(f"unexpected file in {folder}: {p.name}")
        numbers.append(int(m.group(1)))
    if numbers != list(range(len(numbers))) or not numbers:
        fail(f"{folder}: frames are not contiguous from frame0000.jpg")
    return frames


def probe_size(ffprobe: str, path: Path) -> tuple[int, int]:
    out = subprocess.run(
        [ffprobe, "-v", "error", "-select_streams", "v:0", "-show_entries", "stream=width,height",
         "-of", "csv=p=0", str(path)],
        check=True, capture_output=True, text=True,
    ).stdout.strip()
    w, h = (int(x) for x in out.split(",")[:2])
    return w, h


def check_frames(frames: list[Path], ffprobe: str) -> tuple[int, int, str]:
    """All frames must share one size and carry no EXIF rotation (so nothing is rotated twice)."""
    try:
        from PIL import Image  # optional
    except ImportError:
        Image = None
    if Image is None:
        size = probe_size(ffprobe, frames[0])
        if probe_size(ffprobe, frames[-1]) != size:
            fail(f"{frames[0].parent}: first and last frame sizes differ")
        return size[0], size[1], "first/last frame size checked with ffprobe; EXIF not checked (Pillow missing)"
    sizes = set()
    for p in frames:
        with Image.open(p) as im:
            sizes.add(im.size)
            orientation = im.getexif().get(274)
            if orientation not in (None, 1):
                fail(f"{p}: EXIF orientation {orientation}; refusing to guess a rotation")
    if len(sizes) != 1:
        fail(f"{frames[0].parent}: mixed frame sizes {sorted(sizes)}")
    w, h = sizes.pop()
    return w, h, "all frames checked: identical size, no EXIF rotation"


def sha256_frames(frames: list[Path]) -> str:
    """SHA-256 over every frame's name and bytes, in frame order."""
    digest = hashlib.sha256()
    for p in frames:
        digest.update(p.name.encode())
        digest.update(b"\0")
        digest.update(p.read_bytes())
    return digest.hexdigest()


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def git_root(start: Path) -> Path | None:
    for p in [start, *start.parents]:
        if (p / ".git").exists():
            return p
    return None


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--dataset-root", required=True, type=Path,
                    help="folder with Annotations/ and extracted signer folders (e.g. 00/)")
    ap.add_argument("--ids", required=True, help="comma-separated sample IDs, e.g. 00_0366,00_0067")
    ap.add_argument("--out", required=True, type=Path, help="output folder OUTSIDE the Git repository")
    ap.add_argument("--dataset", default="Isharah-500", help="dataset name and subset")
    ap.add_argument("--download-id", required=True,
                    help="where the archive came from, e.g. share folder + zip name + SHA-256")
    ap.add_argument("--accessed-on", required=True, help="download date, YYYY-MM-DD")
    ap.add_argument("--fps", type=float, default=30.0,
                    help="frame rate for encoding; not stated by the dataset, recorded as an assumption")
    ap.add_argument("--catalog-version", type=int, default=1)
    ap.add_argument("--ffmpeg", default="ffmpeg")
    ap.add_argument("--ffprobe", default="ffprobe")
    args = ap.parse_args()

    dt.date.fromisoformat(args.accessed_on)
    root = args.dataset_root.resolve()
    out = args.out.resolve()
    repo = git_root(Path(__file__).resolve().parent)
    if repo is not None and (out == repo or repo in out.parents):
        fail(f"--out {out} is inside the Git repository {repo}; dataset content must stay outside Git")

    ids = [s.strip() for s in args.ids.split(",") if s.strip()]
    if len(set(ids)) != len(ids):
        fail("duplicate IDs in --ids")
    annotations = load_annotations(root)
    (out / "videos").mkdir(parents=True, exist_ok=True)

    entries = []
    for sid in ids:
        m = SAMPLE_ID.match(sid)
        if not m:
            fail(f"{sid}: expected signer_sentence like 00_0366")
        if sid not in annotations:
            fail(f"{sid}: not found in any annotation file")
        ann = annotations[sid]
        frames = frame_files(root / m.group(1) / sid)
        width, height, frame_check = check_frames(frames, args.ffprobe)
        if width % 2 or height % 2:
            fail(f"{sid}: odd frame size {width}x{height}; H.264 4:2:0 needs even dimensions")

        entry_id = f"isharah500.{sid}"
        output = out / "videos" / f"{entry_id}.mp4"
        pattern = root / m.group(1) / sid / "frame%04d.jpg"
        cmd = [
            args.ffmpeg, "-hide_banner", "-loglevel", "error", "-y",
            "-framerate", f"{args.fps:g}", "-start_number", "0", "-i", str(pattern),
            "-c:v", "libx264", "-preset", "slow", "-crf", "18", "-pix_fmt", "yuv420p",
            "-movflags", "+faststart", "-an", str(output),
        ]
        subprocess.run(cmd, check=True)
        out_w, out_h = probe_size(args.ffprobe, output)
        if (out_w, out_h) != (width, height):
            fail(f"{sid}: output is {out_w}x{out_h}, expected {width}x{height}")

        portable_cmd = " ".join(shlex.quote(c) for c in [
            "ffmpeg", *cmd[1:cmd.index("-i") + 1], f"{m.group(1)}/{sid}/frame%04d.jpg",
            *cmd[cmd.index("-i") + 2:-1], f"videos/{entry_id}.mp4",
        ])
        entries.append({
            "id": entry_id,
            "phraseAr": ann["text"],
            "aliases": [],
            "mediaPath": f"videos/{entry_id}.mp4",
            "contentVersion": 1,
            "reviewStatus": "EDUCATIONAL_PREVIEW",
            "reviewNotes": "Research-dataset clip. Not independently reviewed for this app.",
            "demo": False,
            "source": {
                "dataset": args.dataset,
                "downloadId": args.download_id,
                "sampleId": sid,
                "annotationFile": ", ".join(ann["files"]),
                "originalText": ann["text"],
                "originalGloss": ann["gloss"],
                "citation": CITATION,
                "doi": DOI,
                "termsUrl": DATASET_TERMS_URL,
                "accessedOn": args.accessed_on,
            },
            "processing": {
                "sourceFile": f"{m.group(1)}/{sid}/frame0000.jpg..frame{len(frames) - 1:04d}.jpg",
                "sourceSha256": sha256_frames(frames),
                "outputSha256": sha256_file(output),
                "command": portable_cmd,
                "notes": (
                    f"{len(frames)} frames of {width}x{height} encoded unchanged in size and order "
                    f"(no resize, crop, rotation, trimming or concatenation; audio none). {frame_check}. "
                    f"Frame rate {args.fps:g} fps is an assumption: the dataset does not state it. "
                    "sourceSha256 covers each frame's name and bytes in order."
                ),
                "assumedFrameRate": args.fps,
            },
        })
        print(f"{sid}: {len(frames)} frames {width}x{height} -> {output.name}")

    catalog = {
        "schemaVersion": 2,
        "catalogVersion": args.catalog_version,
        "signLanguage": "sdl",
        "signLanguageName": "لغة الإشارة السعودية (Saudi Sign Language)",
        "notice": (
            f"Generated by tools/isharah_import.py on {dt.date.today().isoformat()} from locally downloaded "
            f"{args.dataset} files. Isharah is for non-commercial academic research and educational use only; "
            "redistribution, republishing or hosting of the dataset or any substantial portion needs prior "
            f"written permission from its authors ({DATASET_TERMS_URL}). Do not commit, upload or share this "
            "folder. Entries are EDUCATIONAL_PREVIEW: dataset provenance, not an independent review."
        ),
        "entries": entries,
    }
    (out / "catalog.json").write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"wrote {out / 'catalog.json'} with {len(entries)} entries")


if __name__ == "__main__":
    main()
