# Privacy Policy: AI Fact-Check Assistant

[繁體中文](PRIVACY.zh-TW.md)

Last updated: 2026-12-16 (1.0.4)

AI Fact-Check Assistant (formerly AI Fact Check) is an Android app that turns videos, posts, web pages, screenshots or text
into text and hands it to an AI to help you fact-check it. This document explains where data goes.

## In short

- The app has **no server of its own**. The developer does not collect, receive or store any of your data.
- No account, no ads, and no tracking or analytics in the app's own code.
- What you check is sent only to the services that the feature you use needs (see the table below).
- One thing to be aware of: Google ML Kit (on-device text recognition) sends **usage statistics** to Google (see below).

## What stays on your phone

- Settings, API keys, and the prompts and reply tones you saved.
  API keys are encrypted with the phone's Android Keystore before they are stored (since 1.0.2; keys saved by older
  versions are converted the first time the app opens).
- The last item you checked and the AI's answer (text, screenshots, video frames, transcripts), in the app's own storage
  and cache. It stays there so you can pick up where you left off the next time you open the app; tap ✕ at the top
  right of the result to delete it. Checking something new replaces it.
- Downloaded transcription models.

Uninstalling the app deletes all of this.
Since 1.0.2, the app's data is **not** backed up to the cloud by Android, and it is not copied over when you move to a new
phone. On a new phone, enter your API keys again and download the models again.

### Debug log

Advanced settings → "Troubleshooting" has a "Debug log" switch, **off by default**.
When it is on, the app writes each step to Android's system log (logcat), including the links or text you enter, to help
when reporting a problem. Tools with log access on the same phone (such as adb on a connected computer) can read it.
Turn it off when you are done. With it off, the release version writes no processing log at all.

## When, what, and to whom

| When | What is sent | To whom |
|---|---|---|
| You share or paste a video link | The link; the app downloads subtitles and audio (and the video, with "Also check video frames" on) | The video site (YouTube, Facebook…), through yt-dlp |
| A video has no subtitles and cloud transcription is set up | The video's audio | The transcription service you chose (Groq, OpenAI or your own server), with your key |
| You paste a web page, Facebook post or YouTube post link | An ordinary page request | That website, Facebook's embedded post page, or the YouTube post page |
| You check an X post | The post's link / ID | FxTwitter (api.fxtwitter.com, a third-party open-source service); X's official oEmbed if you turn FxTwitter off in Advanced settings |
| "Open the AI app", then "Ask …" | The content and images | The AI app you chose, under your account there |
| "Right here, using your own API key" | The content and images | The AI service you chose, with your key; it bills you directly. Always over HTTPS (see "Self-hosted services" below) |
| Downloading a transcription model | An ordinary download request (a fixed version, checked against its SHA-256 after download) | Hugging Face |
| Updating the download engine (automatically every 3 days, or by hand) | An ordinary request (installed only if it passes yt-dlp's official signature and checksum checks, is newer than the current version, and has been out for at least 2 days) | GitHub (yt-dlp releases) |
| "Also check video frames" reads the text in frames | Usage statistics (no frames, no text) | Google (ML Kit) |

Each of these services has its own privacy policy. When the app calls an API, its User-Agent is
`AIFactCheck/<version> (Android)`, which contains no personal data.
When you share a web page that starts with `http://`, the app tries `https://` first and falls back to the original link.
Addresses the app follows on its own (a page's redirects, images in a page) never lead to addresses on your local
network (such as your home router), unless the link you shared is itself on your local network.

### Self-hosted services (LAN http)

Requests that carry an API key (AI answers, cloud transcription, the connection test) go over HTTPS only.
If you run a service on a computer at home (such as Ollama), you can turn on "Allow local-network http://" after choosing
"Other (OpenAI-compatible)" as the AI service or the cloud transcription service.
It is **off by default** and only works for private IP addresses (such as 192.168.x.x or 10.x.x.x), the 100.64.0.0/10
addresses used by VPNs such as Tailscale, and the phone itself.
Your key and content then travel unencrypted over your local network.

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
| Notifications, foreground service | To show progress while a long video is processed in the background, and to tell you when it's done (notifications never show what you checked or the AI's answer) |
| Wake lock | To keep the phone from sleeping while it works |

The app does not read your contacts, location or photo library (it only gets the images you pick or share into it).

## Children

The app is not designed for children.

## Changes

If this policy changes, this file will be updated and the change noted in the app's release notes.

## Contact

Through the project on GitHub: https://github.com/NcdyCad/ai-fact-check
