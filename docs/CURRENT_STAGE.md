# CURRENT_STAGE · Tales（热状态卡）

> **维护规则**：严格保持 `< 3 KB`，每次阶段切换或完成里程碑后立即刷新。

## 当前状态
- **当前里程碑**：`M3.5 / M4 收口开发全部完工并提交 M4_ready_handoff.md`，已打本地 `v1.0.0` 发版标签，**等待负责人创建 GitHub `char1986/Tales` 仓库、填入 4 个 Secrets 并推送发布 + 真机与特斯拉车机终验**
- **最后更新**：2026-11-30
- **本轮交付基线**：
  - **《西游记》第 1–2 回双集多角色书包**：已采纳并精修 AGY 盲写第 2 回（77 条单行 `≤51` 字），RTX 2060 6GB 零 OOM 合成第 2 回（9m10s, `-16.4 LUFS`, 峰值 3,550 MB）；打包双集 `output_books/Books/xiyouji/` 与单文件 **`xiyouji_ch001_002.zip`**（18.53 MB）并同步至 Drive `03_books_pipeline/book_zips/`；
  - **安卓 App v1.0.0 新增双功能**：① 书架/设置页「一键导入 `.zip` 书包」（防 Zip Slip + `book.json` 校验 + 按 `book_id` 增量合并保留进度）；② 设置页「GitHub Releases 应用内自动更新」（SemVer 比对 + 下载 + `FileProvider` 调起安装）；
  - **固定签名与自动发版**：本机生成固定 `tales-release.jks` + `keystore.properties`（严格 gitignore）；落地 `.github/workflows/release_android.yml`（4 Secrets：`ANDROID_KEYSTORE_BASE64` / `ANDROID_KEYSTORE_PASSWORD` / `ANDROID_KEY_ALIAS` / `ANDROID_KEY_PASSWORD`）；导出正式签名 `dist/Tales-release.apk`（`13.65 MB`）；
  - **全仓验收**：`pwsh ./scripts/verify.ps1` 与 `-Release` 全绿（Python **12/12** + Android JVM **8/8** + `lintVitalRelease` 0 警告）。

## 下一步（给负责人）
1. 在 GitHub 建 `char1986/Tales`（Public）并填入 4 个 Actions Secrets（运行 `pwsh ./scripts/export_keystore_secrets.ps1` 获取本地值），执行 `git push -u origin main --tags` 自动发布 `v1.0.0`；
2. 手机装 `Tales-release.apk`，从 Drive 下载 `xiyouji_ch001_002.zip` 一键导入，完成真机 + 特斯拉蓝牙车机终验。

## 有效文档路径
- 永久规则：`GEMINI.md` | 拍板决策：`docs/DESIGN_DECISIONS.md` | 冷历史台账：`docs/PROGRESS_LOG.md`
- M4 就绪汇报：`GDrive/Repo/Tales/02_handoffs/M4_ready_handoff.md`
