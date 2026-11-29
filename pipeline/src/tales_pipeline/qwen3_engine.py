"""Qwen3-TTS multi-speaker zero-shot voice cloning engine (ModelScope CN CDN + 6GB/8GB adaptive)."""

from __future__ import annotations

from dataclasses import asdict, dataclass
import gc
import json
import os
from pathlib import Path
import time
from typing import Callable

import numpy as np
import soundfile as sf

from tales_pipeline.ffmpeg_utils import get_audio_duration_sec
from tales_pipeline.splitter import split_for_oom_retry
from tales_pipeline.text_normalizer import normalize_chinese_numbers_and_symbols
from tales_pipeline.tts_engine import (
    SynthesisMetrics,
    _is_oom_error,
    is_valid_cached_wav,
    select_torch_dtype_name,
    write_wav_atomic,
)


@dataclass(frozen=True)
class SpeakerProfile:
    speaker_id: str
    display_name: str
    ref_audio: Path
    ref_text: str
    speed: float = 1.0


@dataclass(frozen=True)
class CastConfig:
    book_id: str
    engine: str
    speakers: dict[str, SpeakerProfile]

    @property
    def speaker_ids(self) -> set[str]:
        return set(self.speakers.keys())


def load_cast_config(cast_path: Path, repo_root: Path | None = None) -> CastConfig:
    """Load and validate pipeline/voices/cast.json."""
    if not cast_path.exists():
        raise FileNotFoundError(f"cast.json not found: {cast_path}")
    data = json.loads(cast_path.read_text(encoding="utf-8"))
    base_dir = repo_root if repo_root is not None else Path.cwd()
    raw_speakers = data.get("speakers")
    if not isinstance(raw_speakers, dict) or "narrator" not in raw_speakers:
        raise ValueError("cast.json must contain a 'speakers' object with at least 'narrator'")

    profiles: dict[str, SpeakerProfile] = {}
    for spk_id, cfg in raw_speakers.items():
        ref_audio = Path(cfg["ref_audio"])
        if not ref_audio.is_absolute():
            ref_audio = (base_dir / ref_audio).resolve()
        ref_text = str(cfg.get("ref_text", "")).strip()
        if not ref_text:
            raise ValueError(f"Speaker '{spk_id}' is missing ref_text in {cast_path}")
        profiles[spk_id.lower()] = SpeakerProfile(
            speaker_id=spk_id.lower(),
            display_name=str(cfg.get("display_name", spk_id)),
            ref_audio=ref_audio,
            ref_text=ref_text,
            speed=float(cfg.get("speed", 1.0)),
        )

    return CastConfig(
        book_id=str(data.get("book_id", "")),
        engine=str(data.get("engine", "qwen3")),
        speakers=profiles,
    )


def select_qwen3_dtype_name(requested: str = "auto") -> str:
    """Qwen3-TTS is natively trained in bfloat16; float16 overflows in 0.6B-Base code_predictor on Turing."""
    req = requested.lower().strip()
    if req in ("auto", "bf16", "bfloat16"):
        return "bfloat16"
    if req in ("fp32", "float32"):
        return "float32"
    if req in ("fp16", "float16"):
        return "float16"
    raise ValueError(f"Unsupported Qwen3 dtype: {requested} (use auto, bf16, fp32, or fp16)")


def select_qwen3_base_model_id(
    requested: str = "auto",
    compute_capability: tuple[int, int] | None = None,
    vram_total_mb: float | None = None,
) -> str:
    """RTX 4060 8GB (sm >= 8.0 & >= 7.5GB) -> 1.7B-Base; RTX 2060 6GB -> 0.6B-Base."""
    if requested != "auto":
        return requested
    if (
        compute_capability is not None
        and compute_capability[0] >= 8
        and (vram_total_mb is None or vram_total_mb >= 7500.0)
    ):
        return "Qwen/Qwen3-TTS-12Hz-1.7B-Base"
    return "Qwen/Qwen3-TTS-12Hz-0.6B-Base"


def ensure_modelscope_model(model_id: str, models_root: Path) -> Path:
    """Download model from Alibaba ModelScope domestic CDN (zero VPS traffic)."""
    from modelscope.hub.snapshot_download import snapshot_download

    folder_name = model_id.split("/")[-1]
    local_dir = models_root / folder_name
    local_dir.mkdir(parents=True, exist_ok=True)
    print(f"[Qwen3TTS] Ensuring {model_id} via ModelScope (CN CDN) -> {local_dir}", flush=True)
    t0 = time.perf_counter()
    resolved = snapshot_download(model_id=model_id, local_dir=str(local_dir))
    print(f"[Qwen3TTS] Model ready in {time.perf_counter() - t0:.1f}s -> {resolved}", flush=True)
    return Path(resolved)


class Qwen3MultiSpeakerEngine:
    """6GB/8GB CUDA-safe Qwen3-TTS Base voice-cloning engine with pre-encoded multi-role cast prompts."""

    def __init__(
        self,
        cast: CastConfig,
        model_id: str = "auto",
        models_root: Path = Path("models"),
        language: str = "Chinese",
        dtype: str = "auto",
    ) -> None:
        os.environ.setdefault("PYTORCH_CUDA_ALLOC_CONF", "expandable_segments:True")
        import torch
        from qwen_tts import Qwen3TTSModel

        self._torch = torch
        self._language = language
        self._cast = cast

        has_cuda = torch.cuda.is_available()
        cc = torch.cuda.get_device_capability(0) if has_cuda else None
        self.vram_total_mb = (
            round(torch.cuda.get_device_properties(0).total_memory / (1024 * 1024), 1)
            if has_cuda
            else 0.0
        )
        self.device_name = torch.cuda.get_device_name(0) if has_cuda else "cpu"
        self.compute_capability = f"{cc[0]}.{cc[1]}" if cc else "cpu"
        self.dtype_name = select_qwen3_dtype_name(dtype)
        self.model_id = select_qwen3_base_model_id(
            requested=model_id,
            compute_capability=cc,
            vram_total_mb=self.vram_total_mb if has_cuda else None,
        )

        model_dir = ensure_modelscope_model(self.model_id, models_root)
        torch_dtype = getattr(torch, self.dtype_name)

        if has_cuda:
            torch.cuda.reset_peak_memory_stats()

        print(
            f"[Qwen3TTS] Loading {self.model_id} on {self.device_name} "
            f"(cc={self.compute_capability}, dtype={self.dtype_name}, attn=sdpa)...",
            flush=True,
        )
        self._model = Qwen3TTSModel.from_pretrained(
            str(model_dir),
            device_map="cuda:0" if has_cuda else "cpu",
            dtype=torch_dtype,
            attn_implementation="sdpa",
        )
        self._sr = 24000
        self._prompts: dict[str, list] = {}

        # Pre-encode every speaker prompt once at startup for zero voice drift across chapters
        for spk_id, profile in cast.speakers.items():
            if not profile.ref_audio.exists():
                raise FileNotFoundError(f"Speaker '{spk_id}' ref_audio missing: {profile.ref_audio}")
            wav_np, sr = sf.read(str(profile.ref_audio), dtype="float32", always_2d=False)
            if wav_np.ndim > 1:
                wav_np = wav_np.mean(axis=1)
            with torch.inference_mode():
                prompt_items = self._model.create_voice_clone_prompt(
                    ref_audio=(np.ascontiguousarray(wav_np), int(sr)),
                    ref_text=profile.ref_text,
                    x_vector_only_mode=False,
                )
            self._prompts[spk_id] = prompt_items
            print(f"  [cast] pre-encoded '{spk_id}' ({profile.display_name}) from {profile.ref_audio.name}", flush=True)

        self.clear_cache()

    @property
    def sample_rate(self) -> int:
        return self._sr

    def synthesize_for_speaker(self, text: str, speaker: str = "narrator", seed: int | None = None) -> np.ndarray:
        torch = self._torch
        spk = speaker.lower()
        if spk not in self._prompts:
            spk = "narrator"

        if seed is not None:
            torch.manual_seed(seed)
            if torch.cuda.is_available():
                torch.cuda.manual_seed_all(seed)

        with torch.inference_mode():
            wavs, sr = self._model.generate_voice_clone(
                text=text,
                language=self._language,
                voice_clone_prompt=self._prompts[spk],
                non_streaming_mode=True,
            )
        self._sr = int(sr)
        return np.asarray(wavs[0], dtype=np.float32)

    def clear_cache(self) -> None:
        gc.collect()
        if self._torch.cuda.is_available():
            self._torch.cuda.empty_cache()

    def memory_stats_mb(self) -> dict[str, float]:
        if not self._torch.cuda.is_available():
            return {}
        return {
            "vram_total_mb": self.vram_total_mb,
            "peak_allocated_mb": round(self._torch.cuda.max_memory_allocated() / (1024 * 1024), 1),
            "peak_reserved_mb": round(self._torch.cuda.max_memory_reserved() / (1024 * 1024), 1),
        }


def synthesize_multirole_segments(
    engine: Qwen3MultiSpeakerEngine,
    segments: list[dict],
    out_dir: Path,
    cache_clear_interval: int = 8,
    min_valid_sec: float = 0.5,
    base_seed: int = 2026,
    progress_cb: Callable[[int, int, str, str, str], None] | None = None,
) -> SynthesisMetrics:
    """Synthesize multi-role segments serially with checkpoint skip and OOM split-retry."""
    out_dir.mkdir(parents=True, exist_ok=True)
    t0 = time.perf_counter()
    synthesized = 0
    skipped = 0
    oom_retries = 0
    total_audio_sec = 0.0
    total = len(segments)

    for idx, seg in enumerate(segments, start=1):
        seg_id = seg["seg_id"]
        speaker = seg.get("speaker", "narrator")
        wav_path = out_dir / f"{seg_id}.wav"

        if is_valid_cached_wav(wav_path, min_duration_sec=min_valid_sec):
            skipped += 1
            total_audio_sec += get_audio_duration_sec(wav_path)
            if progress_cb:
                progress_cb(idx, total, seg_id, speaker, "skip")
            continue

        tts_text = normalize_chinese_numbers_and_symbols(seg["text"])
        wav_data, retries = _synth_multirole_with_oom_retry(
            engine,
            tts_text,
            speaker=speaker,
            seed=base_seed + idx,
        )
        oom_retries += retries
        write_wav_atomic(wav_path, wav_data, engine.sample_rate)
        synthesized += 1
        total_audio_sec += len(wav_data) / float(engine.sample_rate)

        if progress_cb:
            progress_cb(idx, total, seg_id, speaker, "ok")

        if cache_clear_interval > 0 and synthesized % cache_clear_interval == 0:
            engine.clear_cache()

    engine.clear_cache()
    wall = max(1e-6, time.perf_counter() - t0)
    rtf = round(wall / max(1e-6, total_audio_sec), 4) if synthesized > 0 else 0.0

    return SynthesisMetrics(
        engine=f"Qwen3MultiSpeakerEngine({engine.model_id})",
        total_segments=total,
        synthesized_segments=synthesized,
        skipped_segments=skipped,
        oom_retries=oom_retries,
        wall_seconds=round(wall, 2),
        audio_seconds=round(total_audio_sec, 2),
        rtf=rtf,
        memory_mb=engine.memory_stats_mb(),
    )


def _synth_multirole_with_oom_retry(
    engine: Qwen3MultiSpeakerEngine,
    text: str,
    speaker: str,
    seed: int,
    depth: int = 0,
) -> tuple[np.ndarray, int]:
    try:
        return engine.synthesize_for_speaker(text, speaker=speaker, seed=seed), 0
    except Exception as exc:
        if not _is_oom_error(exc) or depth >= 2:
            raise
        engine.clear_cache()
        parts = split_for_oom_retry(text)
        if len(parts) <= 1:
            raise
        pause = np.zeros(int(engine.sample_rate * 0.18), dtype=np.float32)
        pieces: list[np.ndarray] = []
        retries = 1
        for i, part in enumerate(parts):
            sub_audio, sub_retries = _synth_multirole_with_oom_retry(
                engine, part, speaker=speaker, seed=seed + i + 1, depth=depth + 1
            )
            retries += sub_retries
            pieces.append(sub_audio)
            if i < len(parts) - 1:
                pieces.append(pause)
        return np.concatenate(pieces), retries
