# CURRENT_STAGE · Tales（热状态卡）

> **维护规则**：严格保持 `< 3 KB`，每次阶段切换或完成里程碑后立即刷新。

## 当前状态
- **当前里程碑**：`M2 Stage A 完成（Qwen3-TTS 环境 + 5 角色 12 条试音包已上传 Drive）`，**等待负责人听选拍板锁入 `pipeline/voices/cast.json`**，随后再跑第 1 回完整多角色版（第 2–5 回暂不动）
- **最后更新**：2026-11-29
- **M2 Stage A 实测基线**：
  - **国内镜像实测结论**：清华 PyPI（`pypi.tuna.tsinghua.edu.cn`）与阿里魔搭（`modelscope.cn`）100% 国内直连畅通（0 VPS 流量）；`hf-mirror.com` 当前对 `huggingface_hub` 的 `HEAD` 请求返回 `HTTP 308` 跳回官方源导致 `FileMetadataError`，因此 Qwen3-TTS 权重统一改走官方魔搭 `modelscope.cn`；
  - **独立隔离环境**：`.venv_qwen3`（Python 3.12 + `torch 2.14.1+cu126` + `qwen-tts 0.1.1` + `transformers 4.57.3` + `modelscope 1.40.3`），保留 `.venv`（OmniVoice）零冲突；
  - **RTX 2060 6GB 实测**：全量跑通 `Qwen/Qwen3-TTS-12Hz-1.7B-VoiceDesign`（`float16` + `sdpa`，0 OOM，峰值显存 **4,385.2 MB allocated / 4,522.0 MB reserved**）；
  - **试音候选包**：5 角色共 12 条 MP3（统一 `-16 LUFS`）+ `AUDITION_GUIDE.md` 已写入 `GDrive/Repo/Tales/03_books_pipeline/voice_auditions/`，对应无损 WAV/TXT 留存在 `work/voice_auditions/xiyouji/`。

## 已拍板红线（新增）
- **不接外部大模型 API**：所有剧本改编均由 Gemini 或 AGY 直接完成；跑完第 1 回完整版后再定第 2–5 回工作方式。

## 下一步（等负责人拍板）
1. 负责人听选 `03_books_pipeline/voice_auditions/` 中的 5 个角色（或提出重抽微调 / 替换家长真人旁白）；
2. 将选定无损锚点固化到 `pipeline/voices/xiyouji/` 并锁定 `pipeline/voices/cast.json`；
3. 从魔搭拉取 `Qwen/Qwen3-TTS-12Hz-0.6B-Base`，用 `xiyouji_ch001_kids_golden_sample.md` 跑通第 1 回完整多角色 MP3（含 300ms/420ms/650ms 停顿规则与 60 秒多角色试听样片）。

## 有效文档路径
- 永久规则：`GEMINI.md` | 拍板决策：`docs/DESIGN_DECISIONS.md` | 冷历史台账：`docs/PROGRESS_LOG.md`
- 云端主方案：`01_specs/Tales_v1_AGY实施方案书` (`1w8BDFJfYTaWbUgJtyFJWXL-T_W2kCpjdXSYNneB_5jI`)
- 黄金样板稿：`03_books_pipeline/xiyouji_ch001_kids_golden_sample.md` (`11C-auIbXSdX9NzzDzaakFftkvBOikFStyNJPS5YHY04`)
