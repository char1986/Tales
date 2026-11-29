"""Unit tests for text splitting, Chinese normalization, and book.json manifest contract."""

from pathlib import Path
import zipfile
import numpy as np
import soundfile as sf

from tales_pipeline.ffmpeg_utils import concat_segments_to_mp3, prepare_square_cover
from tales_pipeline.manifest import (
    BookManifest,
    ChapterManifest,
    SCHEMA_VERSION,
    pack_book_dir_to_zip,
    sanitize_chapter_audio_filename,
    validate_book_dir,
    write_json_atomic,
)
from tales_pipeline.splitter import (
    build_chapter_chunks,
    split_chapter_text,
    split_for_oom_retry,
    split_into_chapters,
)
from tales_pipeline.text_normalizer import (
    PronunciationCorrector,
    normalize_chinese_numbers_and_symbols,
    prepare_tts_text,
)


def test_split_into_chapters_and_segment_limits() -> None:
    sample = (
        "第1回 灵根育孕源流出 心性修持大道生\n\n"
        "海外有一国土，名曰傲来国。国近大海，海中有一座名山，唤为花果山。"
        "那座山正当顶上，有一块仙石。其石有三丈六尺五寸高，有二丈四尺围圆。"
        "内育仙胞，一日迸裂，产一石卵，似圆球样大。因见风，化作一个石猴。\n\n"
        "众猴拍手称扬道：“好水！好水！原来此处远通山脚之下，直接大海之波。”\n"
        "第2回 悟彻菩提真妙理 断魔归本合元神\n\n"
        "话表美猴王得了姓名，怡然踊跃，对菩提前作礼启谢。"
    )
    chapters = split_into_chapters(sample)
    assert len(chapters) == 2
    chunks = build_chapter_chunks(chapters, min_chars=40, max_chars=70)
    assert chunks[0].chapter_id == "ch_001"
    assert chunks[1].chapter_id == "ch_002"
    assert all(len(s.text) <= 70 for ch in chunks for s in ch.segments)
    # Paragraph boundaries preserved
    assert chunks[0].segments[-1].para_end is True
    assert any(s.para_end for s in chunks[0].segments[:-1])


def test_split_long_unpunctuated_clause_and_oom_retry() -> None:
    long_line = "花果山福地水帘洞洞天" * 10  # 100 chars without punctuation
    segs = split_chapter_text(long_line, min_chars=40, max_chars=70)
    assert len(segs) == 2
    assert all(len(s.text) <= 70 for s in segs)

    halves = split_for_oom_retry("那座山正当顶上，有一块仙石，内育仙胞，一日迸裂，产一石卵，化作一个石猴。")
    assert len(halves) == 2
    assert all(len(h) > 0 for h in halves)


def test_merge_short_leadin_and_verse_lines() -> None:
    verse = (
        "诗曰：\n\n"
        "混沌未分天地乱，茫茫渺渺无人见。\n\n"
        "自从盘古破鸿濛，开辟从兹清浊辨。\n\n"
        "覆载群生仰至仁，发明万物皆成善。\n\n"
        "欲知造化会元功，须看《西游释厄传》。"
    )
    segs = split_chapter_text(verse, min_chars=40, max_chars=70)
    assert len(segs) <= 2
    assert segs[0].text.startswith("诗曰：混沌")
    assert all(len(s.text) <= 70 for s in segs)


def test_normalizer_and_pronunciation_corrector() -> None:
    norm = normalize_chinese_numbers_and_symbols("2026年[1]共有108回，完成度50%，阅读10-15分钟。")
    assert "二零二六年" in norm
    assert "一百零八" in norm
    assert "百分之五十" in norm
    assert "十到十五" in norm
    assert "[1]" not in norm

    corrector = PronunciationCorrector({"孙行者": "孙XING2者", "行者": "XING2者", "打折": "打ZHE2"})
    text = "孙行者遇到大王，绝不打折。"
    assert prepare_tts_text(text, corrector, enable_pinyin_markup=True) == "孙XING2者遇到大王，绝不打ZHE2。"
    assert prepare_tts_text(text, corrector, enable_pinyin_markup=False) == text


def test_manifest_and_ffmpeg_pack_roundtrip(tmp_path: Path) -> None:
    sr = 24000
    t = np.linspace(0, 0.6, int(sr * 0.6), endpoint=False, dtype=np.float32)
    tone = 0.1 * np.sin(2 * np.pi * 440 * t)
    seg1 = tmp_path / "seg_0001.wav"
    seg2 = tmp_path / "seg_0002.wav"
    sf.write(str(seg1), tone, sr)
    sf.write(str(seg2), tone, sr)

    book_dir = tmp_path / "Books" / "xiyouji"
    audio_name = sanitize_chapter_audio_filename(1, "第1回 石猴出世")
    assert audio_name == "001_石猴出世.mp3"

    duration_sec = concat_segments_to_mp3(
        [(seg1, False), (seg2, True)],
        book_dir / audio_name,
        sentence_pause_ms=300,
        paragraph_pause_ms=650,
    )
    assert duration_sec >= 1
    assert (book_dir / audio_name).exists()

    cover_path = prepare_square_cover(book_dir / "cover.jpg", "西游记（少年畅听版）", "吴承恩")
    assert cover_path.exists()

    manifest = BookManifest(
        schema_version=SCHEMA_VERSION,
        book_id="xiyouji",
        title="西游记（少年畅听版）",
        author="吴承恩",
        category="中国名著",
        language="zh-CN",
        age_range="8-12",
        narrator="测试音色 (OmniVoice)",
        cover_file="cover.jpg",
        chapters=[
            ChapterManifest(
                index=1,
                chapter_id="ch_001",
                title="第1回 石猴出世",
                audio_file=audio_name,
                duration_sec=duration_sec,
                intro_text="东胜神洲傲来国花果山仙石崩裂，跳出一只石猴。",
            )
        ],
    )
    write_json_atomic(book_dir / "book.json", manifest.to_dict())
    errors = validate_book_dir(book_dir)
    assert errors == []

    zip_path = pack_book_dir_to_zip(book_dir, tmp_path / "xiyouji_ch001.zip")
    assert zip_path.exists()
    with zipfile.ZipFile(zip_path, "r") as zf:
        names = set(zf.namelist())
        assert "xiyouji/book.json" in names
        assert "xiyouji/cover.jpg" in names
        assert f"xiyouji/{audio_name}" in names
        assert all(".." not in n and not n.startswith("/") for n in names)
