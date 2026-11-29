"""Unit tests for M2 multi-role script parsing, cast.json loading, Qwen3 selection, and 420ms dialogue pauses."""

from pathlib import Path

from tales_pipeline.ffmpeg_utils import compute_pause_ms, find_multirole_preview_start
from tales_pipeline.qwen3_engine import load_cast_config, select_qwen3_base_model_id, select_qwen3_dtype_name
from tales_pipeline.script_parser import parse_multirole_script


SAMPLE_MD = r"""# 《西游记》第 1 回：石猴出世，漂洋过海拜师父（10 岁儿童二度改编黄金样板稿）

## 一、开篇导读 (`intro_text`)

\[narrator\] 欢迎来到《西游记》的第一集！今天咱们就从头讲起。

## 二、分角色故事正文 (`segments`)

\[narrator\] 祖师问它： \[puti\] 你从哪儿来？叫什么名字？ \[wukong\] 我从东边花果山水帘洞漂洋过海来的，没有爹娘，也没名字。 \[unknown_npc\] 未知角色应自动回退旁白！

## 三、结尾悬念与 10 岁小知识 (`outro_text`)

\[narrator\] 孙悟空后来是怎么学到七十二变的呢？咱们下一回接着讲！
"""


def test_parse_multirole_script_and_whitelist_fallback() -> None:
    parsed = parse_multirole_script(
        SAMPLE_MD,
        chapter_index=1,
        allowed_speakers={"narrator", "wukong", "puti", "yudi", "crowd"},
        max_chars=60,
    )
    assert parsed.chapter_id == "ch_001"
    assert parsed.title == "第1回 石猴出世，漂洋过海拜师父"
    assert "欢迎来到" in parsed.intro_text
    assert "下一回接着讲" in parsed.outro_text
    assert all(len(s.text) <= 60 for s in parsed.segments)
    assert parsed.fallback_speakers == ["unknown_npc"]
    speakers = [s.speaker for s in parsed.segments]
    assert "puti" in speakers
    assert "wukong" in speakers
    assert "unknown_npc" not in speakers


def test_qwen3_adaptive_model_selection() -> None:
    # RTX 2060 6GB -> 0.6B-Base
    assert select_qwen3_base_model_id("auto", (7, 5), 6144.0) == "Qwen/Qwen3-TTS-12Hz-0.6B-Base"
    # RTX 4060 8GB -> 1.7B-Base
    assert select_qwen3_base_model_id("auto", (8, 9), 8192.0) == "Qwen/Qwen3-TTS-12Hz-1.7B-Base"
    # Explicit override respected
    assert select_qwen3_base_model_id("Qwen/Qwen3-TTS-12Hz-0.6B-Base", (8, 9), 8192.0) == "Qwen/Qwen3-TTS-12Hz-0.6B-Base"
    # Native bfloat16 default avoids Turing fp16 overflow in 0.6B-Base code_predictor
    assert select_qwen3_dtype_name("auto") == "bfloat16"
    assert select_qwen3_dtype_name("fp32") == "float32"


def test_cast_json_loads_repo_cast() -> None:
    repo_root = Path(__file__).resolve().parents[2]
    cast = load_cast_config(repo_root / "pipeline" / "voices" / "cast.json", repo_root=repo_root)
    assert cast.book_id == "xiyouji"
    assert {"narrator", "wukong", "yudi", "puti", "crowd"}.issubset(cast.speaker_ids)


def test_pause_cadence_and_multirole_preview_locator() -> None:
    assert compute_pause_ms(False, "narrator", "narrator") == 300
    assert compute_pause_ms(False, "narrator", "wukong") == 420
    assert compute_pause_ms(True, "narrator", "wukong") == 650

    timeline = [
        {"seg_id": "seg_0001", "speaker": "narrator", "start_sec": 0.0, "end_sec": 15.0},
        {"seg_id": "seg_0002", "speaker": "yudi", "start_sec": 15.4, "end_sec": 25.0},
        {"seg_id": "seg_0003", "speaker": "narrator", "start_sec": 100.0, "end_sec": 110.0},
        {"seg_id": "seg_0004", "speaker": "puti", "start_sec": 110.4, "end_sec": 122.0},
        {"seg_id": "seg_0005", "speaker": "wukong", "start_sec": 122.4, "end_sec": 135.0},
        {"seg_id": "seg_0006", "speaker": "puti", "start_sec": 135.4, "end_sec": 148.0},
    ]
    start = find_multirole_preview_start(timeline, {"narrator", "wukong", "puti"}, window_sec=60.0)
    assert start == 100.0
