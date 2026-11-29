# CURRENT_STAGE · Tales（热状态卡）

> **维护规则**：严格保持 `< 3 KB`，每次阶段切换或完成里程碑后立即刷新。

## 当前状态
- **当前里程碑**：`M2 第 1 回多角色完整版已完工并提交 M2_ch001_handoff.md`，**等待负责人听感验收并拍板第 2–5 回剧本改写方式（或直接进入 M3 安卓 App）**
- **最后更新**：2026-11-29
- **M2 Ch.1 实测基线（本机 RTX 2060 6GB）**：
  - 锁定 5 角色 `pipeline/voices/cast.json`：`narrator=B`、`wukong=A`、`yudi=B`、`puti=B`、`crowd=A`；
  - 模型：`Qwen/Qwen3-TTS-12Hz-0.6B-Base`（经魔搭 `modelscope.cn` 国内直连下载），原生 **`bfloat16`** + `sdpa`（避开 Turing `float16` 溢出坑）；
  - 全章 96/96 句 **0 OOM / 0 异常**，PyTorch 峰值显存 **3,248.9 MB alloc / 3,432.0 MB res**，耗时 32 分 11 秒（RTF 3.10）；
  - 成品：`output_books/Books/xiyouji/001_石猴出世，漂洋过海拜师父.mp3`（**10 分 59 秒**，`10.05 MB`，`-16.6 LUFS`，300/420/650ms 多角色停顿），`book.json` v1.0 0 错误；
  - 60 秒三角色样片（拜师赐名段 `narrator+puti+wukong`）：已上传 `GDrive/Repo/Tales/03_books_pipeline/M2_xiyouji_ch001_multirole_60s_preview.mp3`；
  - 自动化验收：`pwsh ./scripts/verify.ps1` **12 / 12 PASS**。

## 关键工程基线与红线
- **零外部大模型 API**：所有剧本改编由 Gemini / AGY 直接完成，不接外部 API；
- **模型下载国内源**：PyPI 走清华源，Qwen3-TTS 权重走阿里魔搭 `modelscope.cn`（`hf-mirror.com` 当前 308 跳转不可用）；
- **双环境隔离**：`.venv`（OmniVoice）与 `.venv_qwen3`（Qwen3-TTS `bfloat16`）；
- **双机自适应**：RTX 2060 6GB 自动 `0.6B-Base + bfloat16`，RTX 4060 8GB 自动 `1.7B-Base + bfloat16`。

## 下一步（等负责人确认）
1. 试听 60 秒三角色样片与完整第 1 回 MP3（可拷入手机/特斯拉车机先测真实听感）；
2. 确认后定夺：继续由 Gemini/AGY 改写并批量生成《西游记》第 2–5 回，或并行启动 **M3（安卓儿童听书 App 核心 MVP）**。

## 有效文档路径
- 永久规则：`GEMINI.md` | 拍板决策：`docs/DESIGN_DECISIONS.md` | 冷历史台账：`docs/PROGRESS_LOG.md`
- M2 第 1 回汇报：`GDrive/Repo/Tales/02_handoffs/M2_ch001_handoff.md`
