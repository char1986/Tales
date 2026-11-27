"""01_ingest_split.py - Clean EPUB/TXT, split chapters, and chunk into 40-70 char TTS segments."""

from __future__ import annotations

import argparse
from pathlib import Path
import sys

SRC_DIR = Path(__file__).resolve().parents[1] / "src"
if str(SRC_DIR) not in sys.path:
    sys.path.insert(0, str(SRC_DIR))

from tales_pipeline.manifest import write_json_atomic
from tales_pipeline.splitter import build_chapter_chunks, load_source_text, split_into_chapters


def main() -> None:
    parser = argparse.ArgumentParser(description="Ingest EPUB/TXT and split into TTS-safe segments.")
    parser.add_argument("--input", required=True, type=Path, help="Path to source .txt or .epub")
    parser.add_argument("--book-id", required=True, help="Book ID (e.g. xiyouji)")
    parser.add_argument("--work-dir", type=Path, default=Path("work"), help="Working directory")
    parser.add_argument("--max-chapters", type=int, default=0, help="Limit number of chapters (0 = all)")
    parser.add_argument("--min-chars", type=int, default=40, help="Target min chars per segment")
    parser.add_argument("--max-chars", type=int, default=70, help="Hard max chars per segment (<= 80)")
    parser.add_argument("--default-title", default="第1回", help="Fallback title if no chapter heading found")
    args = parser.parse_args()

    raw_text = load_source_text(args.input)
    chapters = split_into_chapters(raw_text, default_title=args.default_title)
    if args.max_chapters > 0:
        chapters = chapters[: args.max_chapters]

    chunks = build_chapter_chunks(chapters, min_chars=args.min_chars, max_chars=args.max_chars)
    out_path = args.work_dir / args.book_id / "chapters.json"
    payload = {
        "book_id": args.book_id,
        "source_file": str(args.input),
        "min_chars": args.min_chars,
        "max_chars": args.max_chars,
        "chapter_count": len(chunks),
        "chapters": [c.to_dict() for c in chunks],
    }
    write_json_atomic(out_path, payload)

    total_segs = sum(len(c.segments) for c in chunks)
    max_len = max((len(s.text) for c in chunks for s in c.segments), default=0)
    print(f"[01_ingest_split] book_id={args.book_id} chapters={len(chunks)} segments={total_segs} max_seg_chars={max_len}")
    print(f"[01_ingest_split] wrote -> {out_path}")


if __name__ == "__main__":
    main()
