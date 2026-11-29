"""03_tts_render.py - Unified M2 multi-role TTS renderer (Qwen3-TTS primary via ModelScope + cast.json)."""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys
import time

SRC_DIR = Path(__file__).resolve().parents[1] / "src"
if str(SRC_DIR) not in sys.path:
    sys.path.insert(0, str(SRC_DIR))

from tales_pipeline.manifest import write_json_atomic
from tales_pipeline.qwen3_engine import (
    Qwen3MultiSpeakerEngine,
    load_cast_config,
    synthesize_multirole_segments,
)
from tales_pipeline.script_parser import parse_multirole_script_file


def main() -> None:
    parser = argparse.ArgumentParser(description="Render multi-role chapters using Qwen3-TTS + cast.json.")
    parser.add_argument("--book-id", required=True, help="Book ID (e.g. xiyouji)")
    parser.add_argument("--cast", type=Path, default=Path("pipeline/voices/cast.json"))
    parser.add_argument(
        "--script",
        type=Path,
        default=None,
        help="Optional single-chapter multi-role Markdown script (parses directly into work/<book_id>/chapters.json)",
    )
    parser.add_argument("--chapter-index", type=int, default=1, help="Chapter index when using --script")
    parser.add_argument("--max-chars", type=int, default=60, help="Hard max chars per segment (Spec 7.3 <= 60)")
    parser.add_argument("--work-dir", type=Path, default=Path("work"))
    parser.add_argument("--models-root", type=Path, default=Path("models"))
    parser.add_argument("--model-id", default="auto", help="auto (0.6B on 6GB / 1.7B on 8GB) or explicit ModelScope repo")
    parser.add_argument("--dtype", choices=["auto", "bf16", "fp32", "fp16"], default="auto")
    parser.add_argument("--language", default="Chinese")
    parser.add_argument("--cache-clear-interval", type=int, default=8)
    parser.add_argument("--chapter-id", default=None, help="Filter specific chapter_id")
    args = parser.parse_args()

    repo_root = Path(__file__).resolve().parents[2]
    cast = load_cast_config(args.cast, repo_root=repo_root)

    chapters_json = args.work_dir / args.book_id / "chapters.json"
    if args.script is not None:
        parsed = parse_multirole_script_file(
            args.script,
            chapter_index=args.chapter_index,
            allowed_speakers=cast.speaker_ids,
            max_chars=args.max_chars,
        )
        if parsed.fallback_speakers:
            print(f"[03_tts_render] WARNING: unknown speakers fell back to narrator: {parsed.fallback_speakers}")

        existing_chapters: list[dict] = []
        if chapters_json.exists():
            try:
                old_data = json.loads(chapters_json.read_text(encoding="utf-8"))
                existing_chapters = [
                    c for c in old_data.get("chapters", []) if c.get("chapter_id") != parsed.chapter_id
                ]
            except Exception:
                existing_chapters = []

        merged_chapters = sorted(
            existing_chapters + [parsed.to_chapter_dict()],
            key=lambda c: int(c.get("index", 0)),
        )
        payload = {
            "book_id": args.book_id,
            "source_file": str(args.script),
            "mode": "multirole",
            "max_chars": args.max_chars,
            "chapter_count": len(merged_chapters),
            "chapters": merged_chapters,
        }
        write_json_atomic(chapters_json, payload)
        speaker_counts: dict[str, int] = {}
        for s in parsed.segments:
            speaker_counts[s.speaker] = speaker_counts.get(s.speaker, 0) + 1
        print(
            f"[03_tts_render] Merged {parsed.chapter_id} ({parsed.title}): {len(parsed.segments)} segments "
            f"(max_len={max(len(s.text) for s in parsed.segments)}), speakers={speaker_counts} "
            f"(total chapters in chapters.json={len(merged_chapters)})",
            flush=True,
        )

    if not chapters_json.exists():
        raise FileNotFoundError(f"chapters.json not found: {chapters_json}")

    book_data = json.loads(chapters_json.read_text(encoding="utf-8"))
    chapters = book_data["chapters"]
    if args.chapter_id:
        chapters = [c for c in chapters if c["chapter_id"] == args.chapter_id]
        if not chapters:
            raise ValueError(f"chapter_id not found: {args.chapter_id}")

    engine = Qwen3MultiSpeakerEngine(
        cast=cast,
        model_id=args.model_id,
        models_root=args.models_root,
        language=args.language,
        dtype=args.dtype,
    )

    all_metrics: list[dict] = []
    t_all = time.perf_counter()

    for ch in chapters:
        ch_id = ch["chapter_id"]
        out_dir = args.work_dir / args.book_id / ch_id
        print(f"[03_tts_render] === {ch_id}: {ch['title']} ({len(ch['segments'])} segments) ===", flush=True)

        def _on_progress(i: int, total: int, seg_id: str, speaker: str, status: str) -> None:
            if i == 1 or i == total or i % 10 == 0:
                mem = engine.memory_stats_mb()
                mem_str = (
                    f" peak_alloc={mem.get('peak_allocated_mb', 0):.0f}MB "
                    f"peak_res={mem.get('peak_reserved_mb', 0):.0f}MB"
                    if mem
                    else ""
                )
                print(f"  [{i:03d}/{total:03d}] {seg_id} [{speaker}] ({status}){mem_str}", flush=True)

        metrics = synthesize_multirole_segments(
            engine=engine,
            segments=ch["segments"],
            out_dir=out_dir,
            cache_clear_interval=args.cache_clear_interval,
            progress_cb=_on_progress,
        )
        all_metrics.append({"chapter_id": ch_id, "title": ch["title"], **metrics.to_dict()})
        print(
            f"[03_tts_render] Done {ch_id}: synth={metrics.synthesized_segments} "
            f"skip={metrics.skipped_segments} oom_retries={metrics.oom_retries} "
            f"wall={metrics.wall_seconds}s audio={metrics.audio_seconds}s RTF={metrics.rtf} "
            f"mem={metrics.memory_mb}",
            flush=True,
        )

    summary = {
        "book_id": args.book_id,
        "engine": "qwen3",
        "model_id": engine.model_id,
        "download_source": "modelscope.cn (CN CDN)",
        "cast_file": str(args.cast),
        "total_wall_seconds": round(time.perf_counter() - t_all, 2),
        "gpu_info": {
            "device_name": engine.device_name,
            "compute_capability": engine.compute_capability,
            "dtype": engine.dtype_name,
            "vram_total_mb": engine.vram_total_mb,
        },
        "chapters": all_metrics,
    }
    metrics_path = args.work_dir / args.book_id / "tts_metrics_qwen3.json"
    write_json_atomic(metrics_path, summary)
    print(f"[03_tts_render] Metrics saved -> {metrics_path}", flush=True)


if __name__ == "__main__":
    main()
