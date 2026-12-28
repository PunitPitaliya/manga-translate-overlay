# Manga Translate Overlay (Native Android 14 APK)

Ultra-light **native Android floating overlay** (`minSdk 26`, `targetSdk 34` / Android 14 compliant) that translates **manga, manhwa, manhua, webtoons, and global comics** directly on top of **Brave `1.101.68`**, Mihon, Webtoon, Chrome, X, or any other Android app — **no `brave://extensions` or Brave Nightly needed**.

## Direct Download (`v1.3.0`)

- **Android 14 Floating Overlay APK:**
  https://raw.githubusercontent.com/PunitPitaliya/manga-translate-overlay/main/downloads/manga-translate-overlay.apk
- **Brave Extension CRX3 (`1.102+` / Nightly):**
  https://raw.githubusercontent.com/PunitPitaliya/manga-translate-overlay/main/downloads/brave-screen-translator.crx
- **Brave Extension ZIP (unpacked):**
  https://raw.githubusercontent.com/PunitPitaliya/manga-translate-overlay/main/downloads/brave-screen-translator.zip

## Always-On Smooth Auto-Translate (`v1.3.0`)

- **Zero screen pausing:** ALL `ImageReader` polling, `Bitmap` decoding/scaling, JPEG encoding, and cache lookups run off the UI thread on a dedicated `HandlerThread("CaptureWorker")` + separate HTTP thread, using `maxImages=3` and a **single persistent overlay view** toggled via `View.GONE` / `View.VISIBLE` (no `WindowManager` add/remove jank or FAB flash).
- **20-page instant scroll-back cache (`PageCache`):** remembers the past **20 translated pages** using exact **SHA-256** + perceptual **24×40 clean-artwork thumbnail matching** (`MAD ≤ 6.5`), so scrolling back up restores bubbles instantly with zero API call even when slightly offset.
- **Always translating until stopped:** single-tap on the green **`文A`** bubble forces an instant scan (never accidentally pauses); scrolling during an in-flight API call cancels the stale result and translates the new page next; HTTP `429`/transient errors back off briefly (`6s`/`2.5s`) and **auto-retry** without dropping the page. Pause or stop anytime via **long-press → Pause Auto-Translate / Stop Service** or the notification **Stop** button.
- **Touch pass-through overlay:** uses `FLAG_NOT_TOUCHABLE` so you swipe, scroll, and pinch-zoom right through translated bubbles inside Brave / Mihon / Webtoon.

## Supported Manga & Comic Source Languages (12)

- **East Asian (enabled by default):**
  - **Japanese (`ja`)** — vertical RTL & horizontal manga, furigana-aware
  - **Korean (`ko`)** — manhwa & vertical webtoons
  - **Chinese Simplified (`zh-CN`)** — Mainland manhua & webcomics
  - **Chinese Traditional (`zh-TW`)** — Taiwan & Hong Kong manhua (vertical RTL & horizontal)
- **Additional Comic & Manga Languages (1-tap toggle or Select All):**
  - **French (`fr`)** — *bande dessinée* / manfra
  - **Spanish (`es`)** — manga & cómic
  - **Italian (`it`)** — *fumetti* & manga
  - **Portuguese (`pt`)** — Brazilian/European comics & manga
  - **Thai (`th`)** — Thai webtoons & comics
  - **Indonesian (`id`)** — *komik* & webtoons
  - **Vietnamese (`vi`)** — *truyện tranh* & comics
  - **Russian (`ru`)** — manga & comics

Peeking at any translated bubble displays its dynamically sized language badge (`JA`, `KO`, `ZH-CN`, `ZH-TW`, `FR`, `ES`, `IT`, `PT`, `TH`, `ID`, `VI`, `RU`).

## Install & Setup

1. Download and install `downloads/manga-translate-overlay.apk` (updates right over v1.0.0 / v1.1.0; allow *Install unknown apps* if prompted).
2. Open **Manga Translate**:
   - Choose **Gemini Native** (default `gemini-3.5-flash-lite`, or `gemini-3.8-flash`) **or** **OpenAI-Compatible** (`gpt-4o-mini`, `gpt-4o`, OpenRouter, Groq, etc.).
   - Get a free-tier Gemini key at https://aistudio.google.com/apikey (stored privately on-device with `android:allowBackup="false"` and HTTPS-only networking).
   - Tap **Test API Connection**, pick your source comic languages (**East Asian** / **All** quick buttons), tune **Auto-Translate While Scrolling** if desired, then tap **Start Floating Overlay**.
3. Grant **Display over other apps**, allow **Notifications**, and approve screen capture (**Entire screen** or **Brave**).
4. Open **Brave** (or any manga app) and start scrolling — the green **`文A`** bubble updates each page automatically when you pause!

## Optimizations Built In

- **Zero external bloat (pure Android SDK Java):** no AndroidX, Compose, OkHttp, or Gradle dependencies — compiles directly via `aapt2` + `javac` + `d8` + `zipalign` + `apksigner`.
- **Android 14 (`API 34`) safe `mediaProjection` lifecycle:** `startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)` *before* `getMediaProjection()` and `registerCallback()` *before* `createVirtualDisplay()`. Reuses one `VirtualDisplay` + `ImageReader` across pages.
- **Row-stride-safe capture + JPEG 82% downscale:** configurable `1024px` / `1280px` / `1600px`.
- **SHA-256 12-page RAM LRU cache:** keyed by image hash + selected source languages + target language + provider + model.
- **Single-`Canvas` overlay + binary-search `StaticLayout` fit + dynamic badge chips:** positioned cleanly above Android's 3-button or gesture navigation bar via `WindowInsets`.

## Rebuild & Test

```bash
chmod +x build.sh
KEYSTORE_PASS=yourpass ./build.sh
```

Runs `MangaJsonParserTest` automatically before packaging `dist/manga-translate-overlay.apk`.
