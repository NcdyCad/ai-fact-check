# 開源元件與授權

[English](THIRD_PARTY_NOTICES.md)

最後整理：2026-12-15（1.0）

AI Fact Check 本身以 **GNU GPL-3.0（或更新版本）** 授權，全文見 [LICENSE](../LICENSE)。
App 裡也看得到：⚙ 設定 →「ℹ️ 關於」，內容來自 `android/app/src/main/assets/licenses.txt`（英文，含各授權全文）。

## 授權對我們的要求（重點）

| 來源 | 要求 | 我們怎麼做 |
|---|---|---|
| youtubedl-android（GPL-3.0）、FFmpeg（含 x264 等，GPL）、readline、gdbm（GPL-3.0） | 把 App 給別人時：整個 App 要用 GPL-3.0 相容的授權；要讓拿到 App 的人拿得到完整原始碼；附上授權全文；不能另外加限制 | App 用 GPL-3.0；`LICENSE` 和 App 裡的「關於」都有全文。**repo 目前是私人的：把 APK 給別人之前，要先公開 repo，或把原始碼一起給對方** |
| Apache-2.0（sherpa-onnx、AndroidX、Material、Kotlin、OpenCC、Jackson、Apache Commons 等） | 附上授權全文；保留著作權和 NOTICE 聲明 | App 裡的「關於」有全文和 Apache Commons 的 NOTICE；`assets/opencc/LICENSE` 是 OpenCC 自己的授權 |
| MIT（ONNX Runtime、QuickJS） | 保留著作權聲明和授權全文 | App 裡的「關於」 |
| PSF 授權（Python） | 保留 PSF 的著作權和授權聲明 | App 裡的「關於」 |
| SenseVoice 模型（FunASR 模型開源協議 v1.1） | 使用、分享時要**註明出處和作者**，並**保留模型名稱**；不得無端詆毀；違反時授權自動終止 | App 的「關於」和使用說明都註明「SenseVoice（阿里巴巴通義實驗室 FunAudioLLM）」和網址；設定裡的模型名稱照原樣顯示 |
| Omnilingual ASR 模型（Apache-2.0） | 保留授權聲明 | 「關於」 |
| Google ML Kit（ML Kit 服務條款、Google API 服務條款） | 不得逆向工程（模型也算）；ML Kit 會把使用統計傳給 Google，要依法告知使用者；不得暗示 Google 合作或背書 | [隱私權政策](PRIVACY.zh-TW.md) 和 App 的「關於」都有寫；說明文件註明和 Google 無關 |
| Google Fact Check Tools API（Google API 服務條款） | App 要有隱私權政策；Key 不能寫死在開源程式裡；不能永久保存查到的內容；不得刪改來源標示 | 有 [隱私權政策](PRIVACY.zh-TW.md)；Key 由使用者自己填、只存在手機裡；查到的報告只跟著這一筆結果，不另外存，並保留出處 |
| FxTwitter（第三方服務，程式為 MIT） | 只是呼叫它的公開 API，沒有授權義務 | — |
| yt-dlp（Unlicense） | 沒有要求（等同公眾領域） | — |

其他注意：

- **改用別的版本或加新元件時**：先查它的授權，再更新這份文件、英文版和 `assets/licenses.txt`。
- **GPL 的原始碼**：youtubedl-android 內建的程式（yt-dlp、Python、FFmpeg 和 Termux 編譯的函式庫）我們沒有修改。
  它們的原始碼在 [youtubedl-android](https://github.com/JunkFood02/youtubedl-android) 和 [termux-packages](https://github.com/termux/termux-packages)，「關於」裡有寫。
- 兩個聽寫模型不在 APK 裡，是使用者在 App 裡按下載時，才從 Hugging Face 下載 k2-fsa 轉好的 ONNX 版本。

## App 內含的元件

| 元件 | 版本 | 授權 | 用途 | 網址 |
|---|---|---|---|---|
| youtubedl-android（library、ffmpeg、common） | 0.18.1 | GPL-3.0 | 下載影片、字幕、聲音 | https://github.com/JunkFood02/youtubedl-android |
| └ yt-dlp | 內建版本，每 3 天自動更新 | Unlicense | 讀影片網站 | https://github.com/yt-dlp/yt-dlp |
| └ Python | 3.12 | PSF-2.0 | 執行 yt-dlp | https://www.python.org |
| └ FFmpeg | 7.1（含 x264、x265、Xvid） | GPL | 轉檔、抽影片畫面 | https://ffmpeg.org |
| └ QuickJS | — | MIT | yt-dlp 需要的 JavaScript | https://bellard.org/quickjs/ |
| └ Termux 編譯的函式庫（OpenSSL、SQLite、zlib、libffi、ncurses、readline、gdbm、libvpx、dav1d、opus、LAME 等） | — | 各自的授權（Apache-2.0、MIT、BSD、GPL、LGPL 等） | Python、FFmpeg 用 | https://github.com/termux/termux-packages |
| sherpa-onnx | 2.0.4 | Apache-2.0 | 手機本地語音辨識 | https://github.com/k2-fsa/sherpa-onnx |
| └ ONNX Runtime（靜態連結） | — | MIT | 執行模型 | https://github.com/microsoft/onnxruntime |
| Google ML Kit 文字辨識（中文） | 16.0.1 | ML Kit 服務條款（非開源） | 讀影片畫面上的字 | https://developers.google.com/ml-kit/terms |
| └ Google Play 服務、Firebase 支援函式庫 | — | Android SDK 授權／Apache-2.0 | ML Kit 需要 | — |
| AndroidX（AppCompat、Activity、Fragment、Preference 等） | 1.7.1 等 | Apache-2.0 | 介面 | https://developer.android.com/jetpack/androidx |
| Material Components for Android | 1.13.0 | Apache-2.0 | 介面 | https://github.com/material-components/material-components-android |
| Kotlin 標準函式庫、kotlinx.coroutines | 2.1.21、1.7.3 | Apache-2.0 | 程式語言 | https://kotlinlang.org |
| Jackson（core、databind、annotations） | 2.11.1 | Apache-2.0 | youtubedl-android 用 | https://github.com/FasterXML/jackson |
| Apache Commons IO、Commons Compress | 2.5、1.12 | Apache-2.0 | youtubedl-android 用 | https://commons.apache.org |
| OpenCC 字典（STCharacters、STPhrases、TWVariants） | — | Apache-2.0 | 簡體轉台灣繁體 | https://github.com/BYVoid/OpenCC |
| javax.inject、JetBrains annotations、JSpecify、Guava ListenableFuture、Error Prone annotations | — | Apache-2.0 | 其他函式庫用 | — |

## 在 App 裡下載的模型（不在 APK 裡）

| 模型 | 作者 | 授權 | 下載位置（k2-fsa 轉成 ONNX int8） |
|---|---|---|---|
| SenseVoice Small（SenseVoice-Small） | 阿里巴巴通義實驗室（FunAudioLLM） | [FunASR 模型開源協議 v1.1](https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE) | https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17 |
| Omnilingual ASR 300M（CTC） | Meta | Apache-2.0 | https://huggingface.co/csukuangfj/sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-int8-2025-11-12 |

SenseVoice 官方說明：只要遵守模型協議就可以商用；第 3 條是免責聲明，不是禁止商用；第 2.2 條（註明出處和作者、保留模型名稱）一定要做到。

## 用到的線上服務（用到那個功能時才會連）

| 服務 | 條款 |
|---|---|
| FxTwitter（api.fxtwitter.com，程式 [FxEmbed](https://github.com/FxEmbed/FxEmbed) 為 MIT） | 第三方開源服務 |
| X 官方 oEmbed（publish.x.com） | X 的開發者條款 |
| Facebook 嵌入貼文頁（facebook.com/plugins/post.php） | Facebook 的條款 |
| Google Fact Check Tools API | [Google API 服務條款](https://developers.google.com/terms) |
| 使用者選的 AI App、AI API（Anthropic、OpenAI、Google、Groq、Perplexity、OpenRouter、xAI、DeepSeek 等）、雲端聽寫（Groq、OpenAI） | 各家自己的條款和隱私權政策；用的是使用者自己的帳號或 Key |

AI Fact Check 和 Google、X、Meta、阿里巴巴或任何 AI 服務商都沒有合作、贊助或背書關係。
