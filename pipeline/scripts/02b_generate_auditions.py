"""02b_generate_auditions.py - Download Qwen3-TTS VoiceDesign from ModelScope (CN) and generate 5-role auditions."""

from __future__ import annotations

import argparse
from dataclasses import asdict, dataclass
import gc
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time

import numpy as np
import soundfile as sf

SRC_DIR = Path(__file__).resolve().parents[1] / "src"
if str(SRC_DIR) not in sys.path:
    sys.path.insert(0, str(SRC_DIR))

from tales_pipeline.ffmpeg_utils import find_ffmpeg
from tales_pipeline.manifest import write_json_atomic
from tales_pipeline.tts_engine import select_torch_dtype_name, write_wav_atomic


@dataclass(frozen=True)
class AuditionSpec:
    role: str
    role_zh: str
    variant: str
    label: str
    seed: int
    speed: float
    instruct: str
    text: str


XIYOUJI_AUDITIONS: list[AuditionSpec] = [
    # 1. narrator (3 candidates)
    AuditionSpec(
        role="narrator",
        role_zh="旁白（讲书人）",
        variant="A",
        label="温暖大叔讲书人",
        seed=101,
        speed=1.0,
        instruct="温暖亲切、沉稳儒雅的青年到中年男声，普通话标准清晰，像睡前给十岁孩子讲故事的爸爸，语调温和自然、带有画面感和神秘感，节奏从容不急促。",
        text="欢迎来到《西游记》的第一集！今天咱们就从头讲起，看看这只从石头缝里蹦出来的小猴子，是怎么当上美猴王的。",
    ),
    AuditionSpec(
        role="narrator",
        role_zh="旁白（讲书人）",
        variant="B",
        label="温柔知心大姐姐",
        seed=102,
        speed=1.0,
        instruct="温柔清甜、亲切自然的年轻女声，普通话标准清晰，像儿童故事电台主播一样生动有亲和力，语速适中、起伏自然、听着很舒服。",
        text="欢迎来到《西游记》的第一集！今天咱们就从头讲起，看看这只从石头缝里蹦出来的小猴子，是怎么当上美猴王的。",
    ),
    AuditionSpec(
        role="narrator",
        role_zh="旁白（讲书人）",
        variant="C",
        label="风趣评书说书人",
        seed=103,
        speed=1.0,
        instruct="嗓音明亮厚实、风趣幽默的中年男声，带有一点生动有趣的评书说书人韵味，咬字清楚有活力，能紧紧吸引十岁孩子的注意力。",
        text="欢迎来到《西游记》的第一集！今天咱们就从头讲起，看看这只从石头缝里蹦出来的小猴子，是怎么当上美猴王的。",
    ),
    # 2. wukong (3 candidates)
    AuditionSpec(
        role="wukong",
        role_zh="孙悟空（石猴 / 美猴王）",
        variant="A",
        label="清亮机灵少年音",
        seed=201,
        speed=1.05,
        instruct="活泼清亮、充满好奇心和朝气的十岁左右少年男声，语速略快，语气兴奋机灵、古灵精怪，带着天真无畏的欢快感。",
        text="大造化！大造化！里面没水，是个遮风挡雨的超级大房子！太棒了！从今天起，我就叫孙悟空啦！",
    ),
    AuditionSpec(
        role="wukong",
        role_zh="孙悟空（石猴 / 美猴王）",
        variant="B",
        label="爽朗英气小英雄",
        seed=202,
        speed=1.05,
        instruct="声音脆亮爽朗、元气满满的少年英雄音，略带一点自信与傲气，吐字干脆利落，说话充满朝气与冲劲。",
        text="大造化！大造化！里面没水，是个遮风挡雨的超级大房子！太棒了！从今天起，我就叫孙悟空啦！",
    ),
    AuditionSpec(
        role="wukong",
        role_zh="孙悟空（石猴 / 美猴王）",
        variant="C",
        label="调皮灵动小猴精",
        seed=203,
        speed=1.08,
        instruct="嗓音尖亮灵巧、俏皮爱闹的顽皮男孩音，语调跳跃活泼、情绪丰富，听起来像一只古灵精怪、坐不住的小猴子。",
        text="大造化！大造化！里面没水，是个遮风挡雨的超级大房子！太棒了！从今天起，我就叫孙悟空啦！",
    ),
    # 3. yudi (2 candidates)
    AuditionSpec(
        role="yudi",
        role_zh="玉皇大帝",
        variant="A",
        label="浑厚威严天帝音",
        seed=301,
        speed=0.95,
        instruct="声音低沉浑厚、从容淡定、自带威严的成熟中年男声，语速偏慢，吐字沉稳大气，有高高在上的天庭帝王气度。",
        text="哦，原来是天地精华生出来的小东西，没什么稀奇的。且让他去吧，不必大惊小怪。",
    ),
    AuditionSpec(
        role="yudi",
        role_zh="玉皇大帝",
        variant="B",
        label="雍容儒雅玉帝音",
        seed=302,
        speed=0.96,
        instruct="醇厚儒雅、气度非凡的成熟男声，低音扎实，语气温和淡然中透着不怒自威的尊贵感，听起来宽容大气。",
        text="哦，原来是天地精华生出来的小东西，没什么稀奇的。且让他去吧，不必大惊小怪。",
    ),
    # 4. puti (2 candidates)
    AuditionSpec(
        role="puti",
        role_zh="菩提祖师",
        variant="A",
        label="苍老慈祥白胡子爷爷",
        seed=401,
        speed=0.94,
        instruct="苍老慈祥、声音略带柔和沙哑感的智者老爷爷声音，语速缓慢从容，仙风道骨，语气里充满宽厚笑意与智慧。",
        text="我门下有十二个辈分字，排到你正好是第十辈的悟字。从今往后，你就叫——孙悟空！",
    ),
    AuditionSpec(
        role="puti",
        role_zh="菩提祖师",
        variant="B",
        label="清雅飘逸得道仙师",
        seed=402,
        speed=0.95,
        instruct="年长沉静、嗓音清润悠远的得道高人老者男声，气息绵长，不紧不慢，透着神秘感与温和慈悲。",
        text="我门下有十二个辈分字，排到你正好是第十辈的悟字。从今往后，你就叫——孙悟空！",
    ),
    # 5. crowd (2 candidates)
    AuditionSpec(
        role="crowd",
        role_zh="配角群像（老猴 / 樵夫 / 仙童）",
        variant="A",
        label="爽朗热情山间大叔",
        seed=501,
        speed=1.02,
        instruct="爽朗热情、接地气的青年到中年男声，语气自然俏皮、带着生活气息和笑意，吐字清晰，适合演热心樵夫和猴群配角。",
        text="哎呀，你认错人啦！我哪是什么神仙，我就是个普普通通的砍柴人。顺着这条路往南走七八里，就是斜月三星洞！",
    ),
    AuditionSpec(
        role="crowd",
        role_zh="配角群像（老猴 / 樵夫 / 仙童）",
        variant="B",
        label="清脆伶俐小仙童",
        seed=502,
        speed=1.03,
        instruct="声音清脆明亮、礼貌伶俐的少年童声，语调轻快友好、热情洋溢，适合演小仙童和机灵配角。",
        text="哎呀，你认错人啦！我哪是什么神仙，我就是个普普通通的砍柴人。顺着这条路往南走七八里，就是斜月三星洞！",
    ),
]


def ensure_model_downloaded_modelscope(model_id: str, local_dir: Path) -> Path:
    """Download Qwen3-TTS model cleanly from Alibaba ModelScope domestic CDN."""
    from modelscope.hub.snapshot_download import snapshot_download

    local_dir.mkdir(parents=True, exist_ok=True)
    print(f"[Audition] Ensuring {model_id} via ModelScope (CN CDN) -> {local_dir}", flush=True)
    t0 = time.perf_counter()
    resolved = snapshot_download(model_id=model_id, local_dir=str(local_dir))
    print(f"[Audition] ModelScope ready in {time.perf_counter() - t0:.1f}s -> {resolved}", flush=True)
    return Path(resolved)


def wav_to_loudnorm_mp3(wav_path: Path, mp3_path: Path, bitrate: str = "128k") -> None:
    mp3_path.parent.mkdir(parents=True, exist_ok=True)
    tmp_mp3 = mp3_path.with_suffix(".mp3.tmp")
    ffmpeg = find_ffmpeg()
    cmd = [
        ffmpeg,
        "-y",
        "-hide_banner",
        "-loglevel",
        "error",
        "-i",
        str(wav_path),
        "-af",
        "loudnorm=I=-16:TP=-1.5:LRA=11",
        "-ac",
        "1",
        "-ar",
        "24000",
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
        raise RuntimeError(f"FFmpeg audition mp3 failed: {res.stderr.strip()}")
    os.replace(tmp_mp3, mp3_path)


def load_voicedesign_model(model_dir: Path, dtype_req: str = "auto"):
    os.environ.setdefault("PYTORCH_CUDA_ALLOC_CONF", "expandable_segments:True")
    import torch
    from qwen_tts import Qwen3TTSModel

    has_cuda = torch.cuda.is_available()
    cc = torch.cuda.get_device_capability(0) if has_cuda else None
    dtype_name = select_torch_dtype_name(dtype_req, compute_capability=cc)
    torch_dtype = getattr(torch, dtype_name)

    gpu_name = torch.cuda.get_device_name(0) if has_cuda else "cpu"
    vram_total_mb = (
        round(torch.cuda.get_device_properties(0).total_memory / (1024 * 1024), 1) if has_cuda else 0.0
    )

    if has_cuda:
        torch.cuda.reset_peak_memory_stats()

    load_mode = "cuda:0"
    print(f"[Audition] Loading {model_dir} on {gpu_name} (cc={cc}, dtype={dtype_name}, attn=sdpa)...", flush=True)
    try:
        model = Qwen3TTSModel.from_pretrained(
            str(model_dir),
            device_map="cuda:0" if has_cuda else "cpu",
            dtype=torch_dtype,
            attn_implementation="sdpa",
        )
    except Exception as exc:
        if not has_cuda:
            raise
        print(f"[Audition] cuda:0 full load hit {type(exc).__name__}: {exc} -> retrying device_map=auto (4800MiB cap)", flush=True)
        gc.collect()
        torch.cuda.empty_cache()
        load_mode = "auto_offload"
        model = Qwen3TTSModel.from_pretrained(
            str(model_dir),
            device_map="auto",
            max_memory={0: "4800MiB", "cpu": "16GiB"},
            dtype=torch_dtype,
            attn_implementation="sdpa",
        )

    return model, {
        "gpu_name": gpu_name,
        "compute_capability": f"{cc[0]}.{cc[1]}" if cc else "cpu",
        "dtype": dtype_name,
        "load_mode": load_mode,
        "vram_total_mb": vram_total_mb,
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="Generate 5-role Qwen3-TTS voice audition candidates.")
    parser.add_argument("--model-id", default="Qwen/Qwen3-TTS-12Hz-1.7B-VoiceDesign")
    parser.add_argument(
        "--model-dir",
        type=Path,
        default=Path("models/Qwen3-TTS-12Hz-1.7B-VoiceDesign"),
    )
    parser.add_argument(
        "--work-out",
        type=Path,
        default=Path("work/voice_auditions/xiyouji"),
        help="Local lossless WAV + TXT cache directory",
    )
    parser.add_argument(
        "--drive-out",
        type=Path,
        default=Path(r"C:\Data\Gemini\GDrive-Ultra\我的云端硬盘\Repo\Tales\03_books_pipeline\voice_auditions"),
        help="Google Drive audition MP3 & guide directory",
    )
    parser.add_argument("--dtype", choices=["auto", "fp16", "bf16"], default="auto")
    parser.add_argument("--force", action="store_true", help="Regenerate even if WAV exists")
    args = parser.parse_args()

    model_dir = ensure_model_downloaded_modelscope(args.model_id, args.model_dir)
    model, hw_info = load_voicedesign_model(model_dir, dtype_req=args.dtype)

    import torch

    args.work_out.mkdir(parents=True, exist_ok=True)
    args.drive_out.mkdir(parents=True, exist_ok=True)

    results: list[dict] = []
    t_all = time.perf_counter()

    for idx, spec in enumerate(XIYOUJI_AUDITIONS, start=1):
        stem = f"{idx:02d}_{spec.role}_{spec.variant}_{spec.label}"
        wav_path = args.work_out / f"{stem}.wav"
        txt_path = args.work_out / f"{stem}.txt"
        mp3_path = args.drive_out / f"{stem}.mp3"

        t0 = time.perf_counter()
        if wav_path.exists() and not args.force:
            data, sr = sf.read(str(wav_path), dtype="float32")
            dur = len(data) / float(sr)
            status = "cached"
        else:
            torch.manual_seed(spec.seed)
            if torch.cuda.is_available():
                torch.cuda.manual_seed_all(spec.seed)
            with torch.inference_mode():
                wavs, sr = model.generate_voice_design(
                    text=spec.text,
                    language="Chinese",
                    instruct=spec.instruct,
                    non_streaming_mode=True,
                )
            audio = np.asarray(wavs[0], dtype=np.float32)
            dur = len(audio) / float(sr)
            write_wav_atomic(wav_path, audio, int(sr))
            txt_path.write_text(spec.text + "\n", encoding="utf-8")
            status = "generated"
            gc.collect()
            if torch.cuda.is_available():
                torch.cuda.empty_cache()

        wav_to_loudnorm_mp3(wav_path, mp3_path)
        wall = round(time.perf_counter() - t0, 2)
        rms = float(np.sqrt(np.mean(sf.read(str(wav_path), dtype="float32")[0] ** 2)))
        peak_alloc = (
            round(torch.cuda.max_memory_allocated() / (1024 * 1024), 1) if torch.cuda.is_available() else 0.0
        )
        peak_res = (
            round(torch.cuda.max_memory_reserved() / (1024 * 1024), 1) if torch.cuda.is_available() else 0.0
        )

        print(
            f"[{idx:02d}/{len(XIYOUJI_AUDITIONS)}] {stem} ({status}) dur={dur:.2f}s wall={wall:.2f}s "
            f"rms={rms:.4f} peak_alloc={peak_alloc}MB peak_res={peak_res}MB",
            flush=True,
        )
        results.append(
            {
                **asdict(spec),
                "stem": stem,
                "wav_file": str(wav_path),
                "txt_file": str(txt_path),
                "mp3_file": mp3_path.name,
                "duration_sec": round(dur, 2),
                "wall_sec": wall,
                "rms": round(rms, 4),
                "status": status,
            }
        )

    peak_mem = {}
    if torch.cuda.is_available():
        peak_mem = {
            "vram_total_mb": hw_info["vram_total_mb"],
            "peak_allocated_mb": round(torch.cuda.max_memory_allocated() / (1024 * 1024), 1),
            "peak_reserved_mb": round(torch.cuda.max_memory_reserved() / (1024 * 1024), 1),
        }

    metrics = {
        "model_id": args.model_id,
        "download_source": "modelscope.cn (domestic CN CDN)",
        "hardware": hw_info,
        "peak_memory_mb": peak_mem,
        "total_wall_sec": round(time.perf_counter() - t_all, 2),
        "candidates": results,
    }
    write_json_atomic(args.work_out / "audition_metrics.json", metrics)

    # Write human-friendly AUDITION_GUIDE.md directly into Drive voice_auditions/
    lines = [
        "# 《西游记》5 角色 Qwen3-TTS 试音选角单（AUDITION_GUIDE）",
        "",
        f"- **生成引擎**：`{args.model_id}`（通过阿里魔搭 `modelscope.cn` 国内直连下载）",
        f"- **硬件实测**：`{hw_info['gpu_name']}`（`dtype={hw_info['dtype']}`, `mode={hw_info['load_mode']}`），"
        f"PyTorch 峰值显存 `{peak_mem.get('peak_allocated_mb', 0)} MB` allocated / `{peak_mem.get('peak_reserved_mb', 0)} MB` reserved",
        "- **试听方式**：以下所有 `.mp3` 均已统一 `-16 LUFS` 响度，可直接点开对比；对应的无损 24kHz `.wav` + 逐字稿 `.txt` 已保留在本地 `work/voice_auditions/xiyouji/`，**您选定后我将直接复制无损锚点并锁入 `pipeline/voices/cast.json`**。",
        "",
        "## 候选试音对照表",
        "",
        "| 角色 (`speaker`) | 编号 | 风格定位 | 试听文件 | 时长 | 试音台词 |",
        "| :--- | :---: | :--- | :--- | :---: | :--- |",
    ]
    for r in results:
        lines.append(
            f"| `{r['role']}`（{r['role_zh']}） | **{r['variant']}** | {r['label']} | `{r['mp3_file']}` | {r['duration_sec']}s | {r['text']} |"
        )

    lines.extend(
        [
            "",
            "## 拍板回复格式示例",
            "",
            "听完后您只需回复类似一句话（也可提出微调要求或某角色重抽）：",
            "> 旁白选 **A**（或之后换我真人录音）、孙悟空选 **B**、玉帝选 **A**、菩提祖师选 **A**、配角选 **A**。",
            "",
            "确认后我会立刻把选定音色锁进 `pipeline/voices/cast.json`，再用 `Qwen3-TTS-12Hz-0.6B-Base` 跑《西游记》第 1 回完整多角色版本！",
            "",
        ]
    )
    guide_path = args.drive_out / "AUDITION_GUIDE.md"
    guide_path.write_text("\n".join(lines), encoding="utf-8")
    print(f"[Audition] DONE! Guide -> {guide_path} | Peak mem: {peak_mem}", flush=True)


if __name__ == "__main__":
    main()
