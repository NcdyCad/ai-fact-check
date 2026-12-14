# Maintenance list

[繁體中文](MAINTENANCE.zh-TW.md)

Things that may need updating later, or that should be checked first when something suddenly breaks.
"Where to change it" gives file names and names in the code (line numbers change, so search for them).

Last updated: 2026-12-15 (1.0)

---

## 1. AI services (answers inside the app with the user's own API key)

Where to change it: `android/app/src/main/java/tw/v2t/app/AiClient.kt` → `enum class Llm`

| Service | API URL | Default model | Where to get a key |
|---|---|---|---|
| Claude (Anthropic) | https://api.anthropic.com/v1 | `claude-opus-5-5` | https://console.anthropic.com/settings/keys |
| ChatGPT (OpenAI) | https://api.openai.com/v1 | `gpt-5` | https://platform.openai.com/api-keys |
| Gemini (Google) | https://generativelanguage.googleapis.com/v1beta | `gemini-2.5-flash` | https://aistudio.google.com/apikey |
| Groq | https://api.groq.com/openai/v1 | `openai/gpt-oss-120b` | https://console.groq.com/keys |
| Perplexity | https://api.perplexity.ai | `sonar-pro` | https://www.perplexity.ai/account/api/keys |
| OpenRouter | https://openrouter.ai/api/v1 | `openrouter/auto` | https://openrouter.ai/keys |
| Grok (xAI) | https://api.x.ai/v1 | `grok-4` | https://console.x.ai |
| DeepSeek | https://api.deepseek.com/v1 | `deepseek-chat` | https://platform.deepseek.com/api_keys |

- **When a model is retired** (users see "model not found"):
  1. Change the default model to a new one.
  2. Add the old model name to `Llm.RETIRED`. Users whose settings still hold the old name are moved to the new default automatically.
- Example: Groq retired `groq/compound` on 2026-09-21; the default is now `openai/gpt-oss-120b`.
- Whether each service can search the web (`search`) and read images (`vision`) is set in the same place. Update it when a provider changes.
- How Claude refusals are handled when answering through the API: `AiClient.kt`, search for `REFUSED`.

## 2. Cloud transcription (videos without subtitles)

Where to change it: `Cfg.kt` → `enum class AsrProvider`

| Service | URL | Default model |
|---|---|---|
| Groq | https://api.groq.com/openai/v1 | `whisper-large-v3` |
| OpenAI | https://api.openai.com/v1 | `whisper-1` |

- When changing the model, update the explanation too: `asr_note` in `android/i18n/*.txt` mentions whisper-large-v3.

## 3. Download URLs of the on-device models

Where to change it: `LocalAsr.kt` → `enum class LocalModel`

| Model | Download location (Hugging Face) | File sizes |
|---|---|---|
| SenseVoice (Chinese, English, Japanese, Korean, Cantonese) | `huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17` | model.int8.onnx 239,233,841 bytes, tokens.txt 315,894 bytes |
| Omnilingual ASR 300M (1600+ languages) | `huggingface.co/csukuangfj/sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-int8-2025-11-12` | model.int8.onnx 365,352,120 bytes, tokens.txt 86,423 bytes |

- **The file sizes must match exactly** for the app to treat a download as complete. If the files on Hugging Face are replaced or the URL stops working, downloads keep failing or keep starting over: update the URL and the sizes.
- SenseVoice deliberately uses the 2024-07-17 version: with the current sherpa-onnx, the 2025-09-09 version breaks language detection and punctuation (tested).
- The sherpa-onnx library: `android/app/libs/sherpa-onnx-static-link-onnxruntime-2.0.4.aar`. After upgrading it, test both models again.

## 4. Video download engine (yt-dlp)

- Library: `io.github.junkfood02.youtubedl-android` in `android/app/build.gradle.kts` (library and ffmpeg, currently 0.18.1).
- The app updates yt-dlp (STABLE channel) automatically every 3 days. Where to change it: `Core.kt`, search for `updateYoutubeDL`.
- Advanced settings also has a manual update button ("Update the download engine").
- **When YouTube / Facebook videos suddenly can't be downloaded**:
  1. Update yt-dlp by hand in Advanced settings first.
  2. If that doesn't help, check whether there is a new version of youtubedl-android. New versions often change the bundled Python.
- Building with `-Pplay` turns off the automatic update (`SELF_UPDATE`), because Google Play doesn't allow it. The app isn't on Google Play, so this isn't used.

## 5. Post sources

- **X posts** (`Posts.kt`):
  - Main source: FxTwitter (a third-party open-source service, `https://api.fxtwitter.com/status/<id>`).
  - Fallback: X's official oEmbed (`https://publish.x.com/oembed`).
  - If FxTwitter ever shuts down, switch to another source or use oEmbed only.
- **Public Facebook posts** (`TextTools.kt` → `fbEmbedUrl`):
  - The full text is read from Facebook's official embedded post page (`https://www.facebook.com/plugins/post.php`).
  - This breaks most easily when Facebook changes its site.
- **Fact-check database** (`Posts.kt`):
  - Google Fact Check Tools API: `https://factchecktools.googleapis.com/v1alpha1/claims:search`.
  - It is v1alpha1, so Google may change it.
  - The how-to links to `https://console.cloud.google.com/apis/library/factchecktools.googleapis.com` (`SettingsActivity.kt`).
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
| Gradle | 8.13 | `android/gradlew` (Gradle Wrapper, downloads Gradle on first run); there is also a local `tools/gradle-8.13` (not in git) |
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

## 13. Release steps

1. Change the version: `versionCode` (add 1 each time) and `versionName` in `android/app/build.gradle.kts`.
2. Describe the changes at the top of `成品/使用說明.txt` and `成品/User-Guide.txt` (both Chinese and English).
3. Test and build (the project path contains Chinese characters, so on Windows run `subst V: <project folder>` first, then work in `V:\android`):
   ```
   gradlew testDebugUnitTest assembleRelease
   ```
4. Copy `android/app/build/outputs/apk/release/app-arm64-v8a-release.apk` to `成品/AI-Fact-Check.apk`.
5. Check the signature (the SHA-256 in section 11).
6. Create a private GitHub Release (tag `vX.Y.Z`, notes in Chinese and English). Use English-only names for the attachments:
   `AI-Fact-Check-X.Y.Z.apk`, `guide-zh-TW.txt`, `guide-en.txt`.

## 14. Licenses and privacy

- The app is licensed under the GPL-3.0 (or any later version) (`LICENSE`), because the bundled youtubedl-android and FFmpeg are GPL.
- **Before giving the APK to anyone**: make the repository public, or give them the source code too (a GPL requirement). Using it yourself has no such requirement.
- When adding a library, model or online service, or upgrading one:
  1. Check first whether its license has special requirements (credit the authors, non-commercial only, provide the source…).
  2. Update `android/app/src/main/assets/licenses.txt` (shown by "ℹ️ About" in the app),
     `docs/THIRD_PARTY_NOTICES.md` and `docs/THIRD_PARTY_NOTICES.zh-TW.md`.
  3. If data goes somewhere new, update `docs/PRIVACY.md`, `docs/PRIVACY.zh-TW.md`
     and `about_privacy` in `android/i18n/*.txt` (12 languages).
- The SenseVoice model license requires crediting the source and authors and keeping the model name: don't rename "SenseVoice" in Settings.
- Every document needs a Chinese and an English version: English is `*.md`, Chinese is `*.zh-TW.md`; the user guides are
  `成品/使用說明.txt` and `成品/User-Guide.txt`.
