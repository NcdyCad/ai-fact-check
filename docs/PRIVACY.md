# Privacy Policy: AI Fact Check

[繁體中文](PRIVACY.zh-TW.md)

Last updated: 2026-12-15 (1.0)

AI Fact Check is an Android app that turns videos, posts, web pages, screenshots or text into text and hands it to an AI
to fact-check. This document explains where data goes.

## In short

- The app has **no server of its own**. The developer does not collect, receive or store any of your data.
- No account, no ads, and no tracking or analytics in the app's own code.
- What you check is sent only to the services that the feature you use needs (see the table below).
- One thing to be aware of: Google ML Kit (on-device text recognition) sends **usage statistics** to Google (see below).

## What stays on your phone

- Settings, API keys, and the prompts and reply tones you saved.
- The content being worked on (text, screenshots, video frames, transcripts), in the app's own storage and cache.
- Downloaded transcription models.

Uninstalling the app deletes all of this.
If Android backup is turned on, Android may back up the app's settings (including API keys) to your own Google account.

## When, what, and to whom

| When | What is sent | To whom |
|---|---|---|
| You share or paste a video link | The link; the app downloads subtitles and audio (and the video, with "Also check video frames" on) | The video site (YouTube, Facebook…), through yt-dlp |
| A video has no subtitles and cloud transcription is set up | The video's audio | The transcription service you chose (Groq, OpenAI or your own server), with your key |
| You paste a web page or Facebook post link | An ordinary page request | That website, or Facebook's embedded post page |
| You check an X post | The post's link / ID | FxTwitter (api.fxtwitter.com, a third-party open-source service); X's official oEmbed if you turn FxTwitter off in Advanced settings |
| "Search the fact-check database" is on | A few key claims or the title | Google Fact Check Tools API, with your key. If an AI API key is set, the full text first goes to that AI service to pick the key claims |
| "Open the AI app", then "Ask …" | The content and images | The AI app you chose, under your account there |
| "Right here, using your own API key" | The content and images | The AI service you chose, with your key; it bills you directly |
| Downloading a transcription model | An ordinary download request | Hugging Face |
| Updating the download engine (automatically every 3 days, or by hand) | An ordinary request | GitHub (yt-dlp releases) |
| "Also check video frames" reads the text in frames | Usage statistics (no frames, no text) | Google (ML Kit) |

Each of these services has its own privacy policy. When the app calls an API, its User-Agent is
`AIFactCheck/<version> (Android)`, which contains no personal data.

## Google ML Kit

"Also check video frames" uses Google ML Kit to read the text in frames on the phone. According to Google, **the frames and
the recognized text are not sent to Google**. ML Kit does send statistics about performance and usage to Google: device
information (model, Android version), app information (package name, version), a per-installation identifier that is not
meant to identify the user or the device, performance metrics (such as latency), API configuration, event types and error
codes. Google uses them for diagnostics and usage analytics, sends them encrypted over HTTPS, and does not pass them on to
third parties. See the [ML Kit Terms of Service](https://developers.google.com/ml-kit/terms) and
[ML Kit data disclosure](https://developers.google.com/ml-kit/android-data-disclosure).
Text recognition is not used unless "Also check video frames" is on.

## Clipboard

When you tap "Ask …", the app copies the content to the clipboard so you can paste it in the AI app. The app reads the
clipboard only when you tap "Paste".

## Permissions

| Permission | Why |
|---|---|
| Internet | Everything in the table above |
| Network state | To warn you before downloading video frames on mobile data |
| Notifications, foreground service | To show progress while a long video is processed in the background, and to tell you when it's done |
| Wake lock | To keep the phone from sleeping while it works |

The app does not read your contacts, location or photo library (it only gets the images you pick or share into it).

## Children

The app is not designed for children.

## Changes

If this policy changes, this file will be updated and the change noted in the app's release notes.

## Contact

Through the project on GitHub: https://github.com/NcdyCad/ai-fact-check
