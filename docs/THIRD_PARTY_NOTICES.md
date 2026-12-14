# Open-source components and licenses

[繁體中文](THIRD_PARTY_NOTICES.zh-TW.md)

Last updated: 2026-12-15 (1.0)

AI Fact Check itself is licensed under the **GNU GPL-3.0 (or any later version)**; see [LICENSE](../LICENSE).
The same information is in the app: ⚙ Settings → "ℹ️ About". It comes from `android/app/src/main/assets/licenses.txt`
(English, with the full license texts).

## What the licenses require of us

| Source | Requirement | What we do |
|---|---|---|
| youtubedl-android (GPL-3.0), FFmpeg (with x264 and others, GPL), readline, gdbm (GPL-3.0) | When the app is given to anyone: the whole app must be under a GPL-3.0-compatible license; recipients must be able to get the complete source code; the license text must be included; no further restrictions | The app is GPL-3.0; the full text is in `LICENSE` and in the app's "About". **The repository is private for now: before giving the APK to anyone, make the repository public or give them the source code too** |
| Apache-2.0 (sherpa-onnx, AndroidX, Material, Kotlin, OpenCC, Jackson, Apache Commons and others) | Include the license text; keep copyright and NOTICE statements | Full text and the Apache Commons NOTICE in the app's "About"; `assets/opencc/LICENSE` is OpenCC's own copy |
| MIT (ONNX Runtime, QuickJS) | Keep the copyright notice and license text | The app's "About" |
| PSF License (Python) | Keep PSF's copyright and license notice | The app's "About" |
| SenseVoice model (FunASR Model Open Source License Agreement v1.1) | When using or sharing it, **credit the source and authors** and **keep the model name**; no unjustified denigration; the license ends automatically if broken | "About" in the app and the user guides credit "SenseVoice (Tongyi Lab, Alibaba Group / FunAudioLLM)" with links; the model name is shown unchanged in Settings |
| Omnilingual ASR model (Apache-2.0) | Keep the license notice | "About" |
| Google ML Kit (ML Kit Terms of Service, Google APIs Terms of Service) | No reverse engineering (models included); ML Kit sends usage metrics to Google and users must be told as required by law; no suggestion of a partnership with or endorsement by Google | Covered in the [privacy policy](PRIVACY.md) and the app's "About"; the docs state there is no affiliation with Google |
| Google Fact Check Tools API (Google APIs Terms of Service) | The app needs a privacy policy; keys must not be embedded in open-source code; no permanent copies of returned content; don't remove source attributions | There is a [privacy policy](PRIVACY.md); users enter their own key, stored only on the phone; reports found stay with that one result, are not stored separately, and keep their source |
| FxTwitter (third-party service; code under MIT) | Only its public API is called; no license obligations | — |
| yt-dlp (Unlicense) | None (public-domain equivalent) | — |

Also:

- **When changing a version or adding a component**: check its license first, then update this file, the Chinese version
  and `assets/licenses.txt`.
- **GPL source code**: the programs bundled in youtubedl-android (yt-dlp, Python, FFmpeg and the libraries built by Termux)
  are not modified by us. Their source is at [youtubedl-android](https://github.com/JunkFood02/youtubedl-android) and
  [termux-packages](https://github.com/termux/termux-packages), as stated in "About".
- The two speech models are not in the APK. The ONNX versions converted by k2-fsa are downloaded from Hugging Face only
  when the user taps download in the app.

## Components included in the app

| Component | Version | License | Used for | Link |
|---|---|---|---|---|
| youtubedl-android (library, ffmpeg, common) | 0.18.1 | GPL-3.0 | Downloading videos, subtitles and audio | https://github.com/JunkFood02/youtubedl-android |
| └ yt-dlp | bundled, auto-updated every 3 days | Unlicense | Reading video sites | https://github.com/yt-dlp/yt-dlp |
| └ Python | 3.12 | PSF-2.0 | Runs yt-dlp | https://www.python.org |
| └ FFmpeg | 7.1 (with x264, x265, Xvid) | GPL | Converting, extracting video frames | https://ffmpeg.org |
| └ QuickJS | — | MIT | JavaScript needed by yt-dlp | https://bellard.org/quickjs/ |
| └ Libraries built by Termux (OpenSSL, SQLite, zlib, libffi, ncurses, readline, gdbm, libvpx, dav1d, opus, LAME and others) | — | Their own licenses (Apache-2.0, MIT, BSD, GPL, LGPL…) | Used by Python and FFmpeg | https://github.com/termux/termux-packages |
| sherpa-onnx | 2.0.4 | Apache-2.0 | On-device speech recognition | https://github.com/k2-fsa/sherpa-onnx |
| └ ONNX Runtime (statically linked) | — | MIT | Runs the models | https://github.com/microsoft/onnxruntime |
| Google ML Kit Text Recognition (Chinese) | 16.0.1 | ML Kit Terms of Service (not open source) | Reading text in video frames | https://developers.google.com/ml-kit/terms |
| └ Google Play services and Firebase support libraries | — | Android SDK License / Apache-2.0 | Needed by ML Kit | — |
| AndroidX (AppCompat, Activity, Fragment, Preference and others) | 1.7.1 and others | Apache-2.0 | User interface | https://developer.android.com/jetpack/androidx |
| Material Components for Android | 1.13.0 | Apache-2.0 | User interface | https://github.com/material-components/material-components-android |
| Kotlin standard library, kotlinx.coroutines | 2.1.21, 1.7.3 | Apache-2.0 | Programming language | https://kotlinlang.org |
| Jackson (core, databind, annotations) | 2.11.1 | Apache-2.0 | Used by youtubedl-android | https://github.com/FasterXML/jackson |
| Apache Commons IO, Commons Compress | 2.5, 1.12 | Apache-2.0 | Used by youtubedl-android | https://commons.apache.org |
| OpenCC dictionaries (STCharacters, STPhrases, TWVariants) | — | Apache-2.0 | Simplified → Taiwan Traditional Chinese | https://github.com/BYVoid/OpenCC |
| javax.inject, JetBrains annotations, JSpecify, Guava ListenableFuture, Error Prone annotations | — | Apache-2.0 | Used by other libraries | — |

## Models downloaded inside the app (not in the APK)

| Model | Author | License | Download (converted to ONNX int8 by k2-fsa) |
|---|---|---|---|
| SenseVoice Small (SenseVoice-Small) | Tongyi Lab, Alibaba Group (FunAudioLLM) | [FunASR Model Open Source License Agreement v1.1](https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE) | https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17 |
| Omnilingual ASR 300M (CTC) | Meta | Apache-2.0 | https://huggingface.co/csukuangfj/sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-int8-2025-11-12 |

The SenseVoice maintainers have clarified that commercial use is allowed when the model license is followed; section 3 is a
disclaimer, not a non-commercial restriction; section 2.2 (credit the source and authors, keep the model name) must be followed.

## Online services used (only when you use that feature)

| Service | Terms |
|---|---|
| FxTwitter (api.fxtwitter.com; code: [FxEmbed](https://github.com/FxEmbed/FxEmbed), MIT) | Third-party open-source service |
| X oEmbed (publish.x.com) | X's developer terms |
| Facebook embedded post page (facebook.com/plugins/post.php) | Facebook's terms |
| Google Fact Check Tools API | [Google APIs Terms of Service](https://developers.google.com/terms) |
| The AI apps and AI APIs the user picks (Anthropic, OpenAI, Google, Groq, Perplexity, OpenRouter, xAI, DeepSeek…), cloud transcription (Groq, OpenAI) | Each provider's own terms and privacy policy; the user's own account or key is used |

AI Fact Check is not affiliated with, sponsored by or endorsed by Google, X, Meta, Alibaba or any AI provider.
