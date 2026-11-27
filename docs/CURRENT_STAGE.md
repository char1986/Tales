# CURRENT_STAGE · Tales（热状态卡）

> **维护规则**：严格保持 `< 3 KB`，每次阶段切换或完成里程碑后立即刷新。

## 当前状态
- **当前里程碑**：`M0 + M1 已完成并提交 M1_handoff.md`，等待负责人验收试听样片后启动 **M2（批量制片 + 10 岁适龄改编 + 多引擎增强）**
- **最后更新**：2026-11-28
- **M1 实测基线（本机 RTX 2060 6GB）**：
  - 全章《西游记》第 1 回（7,062 字 → 140 短句，上限 70 字）零 OOM 合成完成；
  - PyTorch 峰值显存：**2,217.2 MB allocated / 2,286.0 MB reserved**（`dtype=float16`, `load_asr=False`）；
  - 耗时 `1,395.44s` / 原始语音 `1,281.6s`（拼接后 `1,342s` = 22 分 22 秒，RTF `1.0888`）；
  - 成品书包：`output_books/Books/xiyouji/`（`book.json` v1.0 0 错误、`cover.jpg` 1024×1024、`001_灵根育孕源流出_心性修持大道生.mp3` 20.97 MB，实测 `-17.4 LUFS`）；
  - 30 秒试听样片已上传 `GDrive/Repo/Tales/03_books_pipeline/M1_xiyouji_ch001_30s_preview.mp3`；
  - 自动化验证：`pwsh ./scripts/verify.ps1` **8/8 PASS**。

## 硬件与工具链基线
- **开发/极限压测机（本机）**：NVIDIA GeForce RTX 2060（6GB VRAM，`sm_75`，自动 FP16）
- **整本量产机（另一台）**：NVIDIA GeForce RTX 4060（8GB VRAM，`sm_89`，自动 BF16）
- **Python 环境**：`.venv`（Python 3.12.14 + `torch 2.14.1+cu126` + `omnivoice 0.2.1` + `imageio-ffmpeg`）
- **Android 基线（M3–M4 复用 `KidTV` 验证栈）**：JDK 17、Android SDK `C:\Android\Sdk` (API 35)、Gradle 8.11.1、AGP 8.7.3、Kotlin 2.0.21

## 下一步（等负责人确认）
1. 负责人试听 30 秒样片（可选录制 5–8 秒 `ref_dad.wav` + `ref_dad.txt` 换真人音色复测）；
2. 启动 **M2**：`02_adapt_kids.py`（10 岁白话改编 + 导读）、扩充 `pronunciation.json`、`--engine kokoro` 英文原版支持、批量产出前 5 章完整书包。

## 有效文档路径
- 永久规则：`GEMINI.md` | 拍板决策：`docs/DESIGN_DECISIONS.md` | 冷历史台账：`docs/PROGRESS_LOG.md`
- 云端协议：`GDrive/Repo/Tales/00_PROTOCOL.md` (`1I6sFljJZ25QMpJxlrLjto2GM08hcJV-OJfRNJ8Ecp74`)
- 云端主方案：`GDrive/Repo/Tales/01_specs/Tales_v1_AGY实施方案书` (`1w8BDFJfYTaWbUgJtyFJWXL-T_W2kCpjdXSYNneB_5jI`)
- M1 交付汇报：`GDrive/Repo/Tales/02_handoffs/M1_handoff.md`
