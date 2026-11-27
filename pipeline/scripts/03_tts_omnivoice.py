"""03_tts_omnivoice.py - 6GB/8GB CUDA-safe OmniVoice (and Edge/Kokoro) serial synthesis with checkpointing."""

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
from tales_pipeline.text_normalizer import PronunciationCorrector
from tales_pipeline.tts_engine import (
    EdgeTtsEngine,
    OmniVoiceEngine,
    TtsEngine,
    generate_reference_sample_via_edge,
    synthesize_chapter_segments,
)


def _resolve_reference_voice(ref_audio: Path, ref_text: Path, allow_auto_sample: bool) -> tuple[Path, str]:
    if not ref_audio.exists() or not ref_text.exists():
        if not allow_auto_sample:
            raise FileNotFoundError(
                f"Reference audio/text missing ({ref_audio}, {ref_text}). "
                "Record 5-8s audio per pipeline/voices/README.md or pass --auto-test-voice."
            )
        print(f"[03_tts_omnivoice] Reference voice not found -> generating 6s test sample at {ref_audio}")
        generate_reference_sample_via_edge(ref_audio, ref_text)
    return ref_audio, ref_text.read_text(encoding="utf-8").strip()


def main() -> None:
    parser = argparse.ArgumentParser(description="Synthesize book chapters with OmniVoice (6GB/8GB safe) or Edge.")
    parser.add_argument("--book-id", required=True, help="Book ID matching work/<book_id>/chapters.json")
    parser.add_argument("--engine", choices=["omnivoice", "edge", "kokoro"], default="omnivoice")
    parser.add_argument("--work-dir", type=Path, default=Path("work"))
    parser.add_argument(
        "--pronunciation",
        type=Path,
        default=Path("pipeline/configs/pronunciation.json"),
        help="Polyphone replacement JSON",
    )
    parser.add_argument("--ref-audio", type=Path, default=Path("pipeline/voices/ref_dad.wav"))
    parser.add_argument("--ref-text", type=Path, default=Path("pipeline/voices/ref_dad.txt"))
    parser.add_argument(
        "--auto-test-voice",
        action="store_true",
        help="Auto-generate a 6s clean Chinese reference sample if ref_audio is missing",
    )
    parser.add_argument("--model-id", default="k2-fsa/OmniVoice")
    parser.add_argument("--language", default="zh")
    parser.add_argument("--dtype", choices=["auto", "fp16", "bf16"], default="auto")
    parser.add_argument("--num-step", type=int, default=32)
    parser.add_argument("--speed", type=float, default=None, help="Optional speech speed multiplier")
    parser.add_argument("--edge-voice", default="zh-CN-YunxiNeural")
    parser.add_argument("--cache-clear-interval", type=int, default=8)
    parser.add_argument("--chapter-id", default=None, help="Only synthesize a specific chapter_id (e.g. ch_001)")
    args = parser.parse_args()

    chapters_json = args.work_dir / args.book_id / "chapters.json"
    if not chapters_json.exists():
        raise FileNotFoundError(f"chapters.json not found: {chapters_json}. Run 01_ingest_split.py first.")

    book_data = json.loads(chapters_json.read_text(encoding="utf-8"))
    chapters = book_data["chapters"]
    if args.chapter_id:
        chapters = [c for c in chapters if c["chapter_id"] == args.chapter_id]
        if not chapters:
            raise ValueError(f"chapter_id not found: {args.chapter_id}")

    corrector = PronunciationCorrector.from_json(args.pronunciation)

    engine: TtsEngine
    if args.engine == "omnivoice":
        ref_wav, ref_transcript = _resolve_reference_voice(
            args.ref_audio, args.ref_text, allow_auto_sample=args.auto_test_voice
        )
        engine = OmniVoiceEngine(
            ref_audio=ref_wav,
            ref_text=ref_transcript,
            model_id=args.model_id,
            language=args.language,
            dtype=args.dtype,
            num_step=args.num_step,
            speed=args.speed,
        )
    elif args.engine == "edge":
        engine = EdgeTtsEngine(voice=args.edge_voice)
    else:
        raise NotImplementedError("Kokoro backend is scheduled for M2 (English classics). Use --engine omnivoice or edge.")

    all_metrics: list[dict] = []
    t_all = time.perf_counter()

    for ch in chapters:
        ch_id = ch["chapter_id"]
        out_dir = args.work_dir / args.book_id / ch_id
        print(f"[03_tts_omnivoice] === {ch_id}: {ch['title']} ({len(ch['segments'])} segments) ===")

        def _on_progress(i: int, total: int, seg_id: str, status: str) -> None:
            if i == 1 or i == total or i % 10 == 0:
                mem = engine.memory_stats_mb()
                mem_str = (
                    f" peak_alloc={mem.get('peak_allocated_mb', 0):.0f}MB "
                    f"peak_res={mem.get('peak_reserved_mb', 0):.0f}MB"
                    if mem
                    else ""
                )
                print(f"  [{i:03d}/{total:03d}] {seg_id} ({status}){mem_str}", flush=True)

        metrics = synthesize_chapter_segments(
            engine=engine,
            segments=ch["segments"],
            out_dir=out_dir,
            corrector=corrector,
            cache_clear_interval=args.cache_clear_interval,
            progress_cb=_on_progress,
        )
        entry = {"chapter_id": ch_id, "title": ch["title"], **metrics.to_dict()}
        all_metrics.append(entry)
        print(
            f"[03_tts_omnivoice] Done {ch_id}: synth={metrics.synthesized_segments} "
            f"skip={metrics.skipped_segments} oom_retries={metrics.oom_retries} "
            f"wall={metrics.wall_seconds}s audio={metrics.audio_seconds}s RTF={metrics.rtf} "
            f"mem={metrics.memory_mb}"
        )

    summary = {
        "book_id": args.book_id,
        "engine": args.engine,
        "total_wall_seconds": round(time.perf_counter() - t_all, 2),
        "gpu_info": {
            "device_name": getattr(engine, "device_name", "cpu"),
            "compute_capability": getattr(engine, "compute_capability", "n/a"),
            "dtype": getattr(engine, "dtype_name", "n/a"),
            "vram_total_mb": getattr(engine, "vram_total_mb", 0.0),
        },
        "chapters": all_metrics,
    }
    metrics_path = args.work_dir / args.book_id / "tts_metrics.json"
    write_json_atomic(metrics_path, summary)
    print(f"[03_tts_omnivoice] Metrics saved -> {metrics_path}")


if __name__ == "__main__":
    main()
