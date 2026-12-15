# AI Fact Check

[繁體中文](README.zh-TW.md)

An Android app that turns videos (YouTube, Facebook, X, Instagram, TikTok…), social media posts, news pages,
screenshots or plain text into text, then hands it to an AI (Claude, ChatGPT, Gemini…) to fact-check it.
The interface is available in 12 languages.

- **Download:** the APK is attached to the [Releases](../../releases). It needs a 64-bit phone running Android 7.0 or later.
- **User guide:** [English](成品/User-Guide.txt) · [繁體中文](成品/使用說明.txt)
- **Current version:** 1.0.1 (1.0.0 was the first official release).
- **Former name:** Video to Text (影片轉文字), versions 2.x. The package name `tw.v2t.app` is unchanged and the version
  code keeps increasing, so 1.0 installs over the old versions and keeps their settings.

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
- **Video frames** (optional, off by default).
  - The phone picks frames that look like charts, data boxes or text cards. Each frame is sent to the AI with its timestamp and what the narrator said at that moment.
  - Text on screen is read first with Google ML Kit text recognition (Chinese and English). It runs offline, on the phone, and needs no API key.
  - Tested with 4 frames per video: 91% of the frames that should be picked were picked on the 14 tuning videos (16% wrong picks), and 77% on 7 new videos (12% wrong picks).
  - Tapping a thumbnail opens it full screen in the app (pinch to zoom, swipe between images).
- **Sharing to AI apps.**
  - The app respects each app's image limit per message: 20 for Claude, 10 for the others.
  - Gemini drops the text when it receives images, so the app reminds the user to paste the full text, which is already on the clipboard.
- **Asking the AI.** Open an AI app, or get the answer inside the app with your own API key.
- **First-run intro.** New installs get a short four-page intro: language, what the app does, how to use it, and which AI app and speech model to set up. Users must confirm that AI can be wrong. The intro can be skipped and reopened from Settings.
- **Fact-checkers.** The prompt asks the AI to search fact-checking organizations itself and report, under its verdict, whether they have already checked the story.
- **Custom prompts.** Prompts can be edited, and the answer can end with a ready-made social media reply in a tone you choose.

## Privacy

The app has no server of its own and collects nothing. Content goes only to the services the user chooses
(AI apps or APIs, cloud transcription, FxTwitter), and API keys stay on the phone.
Google ML Kit text recognition sends usage statistics (no images or text) to Google.
Details: [Privacy policy](docs/PRIVACY.md).

## License

AI Fact Check is free software, licensed under the **GNU General Public License v3.0 or later** ([LICENSE](LICENSE)).
It has to be: the bundled youtubedl-android and FFmpeg are GPL.

- You may use, modify and share it. When you share the app (modified or not), you must also provide its source code under the same license.
- The repository is private for now. **Before giving the APK to anyone, make the repository public or give them the source code too.**
- Third-party components, models and their licenses: [docs/THIRD_PARTY_NOTICES.md](docs/THIRD_PARTY_NOTICES.md).
  The same list, with the full license texts, is in the app under ⚙ Settings → "ℹ️ About".
- AI Fact Check is not affiliated with Google, X, Meta, Alibaba or any AI provider.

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
docs/                  maintenance list, privacy policy, third-party notices (English and Chinese)
成品/                  user guides (使用說明.txt in Chinese, User-Guide.txt in English); the APK goes here too, but not in git
LICENSE                GNU GPL v3
```

## Building

Requirements: JDK 17 and the Android SDK (compileSdk 36). The Gradle Wrapper downloads Gradle 8.13.

1. **Signing.** Copy `android/keystore.properties.example` to `android/keystore.properties` and fill in your keystore details. Without this file the build still works, but the release APK is unsigned.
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
