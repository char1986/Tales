"""FFmpeg audio concatenation, -16 LUFS loudnorm, MP3 encoding, and 1024x1024 cover creation."""

from __future__ import annotations

import os
from pathlib import Path
import shutil
import subprocess
import tempfile

import numpy as np
import soundfile as sf


def find_ffmpeg() -> str:
    """Locate ffmpeg from PATH or fallback to bundled imageio-ffmpeg binary."""
    system_ffmpeg = shutil.which("ffmpeg")
    if system_ffmpeg:
        return system_ffmpeg
    try:
        import imageio_ffmpeg

        return imageio_ffmpeg.get_ffmpeg_exe()
    except Exception as exc:  # pragma: no cover
        raise RuntimeError("ffmpeg not found on PATH and imageio-ffmpeg unavailable") from exc


def get_audio_duration_sec(audio_path: Path) -> float:
    """Read accurate audio duration in seconds for WAV or MP3."""
    if audio_path.suffix.lower() == ".wav":
        info = sf.info(str(audio_path))
        return float(info.duration)
    from mutagen import File as MutagenFile

    mf = MutagenFile(str(audio_path))
    if mf is None or mf.info is None:
        raise ValueError(f"Unable to read audio duration: {audio_path}")
    return float(mf.info.length)


def _resample_linear(audio: np.ndarray, src_sr: int, dst_sr: int) -> np.ndarray:
    if src_sr == dst_sr:
        return audio
    ratio = dst_sr / float(src_sr)
    new_len = max(1, int(round(len(audio) * ratio)))
    x_old = np.linspace(0.0, 1.0, len(audio), endpoint=False)
    x_new = np.linspace(0.0, 1.0, new_len, endpoint=False)
    return np.interp(x_new, x_old, audio).astype(np.float32)


def concat_segments_to_mp3(
    segment_items: list[tuple[Path, bool]],
    output_mp3: Path,
    sentence_pause_ms: int = 300,
    paragraph_pause_ms: int = 650,
    target_sr: int = 24000,
    bitrate: str = "128k",
) -> int:
    """Concatenate segment WAVs with 300ms/650ms silences, loudnorm (-16 LUFS), and encode MP3."""
    if not segment_items:
        raise ValueError("segment_items must not be empty")

    sent_silence = np.zeros(int(target_sr * sentence_pause_ms / 1000.0), dtype=np.float32)
    para_silence = np.zeros(int(target_sr * paragraph_pause_ms / 1000.0), dtype=np.float32)

    pieces: list[np.ndarray] = []
    for idx, (wav_path, is_para_end) in enumerate(segment_items):
        data, sr = sf.read(str(wav_path), dtype="float32", always_2d=False)
        if data.ndim > 1:
            data = data.mean(axis=1)
        data = _resample_linear(data, sr, target_sr)
        pieces.append(data)
        if idx < len(segment_items) - 1:
            pieces.append(para_silence if is_para_end else sent_silence)

    combined = np.concatenate(pieces)
    output_mp3.parent.mkdir(parents=True, exist_ok=True)
    tmp_mp3 = output_mp3.with_suffix(".mp3.tmp")
    ffmpeg_bin = find_ffmpeg()

    with tempfile.TemporaryDirectory(prefix="tales_pack_") as tmp_dir:
        tmp_wav = Path(tmp_dir) / "combined.wav"
        sf.write(str(tmp_wav), combined, target_sr, subtype="PCM_16")

        cmd = [
            ffmpeg_bin,
            "-y",
            "-hide_banner",
            "-loglevel",
            "error",
            "-i",
            str(tmp_wav),
            "-af",
            "loudnorm=I=-16:TP=-1.5:LRA=11",
            "-ar",
            str(target_sr),
            "-ac",
            "1",
            "-c:a",
            "libmp3lame",
            "-b:a",
            bitrate,
            "-f",
            "mp3",
            str(tmp_mp3),
        ]
        res = subprocess.run(cmd, capture_output=True, text=True, check=False)
        if res.returncode != 0:
            raise RuntimeError(f"FFmpeg loudnorm/MP3 failed: {res.stderr.strip()}")

    os.replace(tmp_mp3, output_mp3)
    return max(1, int(round(get_audio_duration_sec(output_mp3))))


def extract_preview_mp3(
    input_mp3: Path,
    output_mp3: Path,
    start_sec: float = 0.0,
    duration_sec: float = 30.0,
) -> Path:
    """Extract a 30-second preview clip for Drive handoff auditioning."""
    output_mp3.parent.mkdir(parents=True, exist_ok=True)
    tmp_out = output_mp3.with_suffix(".mp3.tmp")
    ffmpeg_bin = find_ffmpeg()
    cmd = [
        ffmpeg_bin,
        "-y",
        "-hide_banner",
        "-loglevel",
        "error",
        "-ss",
        f"{start_sec:.2f}",
        "-i",
        str(input_mp3),
        "-t",
        f"{duration_sec:.2f}",
        "-c:a",
        "libmp3lame",
        "-b:a",
        "128k",
        "-f",
        "mp3",
        str(tmp_out),
    ]
    res = subprocess.run(cmd, capture_output=True, text=True, check=False)
    if res.returncode != 0:
        raise RuntimeError(f"FFmpeg preview clip failed: {res.stderr.strip()}")
    os.replace(tmp_out, output_mp3)
    return output_mp3


def prepare_square_cover(
    output_jpg: Path,
    title: str,
    author: str,
    source_image: Path | None = None,
    size: int = 1024,
) -> Path:
    """Create a 1024x1024 square cover.jpg from source image or warm storybook fallback."""
    from PIL import Image, ImageDraw, ImageFont

    output_jpg.parent.mkdir(parents=True, exist_ok=True)
    tmp_jpg = output_jpg.with_suffix(".jpg.tmp")

    if source_image is not None and source_image.exists():
        with Image.open(source_image) as img:
            img = img.convert("RGB")
            w, h = img.size
            side = min(w, h)
            left = (w - side) // 2
            top = (h - side) // 2
            cropped = img.crop((left, top, left + side, top + side)).resize(
                (size, size), Image.Resampling.LANCZOS
            )
            cropped.save(tmp_jpg, format="JPEG", quality=92)
    else:
        img = Image.new("RGB", (size, size), (34, 48, 74))
        draw = ImageDraw.Draw(img)
        # Warm storybook border and medallion
        draw.rounded_rectangle([48, 48, size - 48, size - 48], radius=48, outline=(240, 198, 116), width=8)
        draw.rounded_rectangle([76, 76, size - 76, size - 76], radius=36, fill=(46, 64, 96))

        font_candidates = [
            "C:/Windows/Fonts/msyhbd.ttc",
            "C:/Windows/Fonts/msyh.ttc",
            "C:/Windows/Fonts/simhei.ttf",
        ]
        font_path = next((p for p in font_candidates if Path(p).exists()), None)
        title_font = ImageFont.truetype(font_path, 96) if font_path else ImageFont.load_default()
        sub_font = ImageFont.truetype(font_path, 48) if font_path else ImageFont.load_default()
        badge_font = ImageFont.truetype(font_path, 38) if font_path else ImageFont.load_default()

        draw.text((size // 2, 220), "TALES · 少年经典听书", fill=(240, 198, 116), font=badge_font, anchor="mm")

        # Wrap long titles cleanly at 8 chars
        short_title = title.strip()
        lines = [short_title[i : i + 8] for i in range(0, len(short_title), 8)] or [short_title]
        y_start = 460 - (len(lines) - 1) * 58
        for idx, line in enumerate(lines[:3]):
            draw.text((size // 2, y_start + idx * 120), line, fill=(255, 248, 232), font=title_font, anchor="mm")

        draw.text((size // 2, 790), f"原著 · {author}", fill=(208, 220, 238), font=sub_font, anchor="mm")
        img.save(tmp_jpg, format="JPEG", quality=92)

    os.replace(tmp_jpg, output_jpg)
    return output_jpg
