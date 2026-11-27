"""Unit tests for TTS runner checkpointing, adaptive dtype selection, and OOM retry backoff."""

from pathlib import Path
import numpy as np

from tales_pipeline.text_normalizer import PronunciationCorrector
from tales_pipeline.tts_engine import (
    TtsEngine,
    select_torch_dtype_name,
    synthesize_chapter_segments,
)


class _FakeEngine(TtsEngine):
    enable_pinyin_markup = True

    def __init__(self, fail_long_len: int | None = None) -> None:
        self._sr = 24000
        self.fail_long_len = fail_long_len
        self.calls: list[str] = []
        self.clear_calls = 0

    @property
    def sample_rate(self) -> int:
        return self._sr

    def synthesize_segment(self, text: str) -> np.ndarray:
        self.calls.append(text)
        if self.fail_long_len is not None and len(text) > self.fail_long_len:
            raise RuntimeError("CUDA out of memory simulated")
        return np.full(int(self._sr * 0.7), 0.05, dtype=np.float32)

    def clear_cache(self) -> None:
        self.clear_calls += 1


def test_select_torch_dtype_for_2060_and_4060() -> None:
    assert select_torch_dtype_name("auto", (7, 5)) == "float16"   # RTX 2060 Turing
    assert select_torch_dtype_name("auto", (8, 9)) == "bfloat16"  # RTX 4060 Ada
    assert select_torch_dtype_name("fp16", (8, 9)) == "float16"
    assert select_torch_dtype_name("bf16", (7, 5)) == "bfloat16"


def test_checkpoint_resume_skips_existing_valid_segments(tmp_path: Path) -> None:
    segments = [
        {"seg_id": "seg_0001", "text": "孙行者来到花果山。"},
        {"seg_id": "seg_0002", "text": "那座山顶有一块仙石。"},
    ]
    corrector = PronunciationCorrector({"孙行者": "孙XING2者"})

    eng1 = _FakeEngine()
    m1 = synthesize_chapter_segments(eng1, segments, tmp_path, corrector=corrector, cache_clear_interval=1)
    assert m1.synthesized_segments == 2
    assert m1.skipped_segments == 0
    assert eng1.calls[0] == "孙XING2者来到花果山。"
    assert eng1.clear_calls >= 2

    # Second run must skip both segments without invoking engine
    eng2 = _FakeEngine()
    m2 = synthesize_chapter_segments(eng2, segments, tmp_path, corrector=corrector)
    assert m2.synthesized_segments == 0
    assert m2.skipped_segments == 2
    assert eng2.calls == []


def test_oom_retry_splits_segment_and_recovers(tmp_path: Path) -> None:
    segments = [
        {
            "seg_id": "seg_0001",
            "text": "那座山正当顶上，有一块仙石，内育仙胞，一日迸裂，产一石卵，化作一个石猴。",
        }
    ]
    eng = _FakeEngine(fail_long_len=24)
    metrics = synthesize_chapter_segments(eng, segments, tmp_path)
    assert metrics.synthesized_segments == 1
    assert metrics.oom_retries >= 1
    assert (tmp_path / "seg_0001.wav").exists()
    assert len(eng.calls) >= 3
