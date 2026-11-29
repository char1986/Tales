"""Multi-role Markdown script parser and validator for 10-year-old kids adapted chapters."""

from __future__ import annotations

from dataclasses import asdict, dataclass
from pathlib import Path
import re

from tales_pipeline.splitter import clean_text, split_paragraph_into_segments

SPEAKER_TAG_RE = re.compile(r"\\?\[([a-zA-Z0-9_]+)\\?\]\s*")
H1_RE = re.compile(r"^#\s+(.+)$")
H2_RE = re.compile(r"^##\s+(.+)$")


@dataclass(frozen=True)
class RoleSegment:
    seg_id: str
    speaker: str
    text: str
    para_end: bool
    section: str  # "intro" | "body" | "outro"

    def to_dict(self) -> dict:
        return asdict(self)


@dataclass(frozen=True)
class ParsedChapterScript:
    index: int
    chapter_id: str
    title: str
    intro_text: str
    outro_text: str
    segments: list[RoleSegment]
    fallback_speakers: list[str]

    def to_chapter_dict(self) -> dict:
        return {
            "index": self.index,
            "chapter_id": self.chapter_id,
            "title": self.title,
            "intro_text": self.intro_text,
            "outro_text": self.outro_text,
            "segment_count": len(self.segments),
            "char_count": sum(len(s.text) for s in self.segments),
            "segments": [s.to_dict() for s in self.segments],
        }


def _extract_title_from_h1(h1: str, fallback: str) -> str:
    # Strip trailing parenthetical editor notes like "（10 岁儿童二度改编黄金样板稿）"
    cleaned = re.sub(r"[（(][^（）()]*黄金样板[^（）()]*[）)]", "", h1).strip()
    # Turn "《西游记》第 1 回：石猴出世，漂洋过海拜师父" into "第1回 石猴出世，漂洋过海拜师父"
    m = re.search(r"第\s*(\d+|[零一二三四五六七八九十百千万]+)\s*[回章节]\s*[：:]?\s*(.+)", cleaned)
    if m:
        num, sub = m.group(1), m.group(2).strip()
        return f"第{num}回 {sub}" if sub else f"第{num}回"
    return cleaned or fallback


def _detect_section(heading: str) -> str | None:
    low = heading.lower()
    if "intro_text" in low or "开篇导读" in heading:
        return "intro"
    if "segments" in low or "故事正文" in heading or "分角色" in heading:
        return "body"
    if "outro_text" in low or "结尾" in heading or "小知识" in heading:
        return "outro"
    return None


def _parse_speaker_turns(paragraph: str) -> list[tuple[str, str]]:
    """Split a paragraph containing one or more `[speaker] text` tags into ordered (speaker, text) turns."""
    matches = list(SPEAKER_TAG_RE.finditer(paragraph))
    if not matches:
        stripped = paragraph.strip()
        return [("narrator", stripped)] if stripped else []

    turns: list[tuple[str, str]] = []
    for idx, m in enumerate(matches):
        speaker = m.group(1).strip().lower()
        start = m.end()
        end = matches[idx + 1].start() if idx + 1 < len(matches) else len(paragraph)
        utterance = paragraph[start:end].strip()
        if utterance:
            turns.append((speaker, utterance))
    return turns


def parse_multirole_script(
    markdown_text: str,
    chapter_index: int = 1,
    allowed_speakers: set[str] | None = None,
    max_chars: int = 60,
    min_chars: int = 24,
    default_title: str = "第1回",
) -> ParsedChapterScript:
    """Parse a Gemini/AGY adapted multi-role Markdown script and enforce <= max_chars & speaker whitelist."""
    cleaned = clean_text(markdown_text)
    title = default_title
    current_section: str | None = None

    section_paras: dict[str, list[str]] = {"intro": [], "body": [], "outro": []}
    for line in cleaned.split("\n"):
        if not line:
            continue
        m1 = H1_RE.match(line)
        if m1:
            title = _extract_title_from_h1(m1.group(1), fallback=default_title)
            continue
        m2 = H2_RE.match(line)
        if m2:
            current_section = _detect_section(m2.group(1))
            continue
        if current_section is None:
            continue
        section_paras[current_section].append(line)

    whitelist = {s.lower() for s in allowed_speakers} if allowed_speakers else None
    fallback_speakers: list[str] = []
    segments: list[RoleSegment] = []
    intro_parts: list[str] = []
    outro_parts: list[str] = []
    seg_idx = 1

    for section in ("intro", "body", "outro"):
        for para in section_paras[section]:
            turns = _parse_speaker_turns(para)
            for t_i, (raw_speaker, utterance) in enumerate(turns):
                speaker = raw_speaker
                if whitelist is not None and speaker not in whitelist:
                    fallback_speakers.append(speaker)
                    speaker = "narrator"

                if section == "intro":
                    intro_parts.append(utterance)
                elif section == "outro":
                    outro_parts.append(utterance)

                chunks = split_paragraph_into_segments(
                    utterance,
                    min_chars=min_chars,
                    max_chars=max_chars,
                )
                is_last_turn_in_para = t_i == len(turns) - 1
                for c_i, chunk in enumerate(chunks):
                    is_para_end = is_last_turn_in_para and (c_i == len(chunks) - 1)
                    segments.append(
                        RoleSegment(
                            seg_id=f"seg_{seg_idx:04d}",
                            speaker=speaker,
                            text=chunk,
                            para_end=is_para_end,
                            section=section,
                        )
                    )
                    seg_idx += 1

    if not segments:
        raise ValueError("No valid segments parsed from multi-role script markdown")

    return ParsedChapterScript(
        index=chapter_index,
        chapter_id=f"ch_{chapter_index:03d}",
        title=title,
        intro_text=" ".join(intro_parts).strip(),
        outro_text=" ".join(outro_parts).strip(),
        segments=segments,
        fallback_speakers=fallback_speakers,
    )


def parse_multirole_script_file(
    script_path: Path,
    chapter_index: int = 1,
    allowed_speakers: set[str] | None = None,
    max_chars: int = 60,
) -> ParsedChapterScript:
    return parse_multirole_script(
        script_path.read_text(encoding="utf-8"),
        chapter_index=chapter_index,
        allowed_speakers=allowed_speakers,
        max_chars=max_chars,
        default_title=f"第{chapter_index}回",
    )
