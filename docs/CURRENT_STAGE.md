# CURRENT_STAGE · Tales（热状态卡）

> **维护规则**：严格保持 `< 3 KB`，每次阶段切换或完成里程碑后立即刷新。

## 当前状态
- **当前里程碑**：`M3 安卓儿童听书 App 核心播放器 MVP 已完成构建并提交 M3_handoff.md`，**等待负责人真机装包实测验收**（同时第 2 回 A/B 盲写稿 `xiyouji_ch002_agy_draft.md` 已提交待对比）
- **最后更新**：2026-11-30
- **M3 交付基线**：
  - 工程路径：`android_app/`（AGP 8.7.3 + Kotlin 2.0.21 + Compose BOM 2024.12.01 + Media3 1.5.1 + Room 2.6.1 KSP + Coil 2.7.0，零 GMS 依赖）；
  - 核心功能：SAF `Books/` 离线扫描与封面缓存、`book.json` v1.0 契约校验、2 列大封面书架与底部 `MiniPlayerBar`、可展开章节背景导读、Media3 后台服务 + 5 秒断点落盘 + 暂停回退 3 秒、4 档睡前定时（最后 15 秒渐弱关机）、已预埋 M4 所需 `CoverContentProvider` / `onPlaybackResumption()` / 方向盘映射开关 / 特斯拉提示；
  - 构建产物：`dist/Tales-debug.apk`（`19.32 MB`），一键部署脚本 `scripts/deploy_android.ps1`；
  - 自动化验收：`pwsh ./scripts/verify.ps1` 全绿（Python **12/12** + Android JVM **6/6** + Debug APK 0 警告编译通过）。

## 制片线基线（M1–M2）
- 主力引擎：Qwen3-TTS（`.venv_qwen3`，魔搭 `modelscope.cn` 国内源，原生 `bfloat16`），已锁定 5 角色 `pipeline/voices/cast.json` 并产出《西游记》第 1 回完整版（10m59s）；
- 零外部大模型 API：第 2 回已完成独立盲写 `03_books_pipeline/xiyouji_ch002_agy_draft.md`（1,958 汉字，71 句）。

## 下一步（等负责人实测与拍板）
1. 手机安装 `dist/Tales-debug.apk` + 拷入 `output_books/Books/xiyouji` 做 M3 真机验收（并可顺手在特斯拉上初测蓝牙显示与按键）；
2. 根据真机与车机实测反馈进入 **M4（特斯拉蓝牙联调精修 + 正式签名 Release APK）**，并按 A/B 对比结果继续第 2–5 回剧本制片。

## 有效文档路径
- 永久规则：`GEMINI.md` | 拍板决策：`docs/DESIGN_DECISIONS.md` | 冷历史台账：`docs/PROGRESS_LOG.md`
- M3 交付汇报：`GDrive/Repo/Tales/02_handoffs/M3_handoff.md`
