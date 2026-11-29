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


def compute_pause_ms(
    is_para_end: bool,
    prev_speaker: str | None = None,
    next_speaker: str | None = None,
    sentence_pause_ms: int = 300,
    speaker_switch_pause_ms: int = 420,
    paragraph_pause_ms: int = 650,
) -> int:
    """Pause cadence per Spec 7.2: paragraph=650ms, speaker switch=420ms, same speaker=300ms."""
    if is_para_end:
        return paragraph_pause_ms
    if prev_speaker and next_speaker and prev_speaker != next_speaker:
        return speaker_switch_pause_ms
    return sentence_pause_ms


def find_multirole_preview_start(
    timeline: list[dict],
    required_speakers: set[str],
    window_sec: float = 60.0,
) -> float:
    """Find the cleanest segment-aligned start timestamp covering all required_speakers within window_sec."""
    if not timeline:
        return 0.0
    best_start = 0.0
    best_score = (-1, -1)  # (matched_required_count, speaker_switches)
    for i, entry in enumerate(timeline):
        start_t = float(entry["start_sec"])
        end_t = start_t + window_sec
        seen: set[str] = set()
        switches = 0
        prev_spk: str | None = None
        for cur in timeline[i:]:
            if float(cur["start_sec"]) >= end_t:
                break
            spk = str(cur.get("speaker", "narrator"))
            seen.add(spk)
            if prev_spk is not None and spk != prev_spk:
                switches += 1
            prev_spk = spk
        matched = len(required_speakers.intersection(seen))
        score = (matched, switches)
        if score > best_score:
            best_score = score
            best_start = start_t
    return round(best_start, 2)


def concat_segments_to_mp3_with_timeline(
    segment_items: list[tuple[Path, bool] | tuple[Path, bool, str]],
    output_mp3: Path,
    sentence_pause_ms: int = 300,
    speaker_switch_pause_ms: int = 420,
    paragraph_pause_ms: int = 650,
    target_sr: int = 24000,
    bitrate: str = "128k",
) -> tuple[int, list[dict]]:
    """Concatenate segment WAVs with 300/420/650ms pauses, loudnorm (-16 LUFS), and return timeline."""
    if not segment_items:
        raise ValueError("segment_items must not be empty")

    pieces: list[np.ndarray] = []
    timeline: list[dict] = []
    cursor_sec = 0.0

    for idx, item in enumerate(segment_items):
        wav_path = item[0]
        is_para_end = bool(item[1])
        speaker = item[2] if len(item) >= 3 else "narrator"
        next_speaker = (
            segment_items[idx + 1][2]
            if idx + 1 < len(segment_items) and len(segment_items[idx + 1]) >= 3
            else None
        )

        data, sr = sf.read(str(wav_path), dtype="float32", always_2d=False)
        if data.ndim > 1:
            data = data.mean(axis=1)
        data = _resample_linear(data, sr, target_sr)
        dur = len(data) / float(target_sr)
        timeline.append(
            {
                "seg_id": wav_path.stem,
                "speaker": speaker,
                "start_sec": round(cursor_sec, 3),
                "end_sec": round(cursor_sec + dur, 3),
            }
        )
        pieces.append(data)
        cursor_sec += dur

        if idx < len(segment_items) - 1:
            pause_ms = compute_pause_ms(
                is_para_end=is_para_end,
                prev_speaker=speaker,
                next_speaker=next_speaker,
                sentence_pause_ms=sentence_pause_ms,
                speaker_switch_pause_ms=speaker_switch_pause_ms,
                paragraph_pause_ms=paragraph_pause_ms,
            )
            pieces.append(np.zeros(int(target_sr * pause_ms / 1000.0), dtype=np.float32))
            cursor_sec += pause_ms / 1000.0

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
    return max(1, int(round(get_audio_duration_sec(output_mp3)))), timeline


def concat_segments_to_mp3(
    segment_items: list[tuple[Path, bool] | tuple[Path, bool, str]],
    output_mp3: Path,
    sentence_pause_ms: int = 300,
    speaker_switch_pause_ms: int = 420,
    paragraph_pause_ms: int = 650,
    target_sr: int = 24000,
    bitrate: str = "128k",
) -> int:
    """Backward-compatible wrapper returning duration_sec."""
    duration_sec, _ = concat_segments_to_mp3_with_timeline(
        segment_items=segment_items,
        output_mp3=output_mp3,
        sentence_pause_ms=sentence_pause_ms,
        speaker_switch_pause_ms=speaker_switch_pause_ms,
        paragraph_pause_ms=paragraph_pause_ms,
        target_sr=target_sr,
        bitrate=bitrate,
    )
    return duration_sec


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
