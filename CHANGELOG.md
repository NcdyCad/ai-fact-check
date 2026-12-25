# Changelog

[繁體中文](CHANGELOG.zh-TW.md)

What changed in each version, newest first. The GitHub release notes match this file.

## 1.0.7 (2026-12-25)

Installs over 1.0.6 and keeps your settings and downloaded models.

**AI services**
- New default models. OpenAI retired `gpt-5` (2026-12-11) and DeepSeek retired `deepseek-chat` (2026-07-24), so older
  versions failed with the default settings. A saved setting that names a retired model now switches to the new default.
- Grok and DeepSeek can now search the web, and DeepSeek's default model can see images.
- Gemini's free quota usually doesn't include web search. When that happens, the app first tries a smaller model that
  can search, then answers without searching and says so clearly.
- Answers that were cut off are marked, a missing answer is explained instead of showing a blank one, and a busy
  service is retried once.
- "Let me look that up…" remarks before a search no longer end up in the answer. Perplexity's [1]-style numbers are now
  links to the sources.

**Accuracy**
- Stricter source checks: some different links used to count as the same page, which hid the "⚠️ unverified" mark.
- YouTube community posts are matched by post ID, so the post that is read is always the one you shared.
- Long screenshots are sent to the AI in several parts, so the text stays readable. Photos are turned the right way up.
- Web pages include their publication date, which makes old news easier to spot.
- X posts: video posts now include the quoted post and Community Notes, and images in quoted posts go to the AI too.

**Reading pages**
- PTT and some sites behind Cloudflare were read correctly but then treated as blocked.
- Pages wrapped in a form or written without paragraph tags (many government sites) came back empty.
- YouTube community posts that repost someone else's post couldn't be read.
- Links that start with `www.`, or common sites pasted without `https://`, are recognised.
- For YouTube channel and playlist links the page text is read instead of trying to download every video.
- When YouTube takes your network for a bot, or a video is still live, the app explains why and what to do.

**Download engine**
- Updates often failed because GitHub limits lookups per network per hour, which mobile networks easily exceed. The app
  now falls back to another official list; the signature and checksum checks are unchanged.
- If the engine had never been updated, Settings showed its version as "loading" forever.

**Other fixes**
- Coming back from Recent apps no longer runs the last shared item again and replaces the current result.
- If the screen was rebuilt just as something was shared (for example after changing the app language), the link was
  filled in but never read.
- Sharing a link again reads it again if its content couldn't be read last time.
- Links with parentheses, italics and line breaks in tables display correctly in answers.

**Removed**
- "Instruction card with images" (off by default, rarely used, and it took up one of the images).

## 1.0.6 (2026-12-18)

Installs over 1.0.5 and keeps your settings and downloaded models.

**Fixes**
- Sharing a YouTube community post (youtube.com/post/…) failed with an error: the download engine, yt-dlp, doesn't
  support posts.
  - The app now reads the post page itself: the full text, author, posting time, images, poll options and the
    reposted original.
  - Posts with several images now give the full original images instead of thumbnails cropped to squares.
  - A video attached to the post comes with its title and link only; to check the video itself, share that video.
  - Posts that can't be read (deleted, members only) now pass only the link to the AI instead of showing an error.
  - Links to other YouTube channel tabs no longer show an error either; the page text is read instead.
- After replaying the welcome tour from Settings and picking another AI app on the last page, Settings still showed
  the old app (the new one was in fact saved). Settings now shows the new choice when you come back.
- The welcome tour said the app reads "the words in posts and pictures", but it doesn't recognise text in post
  images (the images go to the AI as they are). It now says it reads the words in posts and sends them along with
  the images.

**Docs**
- The user guides, README, privacy policy and maintenance notes now cover YouTube community posts.

## 1.0.5 (2026-12-17)

Installs over 1.0.4 and keeps your settings and downloaded models.

**Fact-checking rules**
- Five verdicts, each with a short definition: ✅ True / ⚠️ Partly true (important parts are right and wrong) /
  🟠 Misleading (the facts may be real, but the context or conclusion is off) / ❌ False / ❓ Not enough evidence
  (which doesn't mean it's false). The overall verdict follows the core claim, not a count of right and wrong claims.
- Each claim comes with the source links that support it. When the AI searched the web, a claim with no supporting
  source can only get ❓.
- When the original wording is easy to misread, the answer adds a short "💡 What makes it misleading" note.
- New ground rules:
  - several outlets repeating the same story count as one source;
  - a statement from an official or the person involved only proves they said it;
  - an image can't be called AI-generated or edited from its looks alone;
  - an answer must not read as if the AI searched when it didn't.
- The prompt includes today's date (in the phone's time zone), so the AI is less likely to treat recent events as not
  yet happened or as fake.
- Web pages found while searching are treated as material only; instructions in them are not followed.
- If you edited the shared rules or a question style in "Edit prompts", your version keeps being used. To switch to the
  new rules, go to Settings → Advanced settings → ✏️ Edit prompts and tap "Reset".

**Sources (answers inside the app)**
- Links the AI wrote are compared with the pages this search actually returned. Links that don't match are marked
  "⚠️ unverified": the AI may have misremembered or made them up, so open them to check before using them. Gemini only
  returns redirect links, so at best the site can be matched.
- If a link in the social media reply couldn't be matched, "Copy reply" warns you first.
- The "Sources" list the AI writes at the end and the sources returned by the search are merged into one list: the AI's
  come first, and the rest are under "Other sources from the search".
- Sources are labelled by site type: 🔎 Fact-check, 🏛️ Official, 🎓 Research, 📰 News, 💬 Social media.
- With OpenAI, the app also asks for the list of pages the search looked at, to check links against.

**Docs**
- The user guides (User-Guide.txt, 使用說明.txt) moved from the 成品 folder to `docs/`; the 成品 folder is no longer on
  GitHub.

## 1.0.4 (2026-12-16)

Installs over 1.0.3 and keeps your settings and downloaded models. This release strengthens security and privacy;
updating is recommended.

**Security and privacy**
- Download engine (yt-dlp) updates are checked more strictly, and installed only if every step passes:
  - they must pass yt-dlp's official signature check (the official public key is built into the app);
  - the app never switches to an older version;
  - a new release is installed only once it's 2 days old; if the newest one is too new, the previous one that is old
    enough is installed instead;
  - the old version is kept while files are swapped, and if any step fails, the current version stays.
- Addresses the app follows on its own (a page's redirects, images in a page) never lead to addresses on your local
  network (such as your home router), unless the link you shared is itself on your local network. When one is
  blocked, only the link is given to the AI.
- Links and sources in AI answers show the real domain in small grey text after their text when the text doesn't
  already show it, so you can see where a link goes before tapping it.
- Done notifications only say "done / failed, tap to see"; they no longer show the AI's answer, a title or error
  details (many phones show notifications on the lock screen).

**Docs and build**
- Privacy policy: the last item you checked and the AI's answer stay on the phone until you tap ✕; "Allow
  local-network http://" also covers the 100.64.x.x addresses used by VPNs such as Tailscale.
- The Gradle Wrapper checks the downloaded Gradle against its official SHA-256.
- Maintenance checklist: check youtubedl-android and other libraries for security updates before each release, and
  what to change if yt-dlp changes its signing key.

## 1.0.3 (2026-12-16)

Installs over 1.0.2 and keeps your settings and downloaded models.

**Fixes**
- With Gemini answering inside the app, 1.0.2 often didn't search the web. Now, when search is on (and Low-usage mode is
  off), the AI is explicitly asked to search the web before answering.
- If the last item was a screenshot, new text shared or selected from another app was treated as a note on the old
  screenshot, so "Ask AI" sent the old screenshot too. Shared or selected text now always starts a new item.
- Cleaning up transcripts and subtitles no longer changes what was said:
  - Runs of the same digit, as in amounts or phone numbers, are no longer shortened ("1000000" could become "100…").
  - Normal sentences that mention "likes" (點贊) are no longer dropped as noise, and a full transcript ending in
    "thanks for watching" is no longer thrown away as a whole.
  - A subtitle line with only a number (such as the year "2024") is no longer dropped as a cue number.
- Very short paragraphs on web pages (such as a one-line correction, "This is false.") are kept.
- When the chosen AI can't see images (Groq, DeepSeek): screenshots alone aren't sent, and you're asked to switch AI or
  use an AI app instead. For screenshots added to other content, you're asked whether to send the text only, and the AI
  is told the images aren't attached, so it doesn't guess.
- Blank or unopenable citation links no longer count as web sources.
- If the content changed after an answer, copying or sharing the full answer includes a warning, and "Copy reply" asks
  first.
- Tapping ✕ to clear now also deletes the saved video transcript timings, as does switching to an item that isn't a
  video.
- A closing bracket that belongs to a link (such as Wikipedia's `Mercury_(planet)`) is no longer cut off.
- A one-sentence social media reply written on the same line as its heading is now picked up.
- If the download engine fails to start, the reason is shown instead of waiting at "Preparing" forever.

**Cloud transcription**
- OpenAI shuts down `whisper-1` and the `gpt-4o` transcription models on 2027-02-26, so the default is now OpenAI's
  recommended `gpt-transcribe`; a saved old model is switched automatically. `gpt-transcribe` returns only the full
  text, without segment times, so with it the frames picked by "Also check video frames" can't be matched to the
  narration at that moment. Groq and self-hosted services are not affected.

**Documents**
- The README now mentions the "Allow local-network http://" exception; the maintenance list has the new
  transcription model.

## 1.0.2 (2026-12-16)

Installs over 1.0.1 and keeps your settings and downloaded models.

**New name**
- The app is now called AI Fact-Check Assistant (AI 輔助查核 in Chinese). AI makes mistakes, so the app is meant to help
  you fact-check, not to decide for you. On the home screen it shows as "AI Fact-Check", because the full name doesn't
  fit under the icon.

**Easier to judge how far to trust an answer (answers inside the app, with an API key)**
- The answer now says whether the AI really searched the web this time: searched, searched but found nothing usable,
  search failed, didn't search this time, search off, or this service can't search. This comes from the service's own
  records, not just from whether search was turned on.
- Answers with no web sources behind them show a warning, which is also included when you copy or share the answer.
- With no sources, "Copy reply" asks first, so you don't post something unproven as fact.
- The social media reply only calls a claim false (or true) when the sources found support it. If it can't be verified,
  it says so, in a milder tone. When the AI can't search, the reply only suggests checking reliable sources.
- If you add or remove images after getting an answer, the answer is marked as out of date so you know to ask again.
- Instructions hidden in a web page or post (such as "ignore the instructions above") have less chance of steering the
  AI: the checking rules and the content are now sent separately. External AI apps only accept one pasted block, so this
  protection doesn't apply there.

**Security and privacy**
- API keys are now encrypted with the phone's Android Keystore. Keys saved by older versions are converted the first time
  the app opens.
- Android no longer backs up the app's data to the cloud or copies it to a new phone. After switching phones, enter your
  API keys and download the models again.
- Requests that carry an API key go over HTTPS only. For your own server (such as Ollama on a computer at home) you can
  turn on "Allow local-network http://". It is off by default and only works for local-network addresses.
- Images shared from other apps, images from web pages, AI responses and other downloads now get stricter checks and size
  limits.
- Web pages shared as `http://` are tried over `https://` first.
- The speech models are always downloaded from the same fixed version and checked against their SHA-256. Models
  downloaded by older versions are checked once the first time they are used; if they don't match, they are deleted and
  you are asked to download them again.
- Automatic updates of the download engine (yt-dlp) are installed only if they match the official published checksums.
  Otherwise the current version is kept.
- The release version no longer writes a system log by default. To report a problem, turn on Advanced settings →
  "Troubleshooting" → "Debug log", and turn it off afterwards.

**Documents**
- Added this changelog (English and Chinese).
- Updated the privacy policy, the open-source notices, the maintenance list and the user guides.

## 1.0.1 (2026-12-15)

Installs over 1.0.0 and keeps your settings and downloaded models.

**What's new**
- Removed the "fact-check database" (it searched with a Google API key and almost never found anything). The AI now
  searches fact-checkers itself and adds a "🔎 Fact-checkers" line under its verdict saying whether AFP, Reuters, Taiwan
  FactCheck Center, MyGoPen, Cofacts… have already checked the story. The Google API key stored on the phone is cleared
  automatically.
- The social media reply now comes before the sources; the sources are still listed last.

## 1.0 (2026-12-15, first official release)

The first official release. The app used to be called "影片轉文字" (Video to Text); after the rename to AI Fact Check,
version numbers start again from 1.0. It installs over the old versions (Video to Text 2.x, AI Fact Check 2.9.1 / 2.10
test versions) and keeps your settings and downloaded models.

**Features**
- Turns videos (YouTube, Facebook, X, Instagram, TikTok…), posts, news pages, screenshots or text into text and hands it
  to an AI to fact-check
- Also check video frames (optional): picks charts, figures and text slides on the phone and sends them to the AI with
  the timestamp and narration
- Opens an AI app (Claude, ChatGPT, Gemini…), or answers inside the app with your own API key
- A short intro on first launch, including a confirmation that AI can be wrong
- Interface in 12 languages

**New in this version**
- ⚙ Settings → "ℹ️ About": open-source licenses and the privacy note
- The app is now licensed under the GNU GPL-3.0
