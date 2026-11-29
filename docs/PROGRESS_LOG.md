# Tales · 历史进度台账（PROGRESS_LOG.md · 冷归档）

> **冷归档纪律**：日常开发严禁全量读取本文件；仅在每个里程碑或小阶段收尾时于末尾追加一行。

| 日期 | 阶段 | 完成内容 | 验证结果 | Git Commit | 下一步 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 2026-11-28 | Plan | 调研兄弟仓库 `GEMINI.md` 与 Drive 协作范式，读取云端 `00_PROTOCOL` 与 `Tales_v1_AGY实施方案书`，摸底本机硬件与工具链，方案获批 | 方案文档获负责人批准 | — | 执行 M0 仓库初始化与 M1 制片流水线 MVP |
| 2026-11-28 | M0+M1 | 完成仓库治理初始化（`GEMINI.md`/`docs/`/`verify.ps1`）、Python 3.12 CUDA+OmniVoice 环境、完整 M1 流水线脚本与 8 项单测；本机 RTX 2060 6GB 零 OOM 合成《西游记》第 1 回 140 句（峰值 2,286 MB，成片 22m22s，-17.4 LUFS），提交 `M1_handoff.md` 与 30s 样片 | `verify.ps1` 8/8 PASS；`validate_book_dir` 0 错误 | eea8abd | 等待负责人试听验收后启动 M2 |
| 2026-11-29 | M2-A | 建独立 `.venv_qwen3`（清华源 `qwen-tts 0.1.1`），实测 `hf-mirror.com` 308 跳转改走阿里魔搭 `modelscope.cn` 国内直连拉取 `Qwen3-TTS-12Hz-1.7B-VoiceDesign`；RTX 2060 6GB 零 OOM（峰值 4,522 MB）生成 5 角色 12 条试音包上传 `03_books_pipeline/voice_auditions/` | `verify.ps1` 8/8 PASS；12/12 试音 MP3 与无损 WAV 齐全无异常 | 8a623a7 | 等负责人听选锁入 `cast.json` 后跑第 1 回完整版 |
| 2026-11-29 | M2-B | 锁定 5 角色 `cast.json`（旁白B/悟空A/玉帝B/菩提B/配角A），实现多角色解析器、`Qwen3MultiSpeakerEngine`（魔搭 `0.6B-Base` + 原生 `bfloat16` 根治 Turing FP16 溢出）与 300/420/650ms 打包；RTX 2060 6GB 零 OOM 产出《西游记》第 1 回多角色完整版（10m59s, -16.6 LUFS, 峰值 3,432 MB）与 61s 三角色样片，提交 `M2_ch001_handoff.md` | `verify.ps1` 12/12 PASS；`validate_book_dir` 0 错误 | 7b9ad44 | 等负责人试听第 1 回后定第 2–5 回剧本改写方式 |
| 2026-11-29 | M2-AB | 严格盲写完成《西游记》第 2 回儿童改编对比稿 `03_books_pipeline/xiyouji_ch002_agy_draft.md`（1,958 汉字，71 句，≤59 字，0 角色越界） | `script_parser.py` 门禁 0 错误 | — | 与 Gemini 稿件 A/B 对比 |
| 2026-11-30 | M3 | 搭建零 GMS 原生安卓工程 `android_app/`（Kotlin+Compose+Media3+Room+SAF），实现纯 Kotlin 核心层、SAF 扫书、封面缓存、大海报书架/详情/播放/设置四屏、5 秒落盘、3 秒回退与 15 秒渐弱睡前定时，导出 `dist/Tales-debug.apk`（19.32 MB）并提交 `M3_handoff.md` | `verify.ps1` 全绿（Python 12/12 + Android JVM 6/6 + Debug APK 0 警告） | ccfce1f | 真机装包验收后进 M4 特斯拉车机联调与正式签名发布 |
| 2026-11-30 | M3.5/M4 | 精修并合成《西游记》第 2 回（77 句零 OOM, 9m10s, -16.4 LUFS），升级 `04_pack_book.py --zip-out` 导出双集 `xiyouji_ch001_002.zip`（18.53 MB）上传 Drive；安卓 v1.0.0 新增防 Zip Slip `.zip` 一键导入与 GitHub Releases 自动更新；配置固定签名 `tales-release.jks` 与 `release_android.yml` 自动发版，产出 `dist/Tales-release.apk`（13.65 MB）并提交 `M4_ready_handoff.md` | `verify.ps1` & `-Release` 全绿（Python 12/12 + Android JVM 8/8 + 0 警告） | 待补 commit (`v1.0.0`) | 建仓填 4 Secrets 推送 `v1.0.0` 并真机+特斯拉终验 |
