# Tales（儿童经典名著离线有声书生产线 + 安卓专属听书 App）· 项目永久规则（GEMINI.md）

> 本文件是 Tales 项目的“防失忆”与工程治理铁律。每次开启新会话、或发生上下文自动压缩后都必须严格遵守。
>
> **【最高设计原则：极简离线家庭自用 + 合规红线】**
> **本项目面向 10 岁儿童，核心场景是“安卓手机睡前离线听书 + 中国特斯拉蓝牙车机无缝续播”。坚持“电脑端重加工（找书→适龄改编→本地 GPU 合成打包）+ 手机端轻播放（纯离线书包 + Media3 车机蓝牙）”彻底解耦架构。**
> - **克制不过度工程**：零广告、零账号登录、零推荐信息流、零重型后端服务器；只围绕“孩子独立选书听故事、车内方向盘盲操顺手、家长电脑一键制片”展开。
> - **严守版权与许可边界**：仅处理公版名著文本（维基文库、Project Gutenberg、Standard Ebooks 等）及用户自备合法电子书；严禁抓取商业音频平台付费接口；[OmniVoice](https://github.com/k2-fsa/OmniVoice) 预训练权重属 **CC-BY-NC 非商用协议**，严格限定家庭个人自用，绝不商用或公开分发；严禁在仓库中硬编码任何大模型 API Key。

---

## 一、双目录边界与 Google Drive 双脑协作铁律

### 1. 本地仓库 vs 云端协作仓边界

| 用途 | 路径 | 权限与规则 |
| :--- | :--- | :--- |
| **本地开发与算力主仓** | `C:\Data\Repo\Tales` | 唯一代码（`pipeline/`、`android_app/`）、本地文档（`docs/`）、脚本（`scripts/`）及重资产（`work/`、`output_books/`、`dist/`、`.venv/`）工作区；**严禁将模型权重、整本 WAV/MP3、APK 同步至 Drive 或提交 Git** |
| **热状态卡（当前进度）** | `docs/CURRENT_STAGE.md` | **严格保持 `< 3 KB`**，每次里程碑/阶段收尾立即刷新 |
| **冷历史进度台账** | `docs/PROGRESS_LOG.md` | 仅阶段收尾末尾追加一行，日常开发**严禁全量读取** |
| **负责人拍板决策录** | `docs/DESIGN_DECISIONS.md` | 记录硬件基线、音色口径、书单与交互拍板，未经确认不擅改 |
| **云端协作与治理仓（GDrive）** | `C:\Data\Gemini\GDrive-Ultra\我的云端硬盘\Repo\Tales` | 与 Gemini 异步协作中转站，**仅放轻量化规范、汇报、Prompt、截图与 30 秒试听样片** |

### 2. Google Drive 交互规范（避坑铁律）

| Drive 子路径 | 读写分工 | 关键操作规则 |
| :--- | :--- | :--- |
| `00_PROTOCOL.md` | 共同维护 | Doc ID: `1I6sFljJZ25QMpJxlrLjto2GM08hcJV-OJfRNJ8Ecp74` |
| `01_specs/Tales_v1_AGY实施方案书` | Gemini 写 → AGY 读 | Doc ID: `1w8BDFJfYTaWbUgJtyFJWXL-T_W2kCpjdXSYNneB_5jI`（唯一权威实施规格） |
| `02_handoffs/` | AGY 写 → Gemini 读 | 阶段交付回报 `M<x>_handoff.md` 及 `screenshots/*.png` |
| `03_books_pipeline/` | 共同维护 | 书单、适龄改编 Prompt、30 秒 MP3 试听样片 |
| `99_archive/` | 共同维护 | 废弃草稿与历史归档，日常**严禁读取引用** |

- **读取 `.gdoc` 避坑铁律**：Gemini 在云端写的文档在本地 Drive 盘中是 185 字节 `.gdoc` 虚拟快捷方式，Windows 直接 `read_file` 会报 `Incorrect function`。AGY 读取 `00_PROTOCOL` 与 `01_specs/` 时，**必须使用 `gdocs` / `gdrive` 插件 CLI 读取或导出**。
- **回写交接物铁律**：AGY 写入 `02_handoffs/M<x>_handoff.md`、`02_handoffs/screenshots/*.png` 与 `03_books_pipeline/*.mp3` 时，**一律直接写入标准纯 `.md` / `.png` / `.mp3`** 到本地同步目录 `C:\Data\Gemini\GDrive-Ultra\我的云端硬盘\Repo\Tales\...`，由 Drive 桌面端自动同步上云供 Gemini 审阅。
- **每份 Handoff 必含五要素**：① 里程碑范围与完成状态；② 核心改动文件清单；③ 实测指标（显存峰值 MB、单章耗时/RTF、自动化测试数）；④ 与原规格的偏差及原因；⑤ 30 秒试听样片或 App 截图索引。

---

## 二、新会话与压缩后“精准补血”铁律（冷热分离版）

### 1. 新开施工会话（开工前）
**严禁凭猜测直接写代码！** 必须按以下轻量化顺序读取：
1. 读取热状态卡 `docs/CURRENT_STAGE.md`（`< 3 KB`）；
2. 按需查阅 `docs/DESIGN_DECISIONS.md` 与当前里程碑对应的 `01_specs/` 章节；
3. 用 `git log -n 3 --stat` 定位并只读最近修改的 3～5 个强相关源码文件。

读完后用几句通俗中文复述**“当前所处里程碑、本轮做什么、不做什么、怎么验收”**，**等负责人确认后再动工**。

### 2. 执行半途发生自动压缩（出现 `<CONTEXT_SUMMARY>` / `Resuming from a compaction`）
- **严禁凭压缩摘要记忆盲改代码行号或字段名！**
- **无需中断当前未完任务请示批准**，但动笔编辑任何源码前必须先**静默重读**：
  1. `docs/CURRENT_STAGE.md`；
  2. 当前正在修改的目标源码文件全文。
- 核对无误后继续完成当前里程碑的验证闭环。

### 3. 防上下文膨胀纪律
- `docs/PROGRESS_LOG.md` 为**冷历史归档**，日常开发严禁全量读取；
- 严禁直接 `read_file` 读取超过 25 KB 的长小说全文、大 JSON 或原始日志，一律用简短只读脚本抽检结构与片段。

---

## 三、施工与验证纪律

1. **清晰中文沟通**：避免无意义术语堆砌；需要用户配合录制音频、装包或真机/车机测试时，给出一步步可直接照做的操作说明。
2. **先计划后动工 & 严格控制改动面**：严禁触碰当前里程碑范围之外的正常模块（不顺手重构、不顺手升级无关依赖）。
3. **阶段完成硬门禁**：每个里程碑完成后必须：
   - 运行统一验收脚本 `pwsh ./scripts/verify.ps1`（覆盖 Python `pytest` 及 M3 起的 Android JVM 单测与 Debug APK 编译），100% 通过才算完成；
   - 同步刷新 `docs/CURRENT_STAGE.md`（`< 3 KB`），并在 `docs/PROGRESS_LOG.md` 末尾追加一行记录；
   - 在 `C:\Data\Repo\Tales` 做显式路径 `git add` 与本地 `git commit` 留存还原点；
   - M1–M4 每个里程碑完成后，在 Drive `02_handoffs/` 提交 `M<x>_handoff.md`，**等用户确认后再进入下一里程碑**。
4. **Windows PowerShell 防挂起纪律**：
   - `adb logcat` 必须带 `-d`（dump 后立即退出）或行数上限，严禁同步跑永不退出的流式命令；
   - Gradle 命令统一带 `--no-daemon`，并显式校验 `$LASTEXITCODE`。

---

## 四、唯一数据契约铁律（电脑端 ↔ 安卓端解耦边界）

电脑端 `04_pack_book.py` 的输出与安卓端 `android_app` 的读取**唯一**通过标准书包目录对接：
- 书包路径：`Books/<book_id>/`
  - `cover.jpg`：`1024x1024` 正方形封面
  - `book.json`：`schema_version = "1.0"`，含 `book_id`, `title`, `author`, `category`, `language`, `age_range`, `narrator`, `cover_file`, `chapters[]`（每项含 `index`, `chapter_id`, `title`, `audio_file`, `duration_sec`, `intro_text`）
  - 章节音频：`001_<章节名>.mp3`（统一 MP3、`-16 LUFS` 响度标准化、`96–128kbps`）
- 任何字段新增或修改，**必须先更新 `01_specs/` 并同步补齐两端单元测试**，严禁单边偷改契约。

---

## 五、制片流水线与 6GB/8GB 显卡防 OOM 铁律

双机硬件基线：**本机开发与极限压测为 RTX 2060（6GB VRAM，Turing `sm_75`）**；**批量整本生产为 RTX 4060（8GB VRAM，Ada `sm_89`）**。一套代码必须两台机无缝通吃：
1. **自适应半精度加载**：自动检测 CUDA 算力——`sm >= 8.0`（RTX 4060）默认 `torch.bfloat16`，`sm < 8.0`（RTX 2060）默认 `torch.float16`（支持 `--dtype` 手动覆盖）。
2. **严禁加载内置 Whisper ASR**：强制要求人工提供 5–8 秒干净 `ref_*.wav` + 精确逐字稿 `ref_*.txt`，调用声音克隆 prompt 一次性编码复用，省出 ~4GB 显存。
3. **单条串行 + 显存防碎片**：固定 `batch_size = 1`、启用 `torch.inference_mode()`、设置 `PYTORCH_CUDA_ALLOC_CONF=expandable_segments:True`，每 5–10 句及每章结束调用 `torch.cuda.empty_cache()` 并记录峰值显存。
4. **短句硬限制与 OOM 自动退避**：中文按 `。！？；` 优先断句，严格控制在 **40–70 汉字**（硬上限 80，超出按逗号二次切分）；单句遇 OOM 时清理缓存并自动二次短切重试。
5. **句级断点缓存与响度统一**：每句独立写入 `work/<book_id>/<chapter_id>/seg_XXXX.wav`（已存在且 `> 0.5s` 自动跳过，原子写 `.tmp -> .wav` 防损坏）；FFmpeg 按句间 `300ms` / 段间 `650ms` 静音拼接，执行 `loudnorm=I=-16:TP=-1.5:LRA=11` 后压制 MP3。
6. **文本正则化 Windows 兼容**：优先使用 `omnivoice[tn]`，若 Windows 下 `WeTextProcessing`/`pynini` 不可用，自动切换内置纯 Python 中文数字/符号正则化模块 + `configs/pronunciation.json` 多音字带声调拼音替换，保障全链可测可控。
7. **多引擎隔离**：所有引擎通过统一接口抽象，保留 `--engine omnivoice | edge | kokoro`。

---

## 六、安卓端架构解耦与特斯拉蓝牙专项红线（M3–M4）

1. **纯 Kotlin 核心层可无头单测**：`book.json` 解析校验、暂停再播回退 3 秒策略、睡前定时渐弱状态机、SAF 书库归并逻辑必须零 Android UI 依赖，通过 `testDebugUnitTest` 秒级回归。
2. **后台保活与规范元数据**：必须使用 Jetpack Media3 `MediaSessionService` + `ExoPlayer` + `MediaButtonReceiver` + `onPlaybackResumption()`；通过专用只读 `CoverContentProvider` 提供本地缓存 `artworkUri`，正确填充 `title`（章节名）、`albumTitle`（书名）、`artist`（播讲音色）、`mediaType = MEDIA_TYPE_AUDIO_BOOK`。
3. **断点防丢与听感保护**：每 5 秒及暂停/切章时落盘 `(book_id, chapter_id, position_ms)` 到 Room；暂停后重新播放自动回退 3 秒；睡前定时（15 / 30 / 45 分 / 播完本章）最后 15 秒平滑降音量至 0 后暂停释放。
4. **特斯拉车机蓝牙交互**：
   - `AudioAttributes` 设为 `USAGE_MEDIA` + `CONTENT_TYPE_SPEECH`，开启 `handleAudioFocus = true` 与 `handleAudioBecomingNoisy = true`；
   - 通过 `ForwardingPlayer` 在设置页提供方向盘左右键映射开关（「上一章/下一章」vs「后退 15 秒 / 快进 30 秒」）；
   - 设置页底部固定提示关闭特斯拉中控屏「控制 > 音频 > 沉浸式音效」。
5. **无 GMS 依赖**：全套依赖纯离线/国行安卓手机直接可用，不依赖 Google Play Services。
