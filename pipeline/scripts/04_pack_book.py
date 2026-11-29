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
    concat_segments_to_mp3_with_timeline,
    extract_preview_mp3,
    find_multirole_preview_start,
    prepare_square_cover,
)
from tales_pipeline.manifest import (
    BookManifest,
    ChapterManifest,
    SCHEMA_VERSION,
    pack_book_dir_to_zip,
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
    parser.add_argument("--preview-out", type=Path, default=None, help="Optional path to export MP3 preview of ch_001")
    parser.add_argument("--preview-start", type=float, default=5.0, help="Fallback preview start offset in seconds")
    parser.add_argument("--preview-duration", type=float, default=30.0, help="Preview clip duration in seconds (30 or 60)")
    parser.add_argument(
        "--preview-speakers",
        default="",
        help="Comma-separated speakers to auto-locate in preview window (e.g. 'narrator,wukong,puti')",
    )
    parser.add_argument("--zip-out", type=Path, default=None, help="Optional path to export portable single-file .zip bundle")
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
    first_timeline: list[dict] = []
    for ch in book_data["chapters"]:
        ch_id = ch["chapter_id"]
        ch_idx = int(ch["index"])
        ch_title = ch["title"]
        seg_dir = args.work_dir / args.book_id / ch_id

        segment_items: list[tuple[Path, bool, str]] = []
        missing: list[str] = []
        for seg in ch["segments"]:
            wav_path = seg_dir / f"{seg['seg_id']}.wav"
            if not wav_path.exists():
                missing.append(seg["seg_id"])
            else:
                segment_items.append(
                    (wav_path, bool(seg.get("para_end", False)), str(seg.get("speaker", "narrator")))
                )

        if missing:
            raise FileNotFoundError(
                f"Chapter {ch_id} is missing {len(missing)} synthesized WAV segments (first 5: {missing[:5]})"
            )

        audio_filename = sanitize_chapter_audio_filename(ch_idx, ch_title)
        audio_path = book_dir / audio_filename
        duration_sec, timeline = concat_segments_to_mp3_with_timeline(
            segment_items,
            audio_path,
            sentence_pause_ms=300,
            speaker_switch_pause_ms=420,
            paragraph_pause_ms=650,
            bitrate=args.bitrate,
        )
        if not first_timeline:
            first_timeline = timeline
        write_json_atomic(seg_dir / "timeline.json", {"chapter_id": ch_id, "segments": timeline})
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
        start_sec = args.preview_start
        if args.preview_speakers.strip() and first_timeline:
            req_speakers = {s.strip().lower() for s in args.preview_speakers.split(",") if s.strip()}
            start_sec = find_multirole_preview_start(
                first_timeline,
                required_speakers=req_speakers,
                window_sec=args.preview_duration,
            )
            print(f"[04_pack_book] auto-selected preview start={start_sec:.2f}s for speakers={sorted(req_speakers)}")
        extract_preview_mp3(first_mp3, args.preview_out, start_sec=start_sec, duration_sec=args.preview_duration)
        print(f"[04_pack_book] exported {args.preview_duration:.0f}s preview -> {args.preview_out}")

    if args.zip_out is not None:
        packed_zip = pack_book_dir_to_zip(book_dir, args.zip_out)
        zip_mb = packed_zip.stat().st_size / (1024 * 1024)
        print(f"[04_pack_book] exported zip bundle -> {packed_zip} ({zip_mb:.2f} MB)")

    print(f"[04_pack_book] SUCCESS: {book_dir} ({len(chapter_manifests)} chapters, schema v{SCHEMA_VERSION} valid)")


if __name__ == "__main__":
    main()
