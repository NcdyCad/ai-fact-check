# AI Fact Check（原名：影片轉文字）

[English](README.md)

把 YouTube／Facebook／X／IG／TikTok 等影片、社群貼文、新聞網頁、截圖或一段文字轉成文字，
再交給 AI（Claude、ChatGPT、Gemini……）做事實查核。Android App，介面有 12 種語言。

- **下載：** APK 放在 GitHub 的 [Releases](../../releases)（64 位元、Android 7.0 以上）。
- **使用說明：** [繁體中文](成品/使用說明.txt) · [English](成品/User-Guide.txt)
- **目前版本：** 1.0.0，第一個正式版。
- **原名「影片轉文字」**（2.x 版）。套件名稱維持 `tw.v2t.app`，`versionCode` 也繼續往上加，
  所以 1.0 可以直接覆蓋安裝舊版，設定都會保留。

## 功能

- 影片：先找字幕；沒有字幕就聽寫（雲端 Whisper，或手機本地的 SenseVoice／Omnilingual ASR）
- 網頁與 FB 公開貼文：抓內文、作者、日期、圖片；遇到擋機器人或要登入時只給網址
- X 貼文：透過 FxTwitter（開源服務）讀全文、圖片、引用貼文與社群筆記；也可改用 X 官方 oEmbed
- 影片畫面（選用，預設關）：在手機上自動挑出圖表、數據資訊框、字卡的畫面，附上影片時間與當時旁白一起交給 AI；不需要 API。
  內建 Google ML Kit 中文／英文文字辨識（離線）：先讀出畫面上的字再挑，字也附給 AI。
  實測（每支挑 4 張）：拿來調的 14 支影片該挑的挑到 91%、挑錯 16%；另外 7 支新影片挑到 77%、挑錯 12%。
  點縮圖在 App 裡全螢幕看（兩指放大、左右滑換張）
- 分享給 AI App：依各家一則訊息的圖片上限送圖（Claude 20、其他 10）；Gemini 收圖會丟掉文字，
  改成提醒使用者貼上剪貼簿裡的完整內容
- 問 AI：開啟 AI App，或用自己的 API Key 直接在 App 裡回答
- 第一次開 App 的介紹（4 頁，可略過）：選語言、App 能做什麼、怎麼用、選 AI App 和要不要下載聽寫模型；
  要先確認「AI 可能會出錯」；設定裡可再看一次
- 選用：Google Fact Check Tools API，先搜尋查核機構已發表的報告一起交給 AI
- 提示詞可自訂；可在回答最後附上一段社群回覆（語氣可選）

## 隱私

App 沒有自己的伺服器，不收集任何資料。內容只會送給使用者選用的服務（AI App 或 API、雲端聽寫、FxTwitter、
Google 事實查核），API Key 只存在手機裡。Google ML Kit 文字辨識會把使用統計（不含畫面和文字）傳給 Google。
詳見 [隱私權政策](docs/PRIVACY.zh-TW.md)。

## 授權

AI Fact Check 是自由軟體，以 **GNU GPL v3.0（或更新版本）** 授權（[LICENSE](LICENSE)，授權條文只有英文版）。
因為內建的 youtubedl-android 和 FFmpeg 是 GPL，App 也必須用 GPL。

- 可以自由使用、修改、分享；但分享 App（不論有沒有改過）時，要一起提供原始碼，並維持同樣的授權。
- repo 目前是私人的。**把 APK 給別人之前，要先公開 repo，或把原始碼一起給對方。**
- 用到的開源元件、模型和各自的授權：[docs/THIRD_PARTY_NOTICES.zh-TW.md](docs/THIRD_PARTY_NOTICES.zh-TW.md)。
  App 裡也有同樣的清單和授權全文：⚙ 設定 →「ℹ️ 關於」。
- AI Fact Check 和 Google、X、Meta、阿里巴巴或任何 AI 服務商都沒有合作關係。

## 專案結構

```
android/               Android App（Kotlin）
  app/src/main/        程式碼與資源
    assets/licenses.txt  「關於」裡顯示的開源聲明和授權全文
  app/src/test/        單元測試（含調「影片畫面」準確度用的 FrameEvalTest）
  app/src/androidTest/ FrameDump：在手機上傾印取樣畫面和辨識結果，調準確度用
  app/libs/            sherpa-onnx（本地語音辨識，Apache-2.0）
  i18n/                12 種語言的字串；改完執行 gen.py 產生 res/values-*/strings.xml
  gradlew              Gradle Wrapper
docs/                  維護清單、隱私權政策、開源元件與授權（中英兩版）
成品/                  使用說明（使用說明.txt 中文、User-Guide.txt 英文）；APK 也放這裡，但不進 git
LICENSE                GNU GPL v3
```

## 建置

需要 JDK 17、Android SDK（compileSdk 36）。Gradle 8.13 由 Gradle Wrapper 自動下載。

1. 簽章：把 `android/keystore.properties.example` 複製成 `android/keystore.properties`，填入自己的 keystore 資料
   （沒有這個檔也能建置，只是 release APK 不會簽章）。
2. 字串：改了 `android/i18n/*.txt` 之後執行 `python android/i18n/gen.py`。
3. 建置與測試：

   ```
   cd android
   ./gradlew testReleaseUnitTest assembleRelease
   ```

   （Windows 上是 `gradlew testReleaseUnitTest assembleRelease`。）

   輸出在 `android/app/build/outputs/apk/release/`（arm64-v8a 給手機；x86_64 給模擬器測試）。

> 專案路徑有中文時，部分工具會出錯；Windows 上可以先 `subst V: <專案資料夾>` 再到 `V:\android` 建置。

維護資訊（模型下載網址、預設模型、第三方服務、簽章金鑰、發版步驟）請看 [docs/MAINTENANCE.zh-TW.md](docs/MAINTENANCE.zh-TW.md)。
