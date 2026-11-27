# 家庭参考音色放置与录制指南（`pipeline/voices/`）

本目录用于存放家长 5–8 秒参考音频与对应逐字稿（音频文件已在 `.gitignore` 中排除，不会上传 Git 或 Google Drive）。

## 命名规范
- 爸爸音色：`ref_dad.wav` + `ref_dad.txt`
- 妈妈音色：`ref_mom.wav` + `ref_mom.txt`
- 测试样本（M1 自动生成，用于未录真人前的端到端验证）：`ref_test_sample.wav` + `ref_test_sample.txt`

## 5–8 秒参考音频录制要点（影响克隆自然度最关键）
1. **安静环境**：在关窗、无电视/风扇/空调低频底噪的房间录制，手机距嘴 15–20 cm，避免喷麦。
2. **自然讲故事语调**：用平时给孩子讲故事的温和、略带生动起伏的语气朗读 **15–25 个汉字**（约 5–8 秒），不要播音腔、不要念太快，也不要有长静音。
3. **参考示例文案**（可直接照念并存为 `ref_dad.txt`）：
   > 很久很久以前，东胜神洲有一座花果山，山顶上有一块吸收了天地灵气的仙石。
4. **音频格式**：推荐单声道 WAV（16kHz 或 24kHz）。如果手机录出来是 `.m4a` 或 `.mp3`，可用以下命令一键转标准 24kHz 单声道 WAV：
   ```powershell
   ffmpeg -i ref_dad.m4a -ac 1 -ar 24000 -c:a pcm_s16le pipeline/voices/ref_dad.wav
   ```
5. **逐字稿必须一字不差**：`ref_dad.txt` 用 UTF-8 保存，标点与实际读出的每个字完全一致（切勿多字少字），这样 `03_tts_omnivoice.py` 就能彻底关闭内置 Whisper ASR，节省约 4GB 显存。
