# AI Fact-Check Assistant

[繁體中文](README.zh-TW.md)

An Android app that turns videos (YouTube, Facebook, X, Instagram, TikTok…), social media posts, news pages,
screenshots or plain text into text, then hands it to an AI (Claude, ChatGPT, Gemini…) to **help you fact-check it**.
The interface is available in 12 languages.

AI makes mistakes and can even invent sources. This app is an assistant: answers show whether the AI really searched the
web and found sources. For anything important, open the sources and check them yourself instead of relying on the verdict.

- **Download:** no APK is provided on GitHub. Build it yourself from the source code (see [Building](#building)). It runs on
  64-bit phones with Android 7.0 or later.
- **User guide:** [English](docs/User-Guide.txt) · [繁體中文](docs/使用說明.txt)
- **Current version:** 1.0.6 (1.0.0 was the first official release). What changed in each version: [changelog](CHANGELOG.md).
- **Names:** AI Fact-Check Assistant (AI 輔助查核 in Chinese) since 1.0.2; AI Fact Check in 1.0–1.0.1; Video to Text
  (影片轉文字) in versions 2.x. The package name `tw.v2t.app` has never changed and the version code keeps increasing,
  so a new version installs over an old one and keeps its settings.

## Features

- **Videos.**
  - Subtitles are used when the video has them.
  - Otherwise the audio is transcribed, either in the cloud (Whisper) or on the phone (SenseVoice / Omnilingual ASR).
- **Web pages and public Facebook posts.**
  - The app extracts the text, author, date and images.
  - When a site blocks bots or requires a login, only the link is passed on.
- **X posts.**
  - Full text, images, quoted posts and Community Notes come from FxTwitter, an open-source service.
  - X's official oEmbed can be used instead.
- **YouTube community posts.**
  - The text, author, images, poll options and reposted original are read from the post page (yt-dlp doesn't support posts).
- **Video frames** (optional, off by default).
  - The phone picks frames that look like charts, data boxes or text cards. Each frame is sent to the AI with its timestamp and what the narrator said at that moment.
  - Text on screen is read first with Google ML Kit text recognition (Chinese and English). It runs offline, on the phone, and needs no API key.
  - Tested with 4 frames per video: 91% of the frames that should be picked were picked on the 14 tuning videos (16% wrong picks), and 77% on 7 new videos (12% wrong picks).
  - Tapping a thumbnail opens it full screen in the app (pinch to zoom, swipe between images).
- **Sharing to AI apps.**
  - The app respects each app's image limit per message: 20 for Claude, 10 for the others.
  - Gemini drops the text when it receives images, so the app reminds the user to paste the full text, which is already on the clipboard.
- **Asking the AI.** Open an AI app, or get the answer inside the app with your own API key.
- **How far to trust the answer** (answers inside the app). The app reads the service's own records to show whether the
  AI really searched the web and found sources. Without sources the answer shows a warning, and copying the social media
  reply asks for confirmation first. If images are added or removed after the answer, it is marked as out of date.
- **Source checks** (answers inside the app). Links the AI wrote are compared with the pages the search actually
  returned; links that don't match are marked "⚠️ unverified". The AI's source list and the search's sources are merged
  into one list, labelled by type (fact-check, official, research, news, social media).
- **Prompt protection** (answers inside the app). The checking rules go in the system field and the content is wrapped
  in random markers, which makes it harder for instructions hidden in a page or post to steer the AI (it can't be
  guaranteed). **External AI apps only accept one pasted block, so the rules and the content can't be kept apart there
  and this protection doesn't apply.**
- **First-run intro.** New installs get a short four-page intro: language, what the app does, how to use it, and which AI app and speech model to set up. Users must confirm that AI can be wrong. The intro can be skipped and reopened from Settings.
- **Fact-checkers.** The prompt asks the AI to search fact-checking organizations itself and report, under its verdict, whether they have already checked the story.
- **Verdicts.** Five, each with a short definition: ✅ true, ⚠️ partly true, 🟠 misleading, ❌ false, ❓ not enough
  evidence. Each claim comes with its own source links, and the prompt includes today's date.
- **Custom prompts.** Prompts can be edited, and the answer can end with a ready-made social media reply in a tone you choose.

## Privacy

The app has no server of its own and collects nothing. Content goes only to the services the user chooses
(AI apps or APIs, cloud transcription, FxTwitter). API keys stay on the phone, encrypted with the Android Keystore and
left out of cloud backups, and requests that carry a key go over HTTPS only (the one exception: for a self-hosted service you can turn on
"Allow local-network http://" in Advanced settings; it is off by default and works only for local-network addresses).
Google ML Kit text recognition sends usage statistics (no images or text) to Google.
Details: [Privacy policy](docs/PRIVACY.md).

## License

AI Fact-Check Assistant is free software, licensed under the **GNU General Public License v3.0 or later** ([LICENSE](LICENSE)).
It has to be: the bundled youtubedl-android and FFmpeg are GPL.

- You may use, modify and share it. When you share the app (modified or not), you must also provide its source code under the same license.
- The source code is public on GitHub, and every release has a matching tag.
- Third-party components, models and their licenses: [docs/THIRD_PARTY_NOTICES.md](docs/THIRD_PARTY_NOTICES.md).
  The same list, with the full license texts, is in the app under ⚙ Settings → "ℹ️ About".
- AI Fact-Check Assistant is not affiliated with Google, X, Meta, Alibaba or any AI provider.

## Project layout

```
android/               Android app (Kotlin)
  app/src/main/        source code and resources
    assets/licenses.txt  open-source notices and license texts shown in "About"
  app/src/test/        unit tests (including FrameEvalTest for tuning the video-frame picker)
  app/src/androidTest/ FrameDump: dumps sampled frames and OCR results on a device, for tuning
  app/libs/            sherpa-onnx (on-device speech recognition, Apache-2.0)
  i18n/                strings for 12 languages; run gen.py to generate res/values-*/strings.xml
  gradlew              Gradle Wrapper
docs/                  user guides (User-Guide.txt, 使用說明.txt), maintenance list, privacy policy, third-party notices
                       (English and Chinese)
LICENSE                GNU GPL v3
```

## Building

Requirements: JDK 17 and the Android SDK (compileSdk 36). The Gradle Wrapper downloads Gradle 8.13.

1. **Signing.** Copy `android/keystore.properties.example` to `android/keystore.properties` and fill in your keystore details. Without this file the build still works, but the release APK is unsigned and can't be installed on a phone.
   An APK signed with your own key can't be installed over one signed with a different key: uninstall that one first.
2. **Strings.** After editing `android/i18n/*.txt`, run `python android/i18n/gen.py`.
3. **Build and test:**

   ```
   cd android
   ./gradlew testReleaseUnitTest assembleRelease
   ```

   (On Windows: `gradlew testReleaseUnitTest assembleRelease`.)

   The APKs are written to `android/app/build/outputs/apk/release/`:
   - arm64-v8a is for phones.
   - x86_64 is for testing on an emulator.

> Some tools fail when the project path contains non-ASCII characters. On Windows, run `subst V: <project folder>` first and build from `V:\android`.

Maintainers: see [docs/MAINTENANCE.md](docs/MAINTENANCE.md) for model download URLs, default models, third-party services, the signing key and release steps.
