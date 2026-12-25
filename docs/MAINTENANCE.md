# Maintenance list

[繁體中文](MAINTENANCE.zh-TW.md)

Things that may need updating later, or that should be checked first when something suddenly breaks.
"Where to change it" gives file names and names in the code (line numbers change, so search for them).

Last updated: 2026-12-16 (1.0.2)

---

## 1. AI services (answers inside the app with the user's own API key)

Where to change it: `android/app/src/main/java/tw/v2t/app/AiClient.kt` → `enum class Llm`

| Service | API URL | Default model | Where to get a key |
|---|---|---|---|
| Claude (Anthropic) | https://api.anthropic.com/v1 | `claude-opus-5-6` | https://console.anthropic.com/settings/keys |
| ChatGPT (OpenAI) | https://api.openai.com/v1 | `gpt-6.2-sol` | https://platform.openai.com/api-keys |
| Gemini (Google) | https://generativelanguage.googleapis.com/v1beta | `gemini-3.8-flash` | https://aistudio.google.com/apikey |
| Groq | https://api.groq.com/openai/v1 | `openai/gpt-oss-120b` | https://console.groq.com/keys |
| Perplexity | https://api.perplexity.ai | `sonar-pro` | https://www.perplexity.ai/account/api/keys |
| OpenRouter | https://openrouter.ai/api/v1 | `openrouter/auto` | https://openrouter.ai/keys |
| Grok (xAI) | https://api.x.ai/v1 | `grok-4.7` | https://console.x.ai |
| DeepSeek | https://api.deepseek.com | `deepseek-flash` | https://platform.deepseek.com/api_keys |

- **When a model is retired** (users see "model not found"):
  1. Change the default model to a new one.
  2. Add the old model name to `Llm.RETIRED` (one rule per service, matched only against that service's models). Users whose settings still hold the old name are moved to the new default automatically.
- Example: Groq retired `groq/compound` on 2026-09-21; the default is now `openai/gpt-oss-120b`.
- The list was checked against every provider's notices on 2026-12-22. Coming up: OpenAI retires `gpt-5.1` on 2027-04-01 (not listed yet).
- Grok and DeepSeek use the Responses API like OpenAI (chat/completions can't search the web). Their search tools have
  different names; see `responsesTools`.
- **Gemini's free quota**: from Gemini 3 on, the free plan can't use Google Search. When `gemini()` is refused, it tries
  `gemini-2.5-flash-lite` with search, then the chosen model without search (stored as `Search.NO_QUOTA`). Change this
  when 2.5-flash-lite is retired.
- Whether each service can search the web (`search`) and read images (`vision`) is set in the same place. Update it when a provider changes.
- How Claude refusals are handled when answering through the API: `AiClient.kt`, search for `REFUSED`.
- **Whether the AI really searched the web** (since 1.0.2): this no longer depends only on whether search was turned on.
  It comes from the tool-execution records in the service's response and is stored as `enum class Search`
  (DONE / EMPTY / FAILED / SKIPPED / OFF / UNSUPPORTED / UNKNOWN). Each service's rule is in its function in
  `AiClient.kt` (search for `SearchCount`, `groundingMetadata`, `executed_tools`). When a provider changes its response
  format, the `SearchStatusTest` unit tests break first; update the rule to the new format.
  Warnings on the answer card: no sources (`ans_no_sources`) and content changed (`ans_stale`). With no sources, copying
  the social media reply asks for confirmation first.
- **How the prompt is built** (since 1.0.2, `Modes.kt` → `Prompt.parts`): the rules go in the service's system field
  (Anthropic `system`, OpenAI Responses `instructions`, Gemini `systemInstruction`, role=system for the others).
  The content to check goes in the user message, between `BEGIN MATERIAL xxxxxxxx` / `END MATERIAL xxxxxxxx` lines with a
  new random marker each time; `prompt_material_rule` tells the AI that everything inside is only data. External AI apps
  can only receive one pasted block (`Prompt.wrap`), so there is no system/user split there.
- **URL and key safety rules** (since 1.0.2):
  - Requests that carry a key go over HTTPS only (`Net.kt` → `keyedUrlOk`). With "Other (OpenAI-compatible)", the user
    can turn on "Allow local-network http://", which only covers private IP addresses, 100.64.0.0/10 (VPNs such as
    Tailscale) and the phone itself.
  - Redirects are not followed automatically (`instanceFollowRedirects = false`), and at most 8 MB of a response is read
    (`Net.MAX_API_RESPONSE`).
  - API keys are stored encrypted with the Android Keystore (AES-GCM, `Keys.kt`); plain-text keys from older versions are
    converted the first time the app opens. App data is left out of cloud backups and device transfers
    (`AndroidManifest.xml`, `res/xml/data_extraction_rules.xml`).
  - The release version writes nothing to logcat by default; it does only with Advanced settings → "Troubleshooting" →
    "Debug log" on (`MainActivity.dbgSave`).
  - Addresses the app follows on its own (a page's redirects, images in a page) never go to local-network addresses
    (since 1.0.4, `Net.privateTarget`, which also checks DNS), unless the link the user shared is itself on the local
    network (`MainActivity.lanOk`). When blocked, only the link is given to the AI, and yt-dlp isn't tried either.
  - Links and sources in AI answers get the real domain after their text (`Markdown.hostToShow`), so "Official fact-check
    centre" can't quietly point to another site.
  - Done notifications only say "done / failed, tap to see"; they never include the AI's answer, a title or error details
    (notifications can be seen on the lock screen).

## 2. Cloud transcription (videos without subtitles)

Where to change it: `Cfg.kt` → `enum class AsrProvider`

| Service | URL | Default model |
|---|---|---|
| Groq | https://api.groq.com/openai/v1 | `whisper-large-v3` |
| OpenAI | https://api.openai.com/v1 | `gpt-transcribe` |

- OpenAI shuts down `whisper-1` and the `gpt-4o-*-transcribe` models on 2027-02-26. A saved setting with one of these
  is switched to `gpt-transcribe` automatically (`AsrProvider.retired`). `gpt-transcribe` returns only the full text,
  without segment times, so video frames get no matching narration with it; Groq still returns segments.

- When changing the model, update the explanation too: `asr_note` in `android/i18n/*.txt` mentions whisper-large-v3.

## 3. Download URLs of the on-device models

Where to change it: `LocalAsr.kt` → `enum class LocalModel`

| Model | Download location (Hugging Face) | File sizes |
|---|---|---|
| SenseVoice (Chinese, English, Japanese, Korean, Cantonese) | `huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17`, revision `2365baeacb507f821a0c8120fcee3d484dba7a07` | model.int8.onnx 239,233,841 bytes, tokens.txt 315,894 bytes |
| Omnilingual ASR 300M (1600+ languages) | `huggingface.co/csukuangfj/sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-int8-2025-11-12`, revision `6abf1ece20cd2308bdb7d13cd78ec1c44fa4c094` | model.int8.onnx 365,352,120 bytes, tokens.txt 86,423 bytes |

- The download URLs are pinned to the revisions (commits) above, not `main`, so a later upstream change can't make the app download something different.
- Each file's **SHA-256** is in `LocalModel` (`ModelFile`). Downloads are checked against it; a mismatch deletes the file and shows an error.
  Models downloaded by older versions were never checked, so they are checked once the first time they are used; after that a
  `.ok-<first 12 characters of the revision>` marker is left and the hash isn't computed again.
- **To move to a new model revision**: change the revision (`rev`), the file sizes and the SHA-256 values together.
  Finding the hashes: in `https://huggingface.co/api/models/<repo>/tree/<revision>`, `lfs.oid` of an LFS file is its SHA-256.
  tokens.txt is not stored in LFS, so download it and hash it yourself (`sha256sum`). The `IntegrityTest` unit test checks the format.
- **The file sizes and hashes must match exactly** for the app to treat a download as complete. If the URL stops working, downloads keep failing: update the revision, sizes and hashes.
- SenseVoice deliberately uses the 2024-07-17 version: with the current sherpa-onnx, the 2025-09-09 version breaks language detection and punctuation (tested).
- The sherpa-onnx library: `android/app/libs/sherpa-onnx-static-link-onnxruntime-2.0.4.aar`. After upgrading it, test both models again.

## 4. Video download engine (yt-dlp)

- Library: `io.github.junkfood02.youtubedl-android` in `android/app/build.gradle.kts` (library and ffmpeg, currently 0.18.1).
- The app updates yt-dlp automatically every 3 days. Where to change it: `YtdlpUpdate.kt` (called from `Core.kt`).
  - The library's own `updateYoutubeDL` (which checks nothing) is not used. The app does it itself (since 1.0.4) and
    installs an update only if every step passes:
    1. Read the last few releases from `api.github.com/repos/yt-dlp/yt-dlp/releases?per_page=5`, skip drafts and
       pre-releases, and accept only URLs starting with `https://github.com/yt-dlp/yt-dlp/releases/download/`.
       The API allows only 60 requests per hour per network address; if it fails, the app reads
       `github.com/yt-dlp/yt-dlp/releases.atom` instead (`parseFeed`). All later checks are the same.
    2. Download `SHA2-256SUMS` and `SHA2-256SUMS.sig` and verify the GPG signature with yt-dlp's official public key,
       which is built into the app (`Pgp.kt`, using Android's built-in RSA, no extra library).
    3. Download `yt-dlp`; its SHA-256 must match the signed `SHA2-256SUMS`.
    4. **No downgrades**: install only a version newer than the current one and than the highest one ever installed
       (`dlpMax` in cfg).
    5. **Wait until a release is 2 days old** (`YtdlpUpdate.MIN_AGE_DAYS`): yt-dlp signs in GitHub Actions with a key
       stored on GitHub, so the signature can't stop a compromise of their release pipeline; such problems are usually
       found and pulled within days. If the newest release is too new, the previous one that is old enough is installed.
    6. When swapping files, the old version is renamed and kept until the new one is in place. If any step fails, the
       current version stays.
  - **If yt-dlp changes its signing key** (rare; announced under "Verification" in their README): put the new
    `public.key` into `KEY_FPR` and `KEY_HEX` in `YtdlpUpdate.kt`, and update the test files in `src/test/resources/ytdlp/`.
    Until then, updates keep showing "didn't pass yt-dlp's official signature check" and the current version keeps working.
  - The install location (`no_backup/youtubedl-android/yt-dlp/yt-dlp`) and the way the version is recorded (`dlpVersion`
    and `dlpVersionName` in the `youtubedl-android` SharedPreferences) are the same as the library's.
    **When upgrading youtubedl-android, check that neither has changed.**
- Advanced settings also has a manual update button ("Update the download engine").
- **When YouTube / Facebook videos suddenly can't be downloaded**:
  1. Update yt-dlp by hand in Advanced settings first.
  2. If that doesn't help, check whether there is a new version of youtubedl-android. New versions often change the bundled Python.
  3. A yt-dlp release less than 2 days old isn't installed yet, even by hand; it has to wait until it's 2 days old.
- Building with `-Pplay` turns off the automatic update (`SELF_UPDATE`), because Google Play doesn't allow it. The app isn't on Google Play, so this isn't used.

## 5. Post sources

- **X posts** (`Posts.kt`):
  - Main source: FxTwitter (a third-party open-source service, `https://api.fxtwitter.com/status/<id>`).
  - Fallback: X's official oEmbed (`https://publish.x.com/oembed`).
  - If FxTwitter ever shuts down, switch to another source or use oEmbed only.
- **Public Facebook posts** (`TextTools.kt` → `fbEmbedUrl`):
  - The full text is read from Facebook's official embedded post page (`https://www.facebook.com/plugins/post.php`).
  - This breaks most easily when Facebook changes its site.
- **YouTube community posts** (`Posts.kt` → `YtPost`):
  - yt-dlp doesn't support posts (it treats `/post/<id>` as a channel and fails), so the app reads
    `https://www.youtube.com/post/<id>` and takes `backstagePostRenderer` (`sharedPostRenderer` for reposts) from the page's `ytInitialData`.
  - On the desktop page `ytInitialData` is a JSON object; on the mobile page (m.youtube.com, where the app's User-Agent is redirected) it is a JS string escaped with `\xNN`.
  - Attachments: images `backstageImageRenderer` / `postMultiImageRenderer` (the URL is changed to `=s1080` for the uncropped original),
    video `videoRenderer` (`compactVideoRenderer` on mobile), polls `pollRenderer` / `quizRenderer`.
  - If a YouTube redesign breaks this, the app falls back to `og:description` (text only), and then to the link only.
- When calling these APIs, the User-Agent is `AIFactCheck/<version> (Android)` (`MainActivity.kt` → `getText`).

## 6. Sharing to AI apps

Where to change it: `Modes.kt` → `enum class Ai`

| App | Package name | Max images per message |
|---|---|---|
| Claude | com.anthropic.claude | 20 |
| ChatGPT | com.openai.chatgpt | 10 |
| Gemini | com.google.android.apps.bard | 10 (drops the text when it receives images: `dropsText`) |
| Perplexity | ai.perplexity.app.android | 10 |
| Grok | ai.x.grok | 10 |
| Copilot | com.microsoft.copilot | 10 |
| DeepSeek | com.deepseek.chat | 10 |

- The image limits were checked in 2026-12. No exact numbers were found for Perplexity, Grok, Copilot and DeepSeek, so 10 is used to be safe. They may change when the AI apps are updated.
- If an AI app changes its package name, "Ask …" can't find the app: update it here.
- If Gemini one day keeps the text when it receives images, remove `dropsText`; the "paste in Gemini" reminder then stops appearing.

## 7. How-to text for getting API keys

Where to change it: `android/i18n/*.txt`, search for `guide_groq`, `guide_gemini`, `free_quota`.

- The how-tos give the steps, the URLs, and "free quota, no credit card needed". Update them when a provider changes its rules or pages.
- Change all 12 languages.
- Then run `python android/i18n/gen.py`, which generates `res/values-*/strings.xml`. Don't edit strings.xml directly.

## 8. Also check video frames

- Text recognition in frames: Google ML Kit `com.google.mlkit:text-recognition-chinese:16.0.1` (bundled in the app, offline).
- Rules and thresholds for picking frames: `FrameScore.kt` (constants such as `MIN_SCORE`, `SPLIT`, `LOOKS_FLOOR`, `DENSE`, `OUTRO`, `BIG_TEXT`).
- **How to tune the accuracy**:
  1. Put videos in `/sdcard/Android/data/tw.v2t.app/files/eval/` on the phone.
  2. Run `adb shell am instrument -w tw.v2t.app.test/tw.v2t.app.FrameDump` to dump the sampled frames and recognized text on the phone.
  3. Copy them to the computer and write a `labels.txt` for each video (the format is described at the top of `FrameEvalTest.kt`).
  4. Set the environment variable `FRAME_EVAL=<folder>` and run `gradlew testDebugUnitTest --tests tw.v2t.app.FrameEvalTest --rerun`.
     It compares the picks with the labels, counts hits and wrong picks, and writes the result to `<folder>/report.txt`.
  5. When changing thresholds, rerun both old and new videos to make sure nothing got worse; don't add rules that only help one video.
  6. To compare with an earlier version, restore `FrameScore.kt` and `V29Test.kt` together: restoring only one makes the tests fail to
     compile, and `report.txt` then still holds the previous result, which looks "exactly the same".
- To see which frames one video gets through the app's full flow: add `-e run <file name>`.
- Old version 2.9.1, tested on 14 videos picking 4 frames each: 84% of the frames that should be picked were picked, 19% of the picks were wrong.
- 1.0 (called 2.10 during development), also 4 frames: the same 14 videos 91% picked, 16% wrong; 7 new videos not used for tuning 77% picked (59% in 2.9.1), 12% wrong.
- Known wrong picks: name tags and interviewee captions; text-heavy frames in videos without data (calendars, instrument panels);
  channel promos that start more than 12 seconds before the end; news footage with lots of text in the background (event boards).
- When the same chart appears in many candidates, its title is removed as fixed text like a channel logo (the chart is still picked, but the AI gets no title).
- On the emulator, install the `x86_64` APK. With the arm64 one, the video download engine doesn't run.

## 8.1 First-run intro

- `WelcomeActivity.kt`, `res/layout/activity_welcome.xml`. Four pages: language → what the app does → how to use it → AI app and transcription model.
- Shown only on a new install: users who upgraded (install time differs from update time) don't see it. Preference: `welcomed`.
- "👋 Welcome tour" on the main settings page shows it again (`REPLAY`), without the language page since Settings has its own language option.
- Changing the language in the intro or in Settings doesn't recreate the screen (that would flicker): the manifest has
  `configChanges="locale|layoutDirection|screenLayout"` (all three change together when the language changes; leaving one out causes a recreate),
  and `onConfigurationChanged` refills the text (the intro re-inflates its layout; Settings swaps in a new settings page at the same scroll position).
- "AI can be wrong": page two has a prominent amber card. Before leaving the intro for the first time (finishing, skipping or pressing Back), the user
  must tap "I understand" in a dialog; this is stored in the preference `aiWarned`. If the app is closed without it, the intro shows again next time.
- The texts are the `welcome_*` keys in `android/i18n/*.txt`. Update them when the content changes (supported platforms, model sizes, AI apps).
- To see the new-install flow again: uninstall the app on the emulator first, then install it.

## 8.2 Viewing screenshots and video frames

- Tapping a thumbnail in the result opens it full screen inside the app with `ImageActivity.kt` (not handed to another app): pinch to zoom,
  drag, double-tap to zoom in / reset, swipe to change images when there are several, tap once to hide the buttons.
- For answers through the API, very long screenshots are sent in up to 6 parts (`slices` in `Images.kt`), and photos are
  turned upright using their EXIF data.

## 8.3 Reading web pages

- Text extraction is `parsePage` in `TextTools.kt`; bot-check pages are detected by `isBotWall`. Cloudflare adds a
  `challenge-platform/scripts/jsd` script to normal pages. That is not a bot check, so don't add it to the rules.
- For YouTube posts that repost another post, the mobile page is empty, so the desktop page is read (`UA_PC`). Always match
  posts by ID (`YtPost.parse(html, id)`).

## 9. Chinese conversion

- OpenCC dictionaries: `android/app/src/main/assets/opencc/` (STCharacters, STPhrases, TWVariants).
- They can be updated from the OpenCC project now and then, so newer words convert better.

## 10. Android versions and build tools

| Item | Current | Where |
|---|---|---|
| targetSdk / compileSdk | 36 | `android/app/build.gradle.kts` |
| minSdk | 24 (Android 7.0) | same |
| Android Gradle Plugin | 8.13.2 | `android/build.gradle.kts` |
| Kotlin | 2.1.21 | same |
| Gradle | 8.13 | `android/gradlew` (Gradle Wrapper, downloads Gradle on first run and checks it against `distributionSha256Sum` in `gradle-wrapper.properties`; change both when upgrading Gradle); there is also a local `tools/gradle-8.13` (not in git) |
| JDK | 17 | `tools/jdk-17*` (not in git) |
| CPU architectures packaged | arm64-v8a, x86_64 (for the emulator) | `build.gradle.kts` → `splits` |

- Every year, when a new Android version comes out, test on it first: background work (foreground service), the share menu and the notification permission are the most often affected.
- 32-bit (armeabi-v7a) builds were dropped in the old version 2.9.1.

## 11. Signing key (most important)

- `android/v2t.keystore` and `android/keystore.properties` are not in git and must never go on GitHub.
- **Always keep a separate backup**, for example on a USB drive or in a private cloud folder.
- If the key is lost, new versions can't be installed over old ones: users have to uninstall first and lose their settings and downloaded models.
- To check that an APK was signed with the same key: run `apksigner verify --print-certs <apk>` from the Android SDK. The SHA-256 must be
  `de284f0adee466d6e7f950a9a228b24e75c62b0bfa60206f47035d8b668c79be`.

## 12. Version numbers

- 1.0.0 is the first official release. The app was previously called "影片轉文字" (Video to Text) and went up to 2.10 (`versionCode` 14); 1.0.0 has `versionCode` 15.
- `versionName` can start again from 1.0, but **`versionCode` must always be higher than the previous release**, or phones with the old version can't install over it.

## 12.1 App name

- The full name is `app_name` ("AI Fact-Check Assistant" / "AI 輔助查核"). The title inside the app, App info,
  notifications and the share sheet use it.
- The home screen uses the short name `app_name_short` (`android:label` of `MainActivity` in `AndroidManifest.xml`).
  The full English name is too long and gets cut to "AI Fact-Chec…" under the icon, so the short name is "AI Fact-Check"
  in English and the other non-Chinese languages; in Chinese the short name is the same as the full name.
- The package name `tw.v2t.app`, the repository name `ai-fact-check`, and the User-Agent and log tag `AIFactCheck` stay unchanged.

## 13. Release steps

1. Change the version: `versionCode` (add 1 each time) and `versionName` in `android/app/build.gradle.kts`.
2. Describe the changes at the top of `docs/使用說明.txt` and `docs/User-Guide.txt` (both Chinese and English).
   Update `CHANGELOG.md` and `CHANGELOG.zh-TW.md` too.
3. Check for new versions of these, even if nothing is broken (they handle arbitrary videos, images and pages from the
   internet): youtubedl-android (bundled Python and FFmpeg), ML Kit text recognition, sherpa-onnx, AndroidX. If one has
   security fixes, upgrade before releasing.
4. Test and build (the project path contains Chinese characters, so on Windows run `subst V: <project folder>` first, then work in `V:\android`):
   ```
   gradlew testDebugUnitTest assembleRelease
   ```
5. Copy `android/app/build/outputs/apk/release/app-arm64-v8a-release.apk` to `成品/AI-Fact-Check.apk`
   (`成品/` is a local folder for the APK and release-note drafts; the whole folder is kept out of git).
6. Check the signature (the SHA-256 in section 11).
7. Create a GitHub Release (tag `vX.Y.Z`). **Every release needs release notes, Chinese first and then English**, in the
   same format as the 1.0.1 release, matching the CHANGELOG. For security fixes, say what was fixed and what users should
   know, without details of how to attack it. **Don't attach the APK or any other file**: the Release has only the tag
   and the notes. The APK stays in `成品/` on this computer (it is not in git).
8. Before pushing to GitHub, check that there is no personal data (email addresses, local paths) and no keys. Never force push.

## 14. Licenses and privacy

- The app is licensed under the GPL-3.0 (or any later version) (`LICENSE`), because the bundled youtubedl-android and FFmpeg are GPL.
- The repository is public (https://github.com/NcdyCad/ai-fact-check). The APK isn't published on GitHub, but the GPL
  requires that anyone you give the APK to can get the matching source code: every version you hand out needs its tag
  (`vX.Y.Z`) on GitHub.
- When adding a library, model or online service, or upgrading one:
  1. Check first whether its license has special requirements (credit the authors, non-commercial only, provide the source…).
  2. Update `android/app/src/main/assets/licenses.txt` (shown by "ℹ️ About" in the app),
     `docs/THIRD_PARTY_NOTICES.md` and `docs/THIRD_PARTY_NOTICES.zh-TW.md`.
  3. If data goes somewhere new, update `docs/PRIVACY.md`, `docs/PRIVACY.zh-TW.md`
     and `about_privacy` in `android/i18n/*.txt` (12 languages).
- The SenseVoice model license requires crediting the source and authors and keeping the model name: don't rename "SenseVoice" in Settings.
- **Known license issue: Google ML Kit and the GPL** (written 2026-12; not legal advice):
  - ML Kit (`text-recognition-chinese`) is Google's proprietary software: binary only, no reverse engineering, and it is
    bundled in the APK.
  - youtubedl-android is a GPL-3.0 Java library that runs in the same program as the app. The GPL-3.0 requires the
    "Corresponding Source" of the whole combined program to be available under the GPL. ML Kit is not a "System Library"
    of the operating system and its source isn't available, so shipping both in one APK raises a compatibility concern.
  - We wrote the app's own code and could add an exception for it, but we don't hold the copyright of youtubedl-android or
    FFmpeg, so we can't add exceptions for them.
  - Current decision: keep ML Kit for now ("Also check video frames" is off by default). It doesn't block a release, but
    it should be dealt with later.
  - Possible fix: switch to open-source text recognition (for example PaddleOCR's ONNX models, Apache-2.0, which can run
    on the ONNX Runtime the app already bundles; or Tesseract, Apache-2.0). That removes the issue. Compare accuracy with
    `FrameEvalTest` before switching.
- Every document needs a Chinese and an English version: English is `*.md`, Chinese is `*.zh-TW.md`; the user guides are
  `docs/使用說明.txt` and `docs/User-Guide.txt`.
