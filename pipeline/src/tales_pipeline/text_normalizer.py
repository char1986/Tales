"""Chinese text normalization and polyphone pronunciation correction."""

from __future__ import annotations

import json
from pathlib import Path
import re

try:
    import cn2an
except ImportError:  # pragma: no cover
    cn2an = None  # type: ignore[assignment]

DIGIT_MAP = str.maketrans("0123456789", "零一二三四五六七八九")

FOOTNOTE_RE = re.compile(r"\[\d+\]")
MARKDOWN_DECOR_RE = re.compile(r"[*_`#]+")
YEAR_RE = re.compile(r"(?<!\d)((?:1[0-9]|20)\d{2})年")
PERCENT_RE = re.compile(r"(?<!\d)(\d+(?:\.\d+)?)%")
RANGE_RE = re.compile(r"(?<!\d)(\d+)\s*[-~～—]\s*(\d+)(?!\d)")
NUMBER_RE = re.compile(r"(?<!\d)(\d+(?:\.\d+)?)(?!\d)")


def _num_to_zh(num_str: str) -> str:
    if cn2an is not None:
        try:
            return cn2an.an2cn(num_str, "low")
        except Exception:
            pass
    if "." in num_str:
        left, right = num_str.split(".", 1)
        return f"{left.translate(DIGIT_MAP)}点{right.translate(DIGIT_MAP)}"
    return num_str.translate(DIGIT_MAP)


def normalize_chinese_numbers_and_symbols(text: str) -> str:
    """Pure-Python fallback normalizer for Arabic digits, years, percentages, and noise."""
    out = FOOTNOTE_RE.sub("", text)
    out = MARKDOWN_DECOR_RE.sub("", out)
    out = YEAR_RE.sub(lambda m: f"{m.group(1).translate(DIGIT_MAP)}年", out)
    out = PERCENT_RE.sub(lambda m: f"百分之{_num_to_zh(m.group(1))}", out)
    out = RANGE_RE.sub(lambda m: f"{_num_to_zh(m.group(1))}到{_num_to_zh(m.group(2))}", out)
    out = NUMBER_RE.sub(lambda m: _num_to_zh(m.group(1)), out)
    return re.sub(r"\s+", " ", out).strip()


class PronunciationCorrector:
    """Dictionary-based polyphone replacement for Chinese classics."""

    def __init__(self, rules: dict[str, str] | None = None) -> None:
        cleaned = {k: v for k, v in (rules or {}).items() if k and v and k != v}
        self._rules = cleaned
        if cleaned:
            ordered = sorted(cleaned.keys(), key=len, reverse=True)
            self._pattern: re.Pattern[str] | None = re.compile(
                "|".join(re.escape(k) for k in ordered)
            )
        else:
            self._pattern = None

    @classmethod
    def from_json(cls, path: Path) -> "PronunciationCorrector":
        if not path.exists():
            return cls({})
        data = json.loads(path.read_text(encoding="utf-8"))
        rules = data.get("rules", data) if isinstance(data, dict) else {}
        return cls(rules if isinstance(rules, dict) else {})

    def apply(self, text: str, enable_pinyin_markup: bool = True) -> str:
        """Apply polyphone rules. Disable pinyin markup for non-OmniVoice engines (e.g. edge-tts)."""
        if not enable_pinyin_markup or self._pattern is None:
            return text
        return self._pattern.sub(lambda m: self._rules[m.group(0)], text)


def prepare_tts_text(
    text: str,
    corrector: PronunciationCorrector | None = None,
    enable_pinyin_markup: bool = True,
    normalize_numbers: bool = True,
) -> str:
    """Normalize text for TTS input without altering original punctuation cadence."""
    out = text.strip()
    if normalize_numbers:
        out = normalize_chinese_numbers_and_symbols(out)
    if corrector is not None:
        out = corrector.apply(out, enable_pinyin_markup=enable_pinyin_markup)
    return out
