# Tales · 负责人已拍板的设计决策（DESIGN_DECISIONS.md）

> 记录已由负责人确认的产品口径、硬件基线与技术约定。未经负责人确认不得擅自更改。

## 1. 仓库与双端协作口径（2026-11-28 拍板）
- **本地主仓库**：统一使用 `C:\Data\Repo\Tales`（替代方案书示例路径 `C:\Data\Tales`，会在 `M1_handoff.md` 中向 Gemini 同步备案）。
- **云端交互目录**：`C:\Data\Gemini\GDrive-Ultra\我的云端硬盘\Repo\Tales`。
  - 读取 Gemini 编写的 `.gdoc`（`00_PROTOCOL`、`01_specs/`）一律通过 `gdocs` / `gdrive` 插件 CLI；
  - AGY 回传交接报告、截图与 30 秒试听样片一律直接写入标准 `.md` / `.png` / `.mp3` 到本地同步目录。

## 2. 双机显卡硬件策略（2026-11-28 拍板）
- **开发与联调机（本机）**：NVIDIA GeForce RTX 2060（6GB VRAM，`sm_75`）。M0–M4 全部在本机完成，同时做 6GB 极限防 OOM 压测。
- **整本批量生产机**：NVIDIA GeForce RTX 4060（8GB VRAM，`sm_89`）。后续整本（如 100 回）批量合成直接拉取同一仓库运行。
- **代码精度自适应**：按 CUDA Compute Capability 自动选择（`>= 8.0` 默认 `bfloat16`，`< 8.0` 默认 `float16`），支持 CLI `--dtype` 手动覆盖。

## 3. M1 首发书目与参考音色口径（2026-11-28 拍板）
- **首发测试书目**：公版《西游记》第 1 回（M1 跑通后再扩前 5 回及其他书目）。
- **参考音色测试过渡**：家长真人 5–8 秒音频尚未录制；M1 先使用内置自动生成的 6 秒干净中文测试参考音跑通 OmniVoice 零样本克隆全链路与 6GB 显存实测，待家长放入 `pipeline/voices/ref_dad.wav` + `ref_dad.txt` 后一键切换生成正式 30 秒试听样片。

## 4. M2 升级口径与零外部 API 原则（2026-11-29 拍板）
- **主力 TTS 引擎切换为 Qwen3-TTS（Apache 2.0）**：保留 M1 的 OmniVoice（`.venv`）作为可选备用，为 Qwen3-TTS 建立独立隔离环境 `.venv_qwen3`（因 `qwen-tts 0.1.1` 锁定 `transformers==4.57.3`，避免与 OmniVoice 的 `transformers==5.24.1` 冲突）。
- **不接入任何外部大模型 API**：所有儿童适龄剧本改编工作全部由 **Gemini 或 AGY 直接完成**，不写外部 API 调用、不配外部 Key；先完成 5 角色试音选角并锁进 `cast.json`、跑通第 1 回黄金样板完整版，再定第 2–5 回的剧本改写工作方式。
- **国内镜像下载**：PyPI 走清华源 `https://pypi.tuna.tsinghua.edu.cn/simple/`，Hugging Face 走 `HF_ENDPOINT=https://hf-mirror.com`。
