"""Unified TTS engine abstraction (OmniVoice 6GB/8GB CUDA + Edge-TTS + Kokoro stub) with checkpointing."""

from __future__ import annotations

from abc import ABC, abstractmethod
import asyncio
from dataclasses import asdict, dataclass
import gc
import os
from pathlib import Path
import subprocess
import tempfile
import time
from typing import Callable

import numpy as np
import soundfile as sf

from tales_pipeline.ffmpeg_utils import find_ffmpeg, get_audio_duration_sec
from tales_pipeline.splitter import split_for_oom_retry
from tales_pipeline.text_normalizer import PronunciationCorrector, prepare_tts_text


def select_torch_dtype_name(requested: str = "auto", compute_capability: tuple[int, int] | None = None) -> str:
    """Choose bf16 for Ampere/Ada (sm >= 8.0, e.g. RTX 4060) and fp16 for Turing (sm < 8.0, e.g. RTX 2060)."""
    req = requested.lower().strip()
    if req in ("fp16", "float16"):
        return "float16"
    if req in ("bf16", "bfloat16"):
        return "bfloat16"
    if req != "auto":
        raise ValueError(f"Unsupported dtype: {requested} (use auto, fp16, or bf16)")
    if compute_capability is not None and compute_capability[0] >= 8:
        return "bfloat16"
    return "float16"


def is_valid_cached_wav(wav_path: Path, min_duration_sec: float = 0.5) -> bool:
    """Return True if a cached segment WAV exists and is longer than min_duration_sec."""
    if not wav_path.exists() or wav_path.stat().st_size == 0:
        return False
    try:
        return get_audio_duration_sec(wav_path) > min_duration_sec
    except Exception:
        return False


def write_wav_atomic(wav_path: Path, audio: np.ndarray, sample_rate: int) -> None:
    """Atomically write PCM16 mono WAV (.tmp.wav -> .wav) so interruptions never corrupt cache."""
    wav_path.parent.mkdir(parents=True, exist_ok=True)
    arr = np.asarray(audio, dtype=np.float32)
    if arr.ndim > 1:
        arr = arr.mean(axis=0 if arr.shape[0] <= 2 else 1)
    arr = np.clip(arr, -1.0, 1.0)
    tmp_path = wav_path.with_name(wav_path.stem + ".tmp.wav")
    sf.write(str(tmp_path), arr, sample_rate, subtype="PCM_16")
    os.replace(tmp_path, wav_path)


def generate_reference_sample_via_edge(
    out_wav: Path,
    out_txt: Path,
    text: str = "很久很久以前，东胜神洲有一座花果山，山顶上有一块吸收了天地灵气的仙石。",
    voice: str = "zh-CN-YunxiNeural",
    sample_rate: int = 24000,
) -> tuple[Path, Path]:
    """Generate a clean 5-8s Chinese test reference WAV + TXT when parent audio is not recorded yet."""
    import edge_tts

    out_wav.parent.mkdir(parents=True, exist_ok=True)
    ffmpeg_bin = find_ffmpeg()
    with tempfile.TemporaryDirectory(prefix="tales_ref_") as tmp_dir:
        mp3_tmp = Path(tmp_dir) / "ref.mp3"

        async def _run() -> None:
            comm = edge_tts.Communicate(text=text, voice=voice, rate="-5%")
            await comm.save(str(mp3_tmp))

        asyncio.run(_run())
        wav_tmp = out_wav.with_name(out_wav.stem + ".tmp.wav")
        cmd = [
            ffmpeg_bin,
            "-y",
            "-hide_banner",
            "-loglevel",
            "error",
            "-i",
            str(mp3_tmp),
            "-ac",
            "1",
            "-ar",
            str(sample_rate),
            "-c:a",
            "pcm_s16le",
            str(wav_tmp),
        ]
        res = subprocess.run(cmd, capture_output=True, text=True, check=False)
        if res.returncode != 0:
            raise RuntimeError(f"FFmpeg ref sample convert failed: {res.stderr.strip()}")
        os.replace(wav_tmp, out_wav)

    out_txt.write_text(text + "\n", encoding="utf-8")
    return out_wav, out_txt


class TtsEngine(ABC):
    """Abstract base interface for all TTS backends."""

    enable_pinyin_markup: bool = False

    @property
    @abstractmethod
    def sample_rate(self) -> int:
        ...

    @abstractmethod
    def synthesize_segment(self, text: str) -> np.ndarray:
        ...

    def clear_cache(self) -> None:
        pass

    def memory_stats_mb(self) -> dict[str, float]:
        return {}


class OmniVoiceEngine(TtsEngine):
    """6GB/8GB CUDA-safe OmniVoice zero-shot voice cloning backend (load_asr=False)."""

    enable_pinyin_markup = True

    def __init__(
        self,
        ref_audio: Path,
        ref_text: str,
        model_id: str = "k2-fsa/OmniVoice",
        language: str = "zh",
        dtype: str = "auto",
        num_step: int = 32,
        speed: float | None = None,
    ) -> None:
        os.environ.setdefault("PYTORCH_CUDA_ALLOC_CONF", "expandable_segments:True")
        import torch
        from omnivoice import OmniVoice, OmniVoiceGenerationConfig

        if not ref_audio.exists():
            raise FileNotFoundError(f"Reference audio not found: {ref_audio}")
        if not ref_text.strip():
            raise ValueError("ref_text must be non-empty so built-in Whisper ASR stays disabled")

        self._torch = torch
        self._language = language
        self._speed = speed
        self._gen_config = OmniVoiceGenerationConfig(num_step=num_step)

        has_cuda = torch.cuda.is_available()
        cc = torch.cuda.get_device_capability(0) if has_cuda else None
        dtype_name = select_torch_dtype_name(dtype, compute_capability=cc)
        torch_dtype = getattr(torch, dtype_name)

        self.device_name = torch.cuda.get_device_name(0) if has_cuda else "cpu"
        self.compute_capability = f"{cc[0]}.{cc[1]}" if cc else "cpu"
        self.dtype_name = dtype_name
        self.vram_total_mb = (
            round(torch.cuda.get_device_properties(0).total_memory / (1024 * 1024), 1)
            if has_cuda
            else 0.0
        )

        if has_cuda:
            torch.cuda.reset_peak_memory_stats()

        print(
            f"[OmniVoice] Loading {model_id} on {self.device_name} "
            f"(cc={self.compute_capability}, dtype={dtype_name}, load_asr=False)..."
        )
        self._model = OmniVoice.from_pretrained(
            model_id,
            device_map="cuda:0" if has_cuda else "cpu",
            dtype=torch_dtype,
            load_asr=False,
        )
        self._model.eval()
        self._sr = int(self._model.sampling_rate or 24000)

        # Load reference WAV directly via soundfile -> torch.Tensor so Windows avoids pydub/ffmpeg issues
        wav_np, sr = sf.read(str(ref_audio), dtype="float32", always_2d=False)
        if wav_np.ndim > 1:
            wav_np = wav_np.mean(axis=1)
        wav_tensor = torch.from_numpy(np.ascontiguousarray(wav_np)).unsqueeze(0)

        with torch.inference_mode():
            self._prompt = self._model.create_voice_clone_prompt(
                ref_audio=(wav_tensor, int(sr)),
                ref_text=ref_text.strip(),
                preprocess_prompt=True,
            )

        if has_cuda:
            torch.cuda.empty_cache()

    @property
    def sample_rate(self) -> int:
        return self._sr

    def synthesize_segment(self, text: str) -> np.ndarray:
        torch = self._torch
        with torch.inference_mode():
            audios = self._model.generate(
                text=text,
                language=self._language,
                voice_clone_prompt=self._prompt,
                speed=self._speed,
                generation_config=self._gen_config,
                normalize_text=False,
            )
        if not audios:
            raise RuntimeError(f"OmniVoice returned empty audio for text: {text!r}")
        arr = audios[0]
        if hasattr(arr, "detach"):
            arr = arr.detach().cpu().numpy()
        return np.asarray(arr, dtype=np.float32)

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


class EdgeTtsEngine(TtsEngine):
    """Lightweight cloud fallback (zero VRAM) via edge-tts for fast pipeline validation."""

    enable_pinyin_markup = False

    def __init__(self, voice: str = "zh-CN-YunxiNeural", rate: str = "-5%", sample_rate: int = 24000) -> None:
        self._voice = voice
        self._rate = rate
        self._sr = sample_rate
        self._ffmpeg = find_ffmpeg()

    @property
    def sample_rate(self) -> int:
        return self._sr

    def synthesize_segment(self, text: str) -> np.ndarray:
        import edge_tts

        with tempfile.TemporaryDirectory(prefix="tales_edge_") as tmp_dir:
            mp3_path = Path(tmp_dir) / "seg.mp3"
            wav_path = Path(tmp_dir) / "seg.wav"

            async def _run() -> None:
                comm = edge_tts.Communicate(text=text, voice=self._voice, rate=self._rate)
                await comm.save(str(mp3_path))

            asyncio.run(_run())
            cmd = [
                self._ffmpeg,
                "-y",
                "-hide_banner",
                "-loglevel",
                "error",
                "-i",
                str(mp3_path),
                "-ac",
                "1",
                "-ar",
                str(self._sr),
                "-c:a",
                "pcm_s16le",
                str(wav_path),
            ]
            res = subprocess.run(cmd, capture_output=True, text=True, check=False)
            if res.returncode != 0:
                raise RuntimeError(f"FFmpeg edge-tts decode failed: {res.stderr.strip()}")
            data, _ = sf.read(str(wav_path), dtype="float32", always_2d=False)
            return np.asarray(data, dtype=np.float32)


@dataclass
class SynthesisMetrics:
    engine: str
    total_segments: int
    synthesized_segments: int
    skipped_segments: int
    oom_retries: int
    wall_seconds: float
    audio_seconds: float
    rtf: float
    memory_mb: dict[str, float]

    def to_dict(self) -> dict:
        return asdict(self)


def _is_oom_error(exc: BaseException) -> bool:
    name = type(exc).__name__.lower()
    msg = str(exc).lower()
    return "outofmemory" in name or "out of memory" in msg or "cuda error: out of memory" in msg


def synthesize_chapter_segments(
    engine: TtsEngine,
    segments: list[dict],
    out_dir: Path,
    corrector: PronunciationCorrector | None = None,
    cache_clear_interval: int = 8,
    min_valid_sec: float = 0.5,
    progress_cb: Callable[[int, int, str, str], None] | None = None,
) -> SynthesisMetrics:
    """Synthesize all segments of a chapter serially with checkpoint skip and OOM split-retry."""
    out_dir.mkdir(parents=True, exist_ok=True)
    t0 = time.perf_counter()
    synthesized = 0
    skipped = 0
    oom_retries = 0
    total_audio_sec = 0.0
    total = len(segments)

    for idx, seg in enumerate(segments, start=1):
        seg_id = seg["seg_id"]
        wav_path = out_dir / f"{seg_id}.wav"

        if is_valid_cached_wav(wav_path, min_duration_sec=min_valid_sec):
            skipped += 1
            total_audio_sec += get_audio_duration_sec(wav_path)
            if progress_cb:
                progress_cb(idx, total, seg_id, "skip")
            continue

        tts_text = prepare_tts_text(
            seg["text"],
            corrector=corrector,
            enable_pinyin_markup=engine.enable_pinyin_markup,
            normalize_numbers=True,
        )
        audio = _synthesize_with_oom_retry(engine, tts_text)
        if audio[1] > 0:
            oom_retries += audio[1]
        wav_data = audio[0]
        write_wav_atomic(wav_path, wav_data, engine.sample_rate)
        synthesized += 1
        total_audio_sec += len(wav_data) / float(engine.sample_rate)

        if progress_cb:
            progress_cb(idx, total, seg_id, "ok")

        if cache_clear_interval > 0 and synthesized % cache_clear_interval == 0:
            engine.clear_cache()

    engine.clear_cache()
    wall = max(1e-6, time.perf_counter() - t0)
    rtf = round(wall / max(1e-6, total_audio_sec), 4) if synthesized > 0 else 0.0

    return SynthesisMetrics(
        engine=type(engine).__name__,
        total_segments=total,
        synthesized_segments=synthesized,
        skipped_segments=skipped,
        oom_retries=oom_retries,
        wall_seconds=round(wall, 2),
        audio_seconds=round(total_audio_sec, 2),
        rtf=rtf,
        memory_mb=engine.memory_stats_mb(),
    )


def _synthesize_with_oom_retry(engine: TtsEngine, text: str, depth: int = 0) -> tuple[np.ndarray, int]:
    """Run single segment synthesis; on CUDA OOM clear cache and split text recursively."""
    try:
        return engine.synthesize_segment(text), 0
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
            sub_audio, sub_retries = _synthesize_with_oom_retry(engine, part, depth=depth + 1)
            retries += sub_retries
            pieces.append(sub_audio)
            if i < len(parts) - 1:
                pieces.append(pause)
        return np.concatenate(pieces), retries
