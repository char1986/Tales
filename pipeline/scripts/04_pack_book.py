"""04_pack_book.py - Concatenate WAV segments with pauses, apply -16 LUFS loudnorm, encode MP3, and write book.json."""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys

SRC_DIR = Path(__file__).resolve().parents[1] / "src"
if str(SRC_DIR) not in sys.path:
    sys.path.insert(0, str(SRC_DIR))

from tales_pipeline.ffmpeg_utils import (
    concat_segments_to_mp3,
    extract_preview_mp3,
    prepare_square_cover,
)
from tales_pipeline.manifest import (
    BookManifest,
    ChapterManifest,
    SCHEMA_VERSION,
    sanitize_chapter_audio_filename,
    validate_book_dir,
    write_json_atomic,
)


def main() -> None:
    parser = argparse.ArgumentParser(description="Pack synthesized WAV segments into standard Books/<book_id>/ bundle.")
    parser.add_argument("--book-id", required=True, help="Book ID (e.g. xiyouji)")
    parser.add_argument("--title", required=True, help="Book display title")
    parser.add_argument("--author", required=True, help="Book author")
    parser.add_argument("--category", default="中国名著", help="Book category")
    parser.add_argument("--language", default="zh-CN", help="Language tag")
    parser.add_argument("--age-range", default="8-12", help="Target age range")
    parser.add_argument("--narrator", default="测试音色 (OmniVoice)", help="Narrator label")
    parser.add_argument("--work-dir", type=Path, default=Path("work"), help="Work directory")
    parser.add_argument("--output-root", type=Path, default=Path("output_books/Books"), help="Output Books/ root")
    parser.add_argument("--cover-source", type=Path, default=None, help="Optional source image for 1024x1024 cover.jpg")
    parser.add_argument("--intro-map", type=Path, default=None, help="Optional JSON mapping chapter_id -> intro_text")
    parser.add_argument("--preview-out", type=Path, default=None, help="Optional path to export 30s MP3 preview of ch_001")
    parser.add_argument("--preview-start", type=float, default=5.0, help="Preview start offset in seconds")
    parser.add_argument("--bitrate", default="128k", help="MP3 bitrate (96k or 128k)")
    args = parser.parse_args()

    chapters_json = args.work_dir / args.book_id / "chapters.json"
    if not chapters_json.exists():
        raise FileNotFoundError(f"chapters.json not found: {chapters_json}")

    book_data = json.loads(chapters_json.read_text(encoding="utf-8"))
    intro_map: dict[str, str] = {}
    if args.intro_map and args.intro_map.exists():
        intro_map = json.loads(args.intro_map.read_text(encoding="utf-8"))

    book_dir = args.output_root / args.book_id
    book_dir.mkdir(parents=True, exist_ok=True)
    prepare_square_cover(book_dir / "cover.jpg", args.title, args.author, source_image=args.cover_source)

    chapter_manifests: list[ChapterManifest] = []
    for ch in book_data["chapters"]:
        ch_id = ch["chapter_id"]
        ch_idx = int(ch["index"])
        ch_title = ch["title"]
        seg_dir = args.work_dir / args.book_id / ch_id

        segment_items: list[tuple[Path, bool]] = []
        missing: list[str] = []
        for seg in ch["segments"]:
            wav_path = seg_dir / f"{seg['seg_id']}.wav"
            if not wav_path.exists():
                missing.append(seg["seg_id"])
            else:
                segment_items.append((wav_path, bool(seg.get("para_end", False))))

        if missing:
            raise FileNotFoundError(
                f"Chapter {ch_id} is missing {len(missing)} synthesized WAV segments (first 5: {missing[:5]})"
            )

        audio_filename = sanitize_chapter_audio_filename(ch_idx, ch_title)
        audio_path = book_dir / audio_filename
        duration_sec = concat_segments_to_mp3(
            segment_items,
            audio_path,
            sentence_pause_ms=300,
            paragraph_pause_ms=650,
            bitrate=args.bitrate,
        )
        print(f"[04_pack_book] packed {audio_filename} ({duration_sec}s, {audio_path.stat().st_size // 1024} KB)")

        chapter_manifests.append(
            ChapterManifest(
                index=ch_idx,
                chapter_id=ch_id,
                title=ch_title,
                audio_file=audio_filename,
                duration_sec=duration_sec,
                intro_text=intro_map.get(ch_id, ch.get("intro_text", "")),
            )
        )

    manifest = BookManifest(
        schema_version=SCHEMA_VERSION,
        book_id=args.book_id,
        title=args.title,
        author=args.author,
        category=args.category,
        language=args.language,
        age_range=args.age_range,
        narrator=args.narrator,
        cover_file="cover.jpg",
        chapters=chapter_manifests,
    )
    write_json_atomic(book_dir / "book.json", manifest.to_dict())

    errors = validate_book_dir(book_dir)
    if errors:
        raise RuntimeError(f"book.json validation failed: {errors}")

    if args.preview_out is not None and chapter_manifests:
        first_mp3 = book_dir / chapter_manifests[0].audio_file
        extract_preview_mp3(first_mp3, args.preview_out, start_sec=args.preview_start, duration_sec=30.0)
        print(f"[04_pack_book] exported 30s preview -> {args.preview_out}")

    print(f"[04_pack_book] SUCCESS: {book_dir} ({len(chapter_manifests)} chapters, schema v{SCHEMA_VERSION} valid)")


if __name__ == "__main__":
    main()
