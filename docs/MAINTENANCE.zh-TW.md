# 維護清單

[English](MAINTENANCE.md)

之後可能要更新、或哪天突然壞掉時要先檢查的東西。
「在哪裡改」寫的是檔案和程式裡的名稱（行號會變，用搜尋找）。

最後整理：2026-12-16（1.0.2）

---

## 1. AI 服務（用自己的 API Key 直接在 App 裡回答）

在哪裡改：`android/app/src/main/java/tw/v2t/app/AiClient.kt` → `enum class Llm`

| 服務 | API 網址 | 預設模型 | 申請 Key 的網址 |
|---|---|---|---|
| Claude (Anthropic) | https://api.anthropic.com/v1 | `claude-opus-5-6` | https://console.anthropic.com/settings/keys |
| ChatGPT (OpenAI) | https://api.openai.com/v1 | `gpt-6.2-sol` | https://platform.openai.com/api-keys |
| Gemini (Google) | https://generativelanguage.googleapis.com/v1beta | `gemini-3.8-flash` | https://aistudio.google.com/apikey |
| Groq | https://api.groq.com/openai/v1 | `openai/gpt-oss-120b` | https://console.groq.com/keys |
| Perplexity | https://api.perplexity.ai | `sonar-pro` | https://www.perplexity.ai/account/api/keys |
| OpenRouter | https://openrouter.ai/api/v1 | `openrouter/auto` | https://openrouter.ai/keys |
| Grok (xAI) | https://api.x.ai/v1 | `grok-4.7` | https://console.x.ai |
| DeepSeek | https://api.deepseek.com | `deepseek-flash` | https://platform.deepseek.com/api_keys |

- **模型被停用時**（使用者看到「找不到模型」）：
  1. 把預設模型改成新的。
  2. 把舊模型名稱加進 `Llm.RETIRED`（每個服務一條規則，只比對那個服務的模型）。設定裡存的是舊名稱的使用者，會自動改用新的預設模型。
- 例子：Groq 的 `groq/compound` 在 2026/9/21 停用，已改成 `openai/gpt-oss-120b`。
- 2026-12-22 依各家公告整理過一次。接下來要留意：OpenAI `gpt-5.1` 2027/4/1 停用（還沒列入）。
- Grok、DeepSeek 和 OpenAI 一樣走 Responses API（chat/completions 不能上網查）；搜尋工具名稱不同，見 `responsesTools`。
- **Gemini 免費額度**：Gemini 3 以後的模型，免費方案不能用 Google 搜尋。`gemini()` 被拒絕時會依序改用
  `gemini-2.5-flash-lite`＋搜尋、原本的模型不搜尋（記成 `Search.NO_QUOTA`）。2.5-flash-lite 停用時，這一段要跟著改。
- 每個服務能不能上網查（`search`）、能不能看圖（`vision`）也寫在同一個地方。服務商改了要跟著改。
- 用 API 回答時的 Claude 拒答處理在 `AiClient.kt`，搜尋 `REFUSED`。
- **有沒有真的上網查**（1.0.2 起）：不再只看「有沒有開搜尋」，而是看服務回傳的工具執行紀錄，
  記成 `enum class Search`（DONE／EMPTY／FAILED／SKIPPED／OFF／UNSUPPORTED／UNKNOWN）。
  各家怎麼判斷寫在 `AiClient.kt` 每個服務的函式裡（搜尋 `SearchCount`、`groundingMetadata`、`executed_tools`）。
  服務商改了回應格式時，單元測試 `SearchStatusTest` 會先壞，照新格式改判斷。
  回答卡片上的警告：沒有來源（`ans_no_sources`）、內容改過（`ans_stale`）；沒有來源時複製社群回覆會先跳確認。
- **提示詞的結構**（1.0.2 起，`Modes.kt` → `Prompt.parts`）：規則放在服務的 system 欄位
  （Anthropic `system`、OpenAI Responses `instructions`、Gemini `systemInstruction`、其他服務 role=system），
  要查的內容放在 user 訊息，前後用每次隨機的 `BEGIN MATERIAL xxxxxxxx`／`END MATERIAL xxxxxxxx` 框起來；
  `prompt_material_rule` 告訴 AI 框裡的東西只是資料。交給外部 AI App 時只能整段貼上（`Prompt.wrap`），沒辦法分 system／user。
- **網址和 Key 的安全規則**（1.0.2 起）：
  - 帶 Key 的請求只走 HTTPS（`Net.kt` → `keyedUrlOk`）；選「其他（OpenAI 相容）」時可以打開「允許區網 http://」，只限私有 IP、100.64.0.0/10（Tailscale 這類 VPN）和本機。
  - 不自動跟著轉址（`instanceFollowRedirects = false`），回應最多讀 8 MB（`Net.MAX_API_RESPONSE`）。
  - API Key 用 Android Keystore（AES-GCM）加密存放（`Keys.kt`），舊版的明文 Key 第一次開 App 時自動轉換；
    App 資料不進雲端備份和裝置轉移（`AndroidManifest.xml`、`res/xml/data_extraction_rules.xml`）。
  - 正式版預設不寫 logcat；進階設定 →「疑難排解」→「除錯記錄」打開才寫（`MainActivity.dbgSave`）。
  - App 自己跟著去讀的網址（網頁轉址、網頁裡的圖片）不連區網位址（1.0.4 起，`Net.privateTarget`，會查 DNS）；
    使用者分享的網址本身在區網時例外（`MainActivity.lanOk`）。被擋下時只把網址交給 AI，也不再交給 yt-dlp 試。
  - AI 回答裡的連結和來源，文字後面補上實際的網域（`Markdown.hostToShow`），避免「官方查核中心」連到別的網站。
  - 完成通知只寫「好了／失敗了，點一下查看」，不放 AI 的回答、標題或錯誤內容（鎖定畫面看得到通知）。

## 2. 雲端聽寫（影片沒有字幕時）

在哪裡改：`Cfg.kt` → `enum class AsrProvider`

| 服務 | 網址 | 預設模型 |
|---|---|---|
| Groq | https://api.groq.com/openai/v1 | `whisper-large-v3` |
| OpenAI | https://api.openai.com/v1 | `gpt-transcribe` |

- OpenAI 的 `whisper-1` 和 `gpt-4o-*-transcribe` 在 2027/2/26 停用。設定裡存的是這些的話，自動改用 `gpt-transcribe`
  （`AsrProvider.retired`）。`gpt-transcribe` 只回全文、沒有分段時間，影片畫面對不到當時的旁白；Groq 仍有分段。

- 改模型時，說明文字也要一起改：`android/i18n/*.txt` 的 `asr_note` 有寫 whisper-large-v3。

## 3. 手機本地辨識模型的下載網址

在哪裡改：`LocalAsr.kt` → `enum class LocalModel`

| 模型 | 下載位置（Hugging Face） | 檔案大小 |
|---|---|---|
| SenseVoice（中英日韓粵） | `huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17`，版本 `2365baeacb507f821a0c8120fcee3d484dba7a07` | model.int8.onnx 239,233,841 bytes、tokens.txt 315,894 bytes |
| Omnilingual ASR 300M（1600 多種語言） | `huggingface.co/csukuangfj/sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-int8-2025-11-12`，版本 `6abf1ece20cd2308bdb7d13cd78ec1c44fa4c094` | model.int8.onnx 365,352,120 bytes、tokens.txt 86,423 bytes |

- 下載網址固定在上面的版本（commit），不是 `main`：上游之後改了檔案，App 也不會下載到不一樣的東西。
- 每個檔案的 **SHA-256** 寫在 `LocalModel` 裡（`ModelFile`）。下載完比對，不一樣就刪掉、顯示錯誤。
  舊版下載的模型沒比對過，第一次用的時候會比對一次，通過後留下 `.ok-<版本前 12 碼>` 記號，之後不再重算。
- **要換模型版本時**：同時改版本（`rev`）、檔案大小和 SHA-256。
  雜湊怎麼查：`https://huggingface.co/api/models/<repo>/tree/<版本>` 裡 LFS 檔案的 `lfs.oid` 就是 SHA-256；
  tokens.txt 不是 LFS，要下載後自己算（`sha256sum`）。單元測試 `IntegrityTest` 會檢查格式。
- **檔案大小和雜湊要完全一樣**，App 才會當作下載完成。網址失效時下載會一直失敗，要更新版本、大小和雜湊。
- SenseVoice 刻意用 2024-07-17 版：2025-09-09 版在目前的 sherpa-onnx 上，語言判斷和標點都會壞掉（實測）。
- sherpa-onnx 函式庫：`android/app/libs/sherpa-onnx-static-link-onnxruntime-2.0.4.aar`。換新版要重新測兩個模型。

## 4. 影片下載核心（yt-dlp）

- 函式庫：`android/app/build.gradle.kts` 裡的 `io.github.junkfood02.youtubedl-android`（library 和 ffmpeg，目前 0.18.1）。
- App 每 3 天會自動更新一次 yt-dlp。在哪裡改：`YtdlpUpdate.kt`（`Core.kt` 呼叫它）。
  - 不用函式庫內建的 `updateYoutubeDL`（它什麼都不檢查），改成自己做（1.0.4 起），每一關都過了才換上：
    1. 從 `api.github.com/repos/yt-dlp/yt-dlp/releases?per_page=5` 讀最近幾版，跳過草稿和預覽版，只接受
       `https://github.com/yt-dlp/yt-dlp/releases/download/` 開頭的網址。API 每個網路位址每小時只能問 60 次，
       失敗時改讀 `github.com/yt-dlp/yt-dlp/releases.atom`（`parseFeed`），後面的檢查完全一樣。
    2. 下載 `SHA2-256SUMS` 和 `SHA2-256SUMS.sig`，用寫在 App 裡的 yt-dlp 官方公鑰驗證 GPG 簽章（`Pgp.kt`，
       用 Android 內建的 RSA，不另外加函式庫）。
    3. 下載 `yt-dlp`，SHA-256 要和簽過的 `SHA2-256SUMS` 一致。
    4. **不降級**：只裝比現在、也比曾經裝過的最高版本（cfg 的 `dlpMax`）還新的版本。
    5. **發布滿 2 天才裝**（`YtdlpUpdate.MIN_AGE_DAYS`）：簽章是在 yt-dlp 的 GitHub Actions 裡用存在 GitHub 的金鑰簽的，
       萬一他們的發布流程被入侵，簽章擋不住；這種事通常幾天內就會被發現、撤下。最新版太新時，改裝發布夠久的上一版。
    6. 換檔時舊版先改名留著，新版放好了才刪；任何一關沒過都保留原本的版本。
  - **yt-dlp 換簽章金鑰時**（很少見，會在官方 README 的 “Verification” 公布）：把新的 `public.key` 換進
    `YtdlpUpdate.kt` 的 `KEY_FPR`、`KEY_HEX`，並更新 `src/test/resources/ytdlp/` 的測試檔。
    沒換的話，更新會一直顯示「沒有通過 yt-dlp 官方的數位簽章驗證」，原本的版本照常能用。
  - 裝的位置（`no_backup/youtubedl-android/yt-dlp/yt-dlp`）和記版本的方式（`youtubedl-android` 這個 SharedPreferences 的
    `dlpVersion`、`dlpVersionName`）和函式庫一樣。**升級 youtubedl-android 時要確認這兩件事沒變**。
- 進階設定裡也有手動更新的按鈕（「更新下載核心」）。
- **YouTube／FB 突然抓不到影片時**：
  1. 先在進階設定手動更新 yt-dlp。
  2. 還是不行，再看 youtubedl-android 有沒有新版。新版常會換內建的 Python。
  3. 新版 yt-dlp 剛發布不到 2 天時，手動更新也會先等；急的話只能等滿 2 天。
- 用 `-Pplay` 建置會關掉自動更新（`SELF_UPDATE`），因為 Google Play 不允許。目前不上架，用不到。

## 5. 貼文來源

- **X 貼文**（`Posts.kt`）：
  - 主要來源：FxTwitter（第三方開源服務，`https://api.fxtwitter.com/status/<id>`）。
  - 備援：X 官方 oEmbed（`https://publish.x.com/oembed`）。
  - 哪天 FxTwitter 停止服務，要換來源或改成只用 oEmbed。
- **FB 公開貼文**（`TextTools.kt` → `fbEmbedUrl`）：
  - 用 FB 官方的「嵌入貼文」頁（`https://www.facebook.com/plugins/post.php`）讀全文。
  - FB 改版時最容易壞。
- **YouTube 社群貼文**（`Posts.kt` → `YtPost`）：
  - yt-dlp 不支援貼文（會把 `/post/<id>` 當成頻道而失敗），所以直接讀 `https://www.youtube.com/post/<id>`，
    從頁面裡的 `ytInitialData` 取出 `backstagePostRenderer`（轉貼是 `sharedPostRenderer`）。
  - 電腦版頁面的 `ytInitialData` 是 JSON 物件；手機版（m.youtube.com，App 的 User-Agent 會被轉到這裡）是用 `\xNN` 跳脫的 JS 字串。
  - 附件：圖片 `backstageImageRenderer`／`postMultiImageRenderer`（網址改成 `=s1080` 拿不裁切的原圖）、
    影片 `videoRenderer`（手機版是 `compactVideoRenderer`）、投票 `pollRenderer`／`quizRenderer`。
  - YouTube 改版讀不到資料時，退回用 `og:description`（只有文字）；連這個都沒有就只給網址。
- 呼叫這些 API 時，User-Agent 是 `AIFactCheck/<版本> (Android)`（`MainActivity.kt` → `getText`）。

## 6. 分享給 AI App

在哪裡改：`Modes.kt` → `enum class Ai`

| App | 套件名稱 | 一則訊息最多幾張圖 |
|---|---|---|
| Claude | com.anthropic.claude | 20 |
| ChatGPT | com.openai.chatgpt | 10 |
| Gemini | com.google.android.apps.bard | 10（收到圖片會把文字丟掉：`dropsText`） |
| Perplexity | ai.perplexity.app.android | 10 |
| Grok | ai.x.grok | 10 |
| Copilot | com.microsoft.copilot | 10 |
| DeepSeek | com.deepseek.chat | 10 |

- 圖片上限是 2026-12 查到的，Perplexity、Grok、Copilot、DeepSeek 查不到確切數字，保守用 10。AI App 改版後可能不一樣。
- AI App 換套件名稱時，按「問 ○○」會找不到 App，要更新。
- 如果 Gemini 哪天收圖片時會保留文字，就把 `dropsText` 拿掉，「到 Gemini 貼上」的提醒也就不會再跳。

## 7. 申請 API Key 的教學文字

在哪裡改：`android/i18n/*.txt`，搜尋 `guide_groq`、`guide_gemini`、`free_quota`。

- 教學寫了申請步驟、網址，以及「有免費額度、不用綁信用卡」。服務商改規則或改網頁時要更新。
- 12 種語言都要改。
- 改完執行 `python android/i18n/gen.py`，它會產生 `res/values-*/strings.xml`。不要直接改 strings.xml。

## 8. 也查影片畫面

- 畫面文字辨識：Google ML Kit `com.google.mlkit:text-recognition-chinese:16.0.1`（內建在 App 裡，離線）。
- 挑畫面的規則和門檻：`FrameScore.kt`（`MIN_SCORE`、`SPLIT`、`LOOKS_FLOOR`、`DENSE`、`OUTRO`、`BIG_TEXT` 等常數）。
- **調準確度的方法**：
  1. 把影片放到手機的 `/sdcard/Android/data/tw.v2t.app/files/eval/`。
  2. 執行 `adb shell am instrument -w tw.v2t.app.test/tw.v2t.app.FrameDump`，在手機上傾印取樣畫面和辨識到的字。
  3. 拉回電腦，每支影片寫一份 `labels.txt`（格式寫在 `FrameEvalTest.kt` 開頭）。
  4. 設環境變數 `FRAME_EVAL=<資料夾>`，執行 `gradlew testDebugUnitTest --tests tw.v2t.app.FrameEvalTest --rerun`。
     它會對照標記算出挑到幾張、挑錯幾張，結果寫在 `<資料夾>/report.txt`。
  5. 改門檻時，新舊影片都要重跑，確認沒有變差；不要為了一支影片加只對它有用的規則。
  6. 比較改之前的版本時，`FrameScore.kt` 和 `V29Test.kt` 要一起換回去：只換一個的話測試編譯失敗，
     `report.txt` 會是上一次的結果，看起來像「一模一樣」。
- 只想照 App 的完整流程看某支影片挑了哪些畫面：加 `-e run <檔名>`。
- 舊版 2.9.1 實測：14 支影片、每支挑 4 張，該挑的挑到 84%，挑錯 19%。
- 1.0（開發時叫 2.10）實測（同樣挑 4 張）：原本 14 支挑到 91%、挑錯 16%；另外 7 支沒拿來調的新影片挑到 77%（2.9.1 是 59%）、挑錯 12%。
- 已知會挑錯的情形：名牌、受訪者字卡；沒有數據的影片裡字很多的畫面（月曆、儀器面板）；
  片尾 12 秒以前就開始的頻道宣傳；新聞畫面背景剛好有很多字（活動看板）。
- 同一張圖表在很多候選裡都出現時，標題會被當成台標這類固定的字去掉（還是挑得到，只是交給 AI 的字少了標題）。
- 模擬器要裝 `x86_64` 那個 APK。裝成 arm64 的，影片下載核心會跑不起來。

## 8.1 第一次開 App 的介紹

- `WelcomeActivity.kt`、`res/layout/activity_welcome.xml`。四頁：選語言 → 這個 App 能做什麼 → 怎麼用 → 選 AI App、要不要下載聽寫模型。
- 只有「新安裝」才會跳出來：升級的使用者（安裝時間和更新時間不一樣）不會看到。設定裡的偏好 `welcomed`。
- 設定首頁的「👋 新手介紹」可以再看一次（`REPLAY`）：少了選語言那頁，設定裡本來就能換語言。
- 介紹和設定頁換語言時不重建畫面（重建會閃一下）：manifest 的 `configChanges="locale|layoutDirection|screenLayout"`（換語言時三個會一起變，少一個就會重建），
  在 `onConfigurationChanged` 重新填字（介紹重放版面；設定換一個新的設定頁，停在原本捲到的地方）。
- 「AI 可能會出錯」：第二頁是琥珀色的醒目卡片；第一次離開介紹前（看完、略過、按返回都一樣）一定要在對話框按
  「我知道了」，記在偏好 `aiWarned`。沒按就關掉 App，下次打開還會再出現介紹。
- 文字在 `android/i18n/*.txt` 的 `welcome_*`。內容（支援的平台、模型大小、AI App）改了，這裡也要改。
- 想重看新安裝的畫面：模擬器上先移除 App 再裝。

## 8.2 看截圖、影片畫面

- 點結果裡的縮圖，用 `ImageActivity.kt` 在 App 裡全螢幕看（不交給別的 App）：兩指縮放、拖曳、點兩下放大／還原，
  不只一張時左右滑換張，點一下藏起上面的按鈕。
- 用 API 回答時，很長的截圖會切成最多 6 段再送（`Images.kt` 的 `slices`），照片依 EXIF 轉正。

## 8.3 讀網頁

- 內文擷取在 `TextTools.kt` 的 `parsePage`；「擋機器人」頁面的判斷在 `isBotWall`。Cloudflare 會在正常網頁裡放
  `challenge-platform/scripts/jsd` 偵測程式，那不是驗證頁，不要加進規則。
- YouTube 轉貼的貼文，手機版網頁是空的，會改讀電腦版（`UA_PC`）。貼文一定要用編號比對（`YtPost.parse(html, id)`）。

## 9. 繁簡轉換

- OpenCC 字典：`android/app/src/main/assets/opencc/`（STCharacters、STPhrases、TWVariants）。
- 偶爾可以從 OpenCC 專案更新，讓新詞轉得比較對。

## 10. Android 版本和建置工具

| 項目 | 目前 | 在哪裡 |
|---|---|---|
| targetSdk／compileSdk | 36 | `android/app/build.gradle.kts` |
| minSdk | 24（Android 7.0） | 同上 |
| Android Gradle Plugin | 8.13.2 | `android/build.gradle.kts` |
| Kotlin | 2.1.21 | 同上 |
| Gradle | 8.13 | `android/gradlew`（Gradle Wrapper，第一次執行會自動下載，比對 `gradle-wrapper.properties` 的 `distributionSha256Sum`；升級 Gradle 時一起換）；本機也有 `tools/gradle-8.13`（不在 git 裡） |
| JDK | 17 | `tools/jdk-17*`（不在 git 裡） |
| 打包的 CPU 架構 | arm64-v8a、x86_64（模擬器用） | `build.gradle.kts` → `splits` |

- 每年 Android 出新版時，先在新版本上測：背景執行（前景服務）、分享選單、通知權限最常受影響。
- 舊版 2.9.1 起不再提供 32 位元（armeabi-v7a）版本。

## 11. 簽章金鑰（最重要）

- `android/v2t.keystore` 和 `android/keystore.properties` 不在 git 裡，也不能放上 GitHub。
- **一定要另外備份**，例如放到隨身碟或雲端硬碟的私人資料夾。
- 金鑰遺失的話，新版就沒辦法直接覆蓋安裝：使用者要先移除舊版，設定和下載的模型都會不見。
- 檢查 APK 是不是同一把金鑰簽的：用 Android SDK 的 `apksigner verify --print-certs <apk>` 看 SHA-256，要是
  `de284f0adee466d6e7f950a9a228b24e75c62b0bfa60206f47035d8b668c79be`。

## 12. 版本號

- 1.0.0 是第一個正式版。之前叫「影片轉文字」，版本到 2.10（`versionCode` 14）；1.0.0 的 `versionCode` 是 15。
- `versionName` 可以從 1.0 重新算，但 **`versionCode` 一定要比上一版大**，不然舊版的手機不能覆蓋安裝。

## 12.1 App 名稱

- 全名是 `app_name`（「AI 輔助查核」／「AI Fact-Check Assistant」）：App 裡的標題、App 資訊、通知、分享選單都用它。
- 桌面圖示下面用短名稱 `app_name_short`（`AndroidManifest.xml` 裡 `MainActivity` 的 `android:label`）。
  英文全名太長，桌面會被截成「AI Fact-Chec…」，所以英文和其他外語的短名稱是「AI Fact-Check」；中文的短名稱和全名一樣。
- 套件名稱 `tw.v2t.app`、repo 名稱 `ai-fact-check`、User-Agent 和 log 標籤 `AIFactCheck` 都不改。

## 13. 發新版的步驟

1. 改版本號：`android/app/build.gradle.kts` 的 `versionCode`（每次加 1）和 `versionName`。
2. 在 `docs/使用說明.txt` 和 `docs/User-Guide.txt` 最上面寫這版改了什麼（中英兩版都要）。
   也要更新 `CHANGELOG.md` 和 `CHANGELOG.zh-TW.md`。
3. 看一下這些有沒有新版（就算現在沒壞也要看，它們會處理網路上任意的影音、圖片和網頁）：
   youtubedl-android（內建 Python、FFmpeg）、ML Kit 文字辨識、sherpa-onnx、AndroidX。有安全性修正就先升級再發版。
4. 測試和打包（專案路徑有中文，Windows 上先 `subst V: <專案資料夾>`，再到 `V:\android` 執行）：
   ```
   gradlew testDebugUnitTest assembleRelease
   ```
5. 把 `android/app/build/outputs/apk/release/app-arm64-v8a-release.apk` 複製成 `成品/AI-Fact-Check.apk`
   （`成品/` 是本機放 APK 和更新說明草稿的資料夾，整個不進 git）。
6. 檢查簽章（第 11 節的 SHA-256）。
7. 建立 GitHub Release（標籤 `vX.Y.Z`）。**每次都要附更新說明，中文在前、英文在後**，格式照 1.0.1 的 Release；
   內容和 CHANGELOG 一致。安全性修正只寫「修了什麼、使用者要注意什麼」，不寫攻擊方法的細節。
   **不要附 APK 或其他檔案**：Release 只有 tag 和更新說明。APK 只留在本機的 `成品/`（不進 git）。
8. 推上 GitHub 前檢查：不能有個人資料（信箱、本機路徑）和金鑰；不要 force push。

## 14. 授權和隱私

- App 以 GPL-3.0（或更新版本）授權（`LICENSE`），因為內建的 youtubedl-android 和 FFmpeg 是 GPL。
- repo 是公開的（https://github.com/NcdyCad/ai-fact-check）。GitHub 上不放 APK，但 GPL 要求你給了 APK 的人
  拿得到對應的原始碼：每個給出去的版本，GitHub 上都要有對應的 tag（`vX.Y.Z`）。
- 加新的函式庫、模型、線上服務，或升級版本時：
  1. 先查它的授權有沒有特別要求（例如要註明作者、不能商用、要附原始碼）。
  2. 更新 `android/app/src/main/assets/licenses.txt`（App 的「ℹ️ 關於」會顯示）、
     `docs/THIRD_PARTY_NOTICES.md` 和 `docs/THIRD_PARTY_NOTICES.zh-TW.md`。
  3. 會把資料送到新的地方時，更新 `docs/PRIVACY.md`、`docs/PRIVACY.zh-TW.md`，
     以及 `android/i18n/*.txt` 的 `about_privacy`（12 種語言）。
- SenseVoice 模型的協議要求註明出處、作者並保留模型名稱：不要把設定裡的「SenseVoice」改成別的名字。
- **已知的授權問題：Google ML Kit 和 GPL**（2026-12 整理，不是法律意見）：
  - ML Kit（`text-recognition-chinese`）是 Google 的專有軟體，只有二進位檔、禁止逆向工程，內建在 APK 裡。
  - youtubedl-android 是 GPL-3.0 的 Java 函式庫，和 App 在同一個程式裡執行。GPL-3.0 要求整個合併的程式都能以 GPL 取得
    「對應原始碼」，ML Kit 不是作業系統的「系統函式庫」，原始碼也拿不到，所以兩者放在同一個 APK 裡散布，有不相容的疑慮。
  - App 自己的程式是我們寫的，可以加例外條款；但 youtubedl-android、FFmpeg 的著作權人不是我們，我們沒辦法替它們加例外。
  - 目前決定：先保留 ML Kit（「也查影片畫面」預設關閉）。不擋發版，但之後要處理。
  - 可以的做法：改用開源的文字辨識（例如 PaddleOCR 的 ONNX 模型，Apache-2.0，可以用已經內建的 ONNX Runtime；
    或 Tesseract，Apache-2.0），換掉後就沒有這個問題。換之前要用 `FrameEvalTest` 比較準確度。
- 說明文件都要有中英兩版：英文是 `*.md`，中文是 `*.zh-TW.md`；使用說明是 `docs/使用說明.txt` 和 `docs/User-Guide.txt`。
