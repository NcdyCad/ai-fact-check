# AI 輔助查核

[English](README.md)

把 YouTube／Facebook／X／IG／TikTok 等影片、社群貼文、新聞網頁、截圖或一段文字轉成文字，
再交給 AI（Claude、ChatGPT、Gemini……）**協助你做事實查核**。Android App，介面有 12 種語言。

AI 會出錯，也可能編出不存在的來源。這個 App 是輔助工具：回答會標示 AI 有沒有真的上網查、有沒有來源，
重要的事請點開來源自己確認，不要只看結論。

- **下載：** GitHub 不提供 APK，請用原始碼自己建置（見下面的[建置](#建置)）。需要 64 位元、Android 7.0 以上的手機。
- **使用說明：** [繁體中文](docs/使用說明.txt) · [English](docs/User-Guide.txt)
- **目前版本：** 1.0.7（1.0.0 是第一個正式版）。每版改了什麼：[更新紀錄](CHANGELOG.zh-TW.md)。
- **名稱：** 1.0.2 起叫「AI 輔助查核」（英文 AI Fact-Check Assistant）；1.0～1.0.1 叫「AI Fact Check」；
  更早的 2.x 版叫「影片轉文字」。套件名稱一直是 `tw.v2t.app`，`versionCode` 也繼續往上加，
  所以新版可以直接覆蓋安裝舊版，設定都會保留。

## 功能

- 影片：先找字幕；沒有字幕就聽寫（雲端 Whisper，或手機本地的 SenseVoice／Omnilingual ASR）
- 網頁與 FB 公開貼文：抓內文、作者、日期、圖片；遇到擋機器人或要登入時只給網址
- X 貼文：透過 FxTwitter（開源服務）讀全文、圖片、引用貼文與社群筆記；也可改用 X 官方 oEmbed
- YouTube 社群貼文：直接讀貼文頁的全文、作者、圖片、投票選項和轉貼的原文（yt-dlp 不支援貼文）
- 影片畫面（選用，預設關）：在手機上自動挑出圖表、數據資訊框、字卡的畫面，附上影片時間與當時旁白一起交給 AI；不需要 API。
  內建 Google ML Kit 中文／英文文字辨識（離線）：先讀出畫面上的字再挑，字也附給 AI。
  實測（每支挑 4 張）：拿來調的 14 支影片該挑的挑到 91%、挑錯 16%；另外 7 支新影片挑到 77%、挑錯 12%。
  點縮圖在 App 裡全螢幕看（兩指放大、左右滑換張）
- 分享給 AI App：依各家一則訊息的圖片上限送圖（Claude 20、其他 10）；Gemini 收圖會丟掉文字，
  改成提醒使用者貼上剪貼簿裡的完整內容
- 問 AI：開啟 AI App，或用自己的 API Key 直接在 App 裡回答
- 回答的可信度標示（用 API 回答時）：依服務回傳的紀錄標出 AI 有沒有真的上網查、有沒有找到來源；
  沒有來源時顯示警告，複製社群回覆前會再確認；回答之後又加減了圖片，會標示「內容已改變」
- 來源核對（用 API 回答時）：AI 寫的網址會和實際搜尋到的網頁比對，比對不到的標「⚠️ 未核對」；
  AI 列的來源和搜尋來源合併成一份清單，依網站標上類型（查核、官方、學術、新聞、社群）
- 提示詞防護（用 API 回答時）：查核規則放在 system 欄位，要查的內容用隨機標記框起來，
  降低網頁或貼文裡夾帶的指令影響 AI 的機會（不能保證完全擋住）。
  **交給外部 AI App 時只能整段貼上，沒辦法分開規則和內容，這層防護不適用。**
- 第一次開 App 的介紹（4 頁，可略過）：選語言、App 能做什麼、怎麼用、選 AI App 和要不要下載聽寫模型；
  要先確認「AI 可能會出錯」；設定裡可再看一次
- 查核機構：提示詞請 AI 自己上網搜尋事實查核機構，在結論下面說明有沒有人查過這件事
- 判定：五種，各附一句定義：✅ 正確、⚠️ 部分正確、🟠 誤導、❌ 錯誤、❓ 證據不足；每條說法附自己的來源，提示詞會帶入今天的日期
- 提示詞可自訂；可在回答最後附上一段社群回覆（語氣可選）

## 隱私

App 沒有自己的伺服器，不收集任何資料。內容只會送給使用者選用的服務（AI App 或 API、雲端聽寫、FxTwitter），
API Key 只存在手機裡，用 Android Keystore 加密，不會被備份到雲端。帶 Key 的請求只走 HTTPS（唯一例外：自己架的服務可以在進階設定打開「允許區網 http://」，預設關閉，只限區網位址）。
Google ML Kit 文字辨識會把使用統計（不含畫面和文字）傳給 Google。
詳見 [隱私權政策](docs/PRIVACY.zh-TW.md)。

## 授權

AI 輔助查核是自由軟體，以 **GNU GPL v3.0（或更新版本）** 授權（[LICENSE](LICENSE)，授權條文只有英文版）。
因為內建的 youtubedl-android 和 FFmpeg 是 GPL，App 也必須用 GPL。

- 可以自由使用、修改、分享；但分享 App（不論有沒有改過）時，要一起提供原始碼，並維持同樣的授權。
- 原始碼公開在 GitHub；每個 Release 都有對應的 tag。
- 用到的開源元件、模型和各自的授權：[docs/THIRD_PARTY_NOTICES.zh-TW.md](docs/THIRD_PARTY_NOTICES.zh-TW.md)。
  App 裡也有同樣的清單和授權全文：⚙ 設定 →「ℹ️ 關於」。
- AI 輔助查核和 Google、X、Meta、阿里巴巴或任何 AI 服務商都沒有合作關係。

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
docs/                  使用說明（使用說明.txt、User-Guide.txt）、維護清單、隱私權政策、開源元件與授權（中英兩版）
LICENSE                GNU GPL v3
```

## 建置

需要 JDK 17、Android SDK（compileSdk 36）。Gradle 8.13 由 Gradle Wrapper 自動下載。

1. 簽章：把 `android/keystore.properties.example` 複製成 `android/keystore.properties`，填入自己的 keystore 資料
   （沒有這個檔也能建置，只是 release APK 不會簽章，手機裝不起來）。
   用自己的金鑰簽的 APK 不能覆蓋安裝別人金鑰簽的版本，要先移除舊的。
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
