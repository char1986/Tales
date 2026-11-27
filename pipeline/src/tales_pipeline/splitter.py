"""Text ingestion, chapter splitting, and 6GB/8GB-safe short-sentence chunking."""

from __future__ import annotations

from dataclasses import asdict, dataclass
from pathlib import Path
import re
from typing import Iterable

CHAPTER_HEADER_RE = re.compile(
    r"^\s*(第[零一二三四五六七八九十百千万〇两0-9]+[回章节卷][^\n]{0,60}|Chapter\s+[0-9IVXLCDM]+[^\n]{0,60})\s*$",
    re.IGNORECASE,
)

# Split after Chinese/English sentence terminators, keeping trailing quotes attached.
SENTENCE_END_RE = re.compile(r'([。！？；\!\?;]+[”’』」"\'\)]*)')
CLAUSE_SPLIT_RE = re.compile(r'([，、：:,]+[”’』」"\'\)]*)')
WHITESPACE_RE = re.compile(r"[ \t\u3000]+")


@dataclass(frozen=True)
class Segment:
    seg_id: str
    text: str
    para_end: bool = False

    def to_dict(self) -> dict:
        return asdict(self)


@dataclass(frozen=True)
class ChapterChunk:
    index: int
    chapter_id: str
    title: str
    raw_text: str
    segments: list[Segment]

    def to_dict(self) -> dict:
        return {
            "index": self.index,
            "chapter_id": self.chapter_id,
            "title": self.title,
            "segment_count": len(self.segments),
            "char_count": sum(len(s.text) for s in self.segments),
            "segments": [s.to_dict() for s in self.segments],
        }


def clean_text(raw: str) -> str:
    """Normalize line endings, strip control chars and excessive spaces."""
    text = raw.replace("\r\n", "\n").replace("\r", "\n")
    text = text.replace("\ufeff", "")
    lines = []
    for line in text.split("\n"):
        cleaned = WHITESPACE_RE.sub(" ", line).strip()
        lines.append(cleaned)
    return "\n".join(lines).strip()


def load_source_text(input_path: Path) -> str:
    """Load plain text from .txt or .epub file."""
    suffix = input_path.suffix.lower()
    if suffix == ".txt":
        for enc in ("utf-8", "utf-8-sig", "gb18030"):
            try:
                return clean_text(input_path.read_text(encoding=enc))
            except UnicodeDecodeError:
                continue
        raise ValueError(f"Unsupported text encoding for {input_path}")

    if suffix == ".epub":
        import ebooklib
        from bs4 import BeautifulSoup
        from ebooklib import epub

        book = epub.read_epub(str(input_path))
        parts: list[str] = []
        for item in book.get_items_of_type(ebooklib.ITEM_DOCUMENT):
            soup = BeautifulSoup(item.get_content(), "html.parser")
            txt = soup.get_text("\n")
            if txt.strip():
                parts.append(txt.strip())
        return clean_text("\n\n".join(parts))

    raise ValueError(f"Unsupported input format: {input_path.suffix} (expected .txt or .epub)")


def split_into_chapters(text: str, default_title: str = "第1回") -> list[tuple[str, str]]:
    """Split raw book text into [(title, body), ...] pairs."""
    lines = clean_text(text).split("\n")
    chapters: list[tuple[str, list[str]]] = []
    current_title: str | None = None
    current_lines: list[str] = []

    for line in lines:
        if CHAPTER_HEADER_RE.match(line):
            if current_title is not None and any(l.strip() for l in current_lines):
                chapters.append((current_title, current_lines))
            current_title = line.strip()
            current_lines = []
        else:
            current_lines.append(line)

    if current_title is not None and any(l.strip() for l in current_lines):
        chapters.append((current_title, current_lines))

    if not chapters:
        body = "\n".join(lines).strip()
        return [(default_title, body)] if body else []

    return [(title, "\n".join(body_lines).strip()) for title, body_lines in chapters]


def _hard_wrap(text: str, max_chars: int) -> list[str]:
    """Last-resort deterministic split when a clause has no punctuation."""
    chunks: list[str] = []
    remaining = text.strip()
    while len(remaining) > max_chars:
        cut = max_chars
        # Prefer splitting at whitespace for English text
        space_pos = remaining.rfind(" ", 0, max_chars + 1)
        if space_pos >= max_chars // 2:
            cut = space_pos
        chunks.append(remaining[:cut].strip())
        remaining = remaining[cut:].strip()
    if remaining:
        chunks.append(remaining)
    return chunks


def _split_long_sentence(sentence: str, max_chars: int) -> list[str]:
    """Split a sentence exceeding max_chars at commas/colons, then hard-wrap if needed."""
    sentence = sentence.strip()
    if len(sentence) <= max_chars:
        return [sentence] if sentence else []

    tokens = CLAUSE_SPLIT_RE.split(sentence)
    clauses: list[str] = []
    i = 0
    while i < len(tokens):
        part = tokens[i]
        punct = tokens[i + 1] if i + 1 < len(tokens) else ""
        combined = (part + punct).strip()
        if combined:
            clauses.append(combined)
        i += 2

    if len(clauses) <= 1:
        return _hard_wrap(sentence, max_chars)

    merged: list[str] = []
    buf = ""
    for clause in clauses:
        if len(clause) > max_chars:
            if buf:
                merged.append(buf)
                buf = ""
            merged.extend(_hard_wrap(clause, max_chars))
            continue

        if not buf:
            buf = clause
        elif len(buf) + len(clause) <= max_chars:
            buf += clause
        else:
            merged.append(buf)
            buf = clause

    if buf:
        merged.append(buf)
    return merged


def split_paragraph_into_segments(
    paragraph: str,
    min_chars: int = 40,
    max_chars: int = 70,
) -> list[str]:
    """Split a single paragraph into TTS-safe chunks targeting 40-70 Chinese chars (hard cap <= max_chars)."""
    paragraph = clean_text(paragraph).replace("\n", "")
    if not paragraph:
        return []

    tokens = SENTENCE_END_RE.split(paragraph)
    raw_sentences: list[str] = []
    i = 0
    while i < len(tokens):
        body = tokens[i]
        punct = tokens[i + 1] if i + 1 < len(tokens) else ""
        sent = (body + punct).strip()
        if sent:
            raw_sentences.append(sent)
        i += 2

    atomic_units: list[str] = []
    for sent in raw_sentences:
        if len(sent) > max_chars:
            atomic_units.extend(_split_long_sentence(sent, max_chars))
        else:
            atomic_units.append(sent)

    # Merge short adjacent sentences inside the same paragraph up to max_chars
    merged: list[str] = []
    buf = ""
    for unit in atomic_units:
        if not buf:
            buf = unit
        elif len(buf) < min_chars and len(buf) + len(unit) <= max_chars:
            sep = " " if (buf[-1].isascii() and unit[0].isascii()) else ""
            buf = f"{buf}{sep}{unit}"
        elif len(buf) + len(unit) <= max_chars and len(unit) <= 18:
            # Avoid leaving tiny trailing exclamations isolated
            sep = " " if (buf[-1].isascii() and unit[0].isascii()) else ""
            buf = f"{buf}{sep}{unit}"
        else:
            merged.append(buf)
            buf = unit

    if buf:
        # If the final piece is very short and fits in previous segment, merge it cleanly
        if merged and len(buf) <= 14 and len(merged[-1]) + len(buf) <= max_chars:
            sep = " " if (merged[-1][-1].isascii() and buf[0].isascii()) else ""
            merged[-1] = f"{merged[-1]}{sep}{buf}"
        else:
            merged.append(buf)

    return merged


def _merge_short_leadin_and_verse_paragraphs(
    paragraphs: list[str],
    max_chars: int = 70,
) -> list[str]:
    """Attach tiny lead-ins (e.g. '诗曰：', '但见那：') to next paragraph and group short verse lines."""
    merged: list[str] = []
    i = 0
    while i < len(paragraphs):
        cur = paragraphs[i]
        # Attach short colon-ending lead-in directly to the following paragraph
        if len(cur) <= 14 and cur.endswith(("：", ":")) and i + 1 < len(paragraphs):
            nxt = paragraphs[i + 1]
            if len(cur) + len(nxt) <= max_chars:
                cur = cur + nxt
                i += 2
            else:
                merged.append(cur)
                i += 1
                continue
        else:
            i += 1

        # Group consecutive short verse couplets (<= 24 chars each) into natural 2-4 line stanzas
        while i < len(paragraphs) and len(cur) <= 36 and len(paragraphs[i]) <= 24:
            if len(cur) + len(paragraphs[i]) <= max_chars:
                cur = cur + paragraphs[i]
                i += 1
            else:
                break
        merged.append(cur)
    return merged


def split_chapter_text(
    text: str,
    min_chars: int = 40,
    max_chars: int = 70,
) -> list[Segment]:
    """Split a full chapter into ordered Segments preserving paragraph boundaries."""
    raw_paragraphs = [p.strip() for p in re.split(r"\n+", clean_text(text)) if p.strip()]
    paragraphs = _merge_short_leadin_and_verse_paragraphs(raw_paragraphs, max_chars=max_chars)
    segments: list[Segment] = []
    idx = 1
    for para in paragraphs:
        chunks = split_paragraph_into_segments(para, min_chars=min_chars, max_chars=max_chars)
        for j, chunk in enumerate(chunks):
            segments.append(
                Segment(
                    seg_id=f"seg_{idx:04d}",
                    text=chunk,
                    para_end=(j == len(chunks) - 1),
                )
            )
            idx += 1
    return segments


def split_for_oom_retry(text: str) -> list[str]:
    """Split a single segment roughly in half for CUDA OOM recovery."""
    text = text.strip()
    if len(text) <= 20:
        return [text]

    mid = len(text) // 2
    # Try splitting at punctuation nearest the midpoint
    best_pos = -1
    best_dist = len(text)
    for m in re.finditer(r"[，。！？；、：:, ]", text):
        pos = m.end()
        if 8 <= pos <= len(text) - 8:
            dist = abs(pos - mid)
            if dist < best_dist:
                best_dist = dist
                best_pos = pos

    if best_pos == -1:
        best_pos = mid

    left = text[:best_pos].strip()
    right = text[best_pos:].strip()
    return [part for part in (left, right) if part]


def build_chapter_chunks(
    chapters: Iterable[tuple[str, str]],
    start_index: int = 1,
    min_chars: int = 40,
    max_chars: int = 70,
) -> list[ChapterChunk]:
    """Convert raw (title, body) chapters into structured ChapterChunk objects."""
    result: list[ChapterChunk] = []
    for offset, (title, body) in enumerate(chapters):
        idx = start_index + offset
        segs = split_chapter_text(body, min_chars=min_chars, max_chars=max_chars)
        result.append(
            ChapterChunk(
                index=idx,
                chapter_id=f"ch_{idx:03d}",
                title=title.strip(),
                raw_text=body,
                segments=segs,
            )
        )
    return result
