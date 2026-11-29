"""Single source of truth for the Books/<book_id>/book.json v1.0 contract."""

from __future__ import annotations

from dataclasses import asdict, dataclass
import json
import os
from pathlib import Path
import re
import zipfile

SCHEMA_VERSION = "1.0"
SAFE_FILENAME_RE = re.compile(r'[<>:"/\\|?*\x00-\x1f]+')


@dataclass(frozen=True)
class ChapterManifest:
    index: int
    chapter_id: str
    title: str
    audio_file: str
    duration_sec: int
    intro_text: str = ""

    def to_dict(self) -> dict:
        return asdict(self)


@dataclass(frozen=True)
class BookManifest:
    schema_version: str
    book_id: str
    title: str
    author: str
    category: str
    language: str
    age_range: str
    narrator: str
    cover_file: str
    chapters: list[ChapterManifest]

    def to_dict(self) -> dict:
        return {
            "schema_version": self.schema_version,
            "book_id": self.book_id,
            "title": self.title,
            "author": self.author,
            "category": self.category,
            "language": self.language,
            "age_range": self.age_range,
            "narrator": self.narrator,
            "cover_file": self.cover_file,
            "chapters": [c.to_dict() for c in self.chapters],
        }


def sanitize_chapter_audio_filename(index: int, title: str) -> str:
    """Create deterministic MP3 filename like `001_石猴出世.mp3`."""
    short = re.sub(r"^第[零一二三四五六七八九十百千万〇两0-9]+[回章节卷]\s*", "", title).strip()
    short = SAFE_FILENAME_RE.sub("_", short or title).strip(" ._")
    short = re.sub(r"\s+", "_", short)[:32] or f"chapter_{index:03d}"
    return f"{index:03d}_{short}.mp3"


def write_json_atomic(path: Path, payload: dict) -> None:
    """Atomically write UTF-8 JSON (.tmp -> replace) to avoid corruption on interruption."""
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp_path = path.with_suffix(path.suffix + ".tmp")
    tmp_path.write_text(
        json.dumps(payload, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    os.replace(tmp_path, path)


def validate_book_dir(book_dir: Path) -> list[str]:
    """Validate a packaged Books/<book_id>/ directory against the v1.0 contract."""
    errors: list[str] = []
    manifest_path = book_dir / "book.json"
    if not manifest_path.exists():
        return [f"Missing book.json in {book_dir}"]

    try:
        data = json.loads(manifest_path.read_text(encoding="utf-8"))
    except Exception as exc:
        return [f"Invalid JSON in {manifest_path}: {exc}"]

    if data.get("schema_version") != SCHEMA_VERSION:
        errors.append(f"schema_version must be '{SCHEMA_VERSION}', got {data.get('schema_version')!r}")

    for field in ("book_id", "title", "author", "category", "language", "age_range", "narrator", "cover_file"):
        val = data.get(field)
        if not isinstance(val, str) or not val.strip():
            errors.append(f"Missing or empty required string field: {field}")

    cover_file = data.get("cover_file")
    if isinstance(cover_file, str) and cover_file:
        if not (book_dir / cover_file).exists():
            errors.append(f"Missing cover file: {cover_file}")

    chapters = data.get("chapters")
    if not isinstance(chapters, list) or len(chapters) == 0:
        errors.append("chapters must be a non-empty list")
        return errors

    expected_index = 1
    seen_ids: set[str] = set()
    for pos, ch in enumerate(chapters):
        if not isinstance(ch, dict):
            errors.append(f"chapters[{pos}] is not an object")
            continue
        idx = ch.get("index")
        if idx != expected_index:
            errors.append(f"chapters[{pos}].index expected {expected_index}, got {idx!r}")
        expected_index += 1

        ch_id = ch.get("chapter_id")
        if not isinstance(ch_id, str) or not ch_id.strip():
            errors.append(f"chapters[{pos}].chapter_id missing")
        elif ch_id in seen_ids:
            errors.append(f"Duplicate chapter_id: {ch_id}")
        else:
            seen_ids.add(ch_id)

        for str_field in ("title", "audio_file"):
            if not isinstance(ch.get(str_field), str) or not ch[str_field].strip():
                errors.append(f"chapters[{pos}].{str_field} missing")

        audio_file = ch.get("audio_file")
        if isinstance(audio_file, str) and audio_file:
            audio_path = book_dir / audio_file
            if not audio_path.exists() or audio_path.stat().st_size == 0:
                errors.append(f"Missing or empty audio file: {audio_file}")

        duration = ch.get("duration_sec")
        if not isinstance(duration, int) or duration <= 0:
            errors.append(f"chapters[{pos}].duration_sec must be positive int, got {duration!r}")

        if not isinstance(ch.get("intro_text", ""), str):
            errors.append(f"chapters[{pos}].intro_text must be string")

    return errors


def pack_book_dir_to_zip(book_dir: Path, zip_out: Path) -> Path:
    """Pack a validated Books/<book_id>/ folder into a portable single-file .zip bundle."""
    errors = validate_book_dir(book_dir)
    if errors:
        raise ValueError(f"Cannot zip invalid book dir {book_dir}: {errors}")

    data = json.loads((book_dir / "book.json").read_text(encoding="utf-8"))
    book_id = str(data["book_id"]).strip()
    if not book_id or "/" in book_id or "\\" in book_id or ".." in book_id:
        raise ValueError(f"Unsafe book_id for zip archive: {book_id!r}")

    files_to_pack: list[tuple[Path, str, int]] = [
        (book_dir / "book.json", f"{book_id}/book.json", zipfile.ZIP_DEFLATED),
        (book_dir / str(data["cover_file"]), f"{book_id}/{data['cover_file']}", zipfile.ZIP_STORED),
    ]
    for ch in data["chapters"]:
        audio_name = str(ch["audio_file"])
        files_to_pack.append((book_dir / audio_name, f"{book_id}/{audio_name}", zipfile.ZIP_STORED))

    zip_out.parent.mkdir(parents=True, exist_ok=True)
    tmp_zip = zip_out.with_suffix(".zip.tmp")
    with zipfile.ZipFile(tmp_zip, mode="w") as zf:
        for src_path, arcname, compression in files_to_pack:
            zf.write(src_path, arcname=arcname, compress_type=compression)
    os.replace(tmp_zip, zip_out)
    return zip_out
