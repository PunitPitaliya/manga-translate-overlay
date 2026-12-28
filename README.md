# Manga Translate Overlay (Native Android 14 APK)

Ultra-light **native Android floating overlay** (`minSdk 26`, `targetSdk 34` / Android 14 compliant) that translates **manga, manhwa, manhua, webtoons, and global comics** directly on top of **Brave `1.101.68`**, Mihon, Webtoon, Chrome, X, or any other Android app — **no `brave://extensions` or Brave Nightly needed**.

## Direct Download (`v1.4.0`)

- **Android 14 Floating Overlay APK:**
  https://raw.githubusercontent.com/PunitPitaliya/manga-translate-overlay/main/downloads/manga-translate-overlay.apk
- **Brave Extension CRX3 (`1.102+` / Nightly):**
  https://raw.githubusercontent.com/PunitPitaliya/manga-translate-overlay/main/downloads/brave-screen-translator.crx
- **Brave Extension ZIP (unpacked):**
  https://raw.githubusercontent.com/PunitPitaliya/manga-translate-overlay/main/downloads/brave-screen-translator.zip

## Precise Bubble Placement & Instant Scroll-Back (`v1.4.0`)

- **Exact full-screen alignment (zero cutout/nav drift):** sets `layoutInDisplayCutoutMode = ALWAYS` (API 30+; `SHORT_EDGES` API 28–29) + `setFitInsetsTypes(0)` and maps `[0..1000]` coordinates against the exact `MediaProjection` capture bounds minus `getLocationOnScreen`, re-checking window origin on draw.
- **Seamless opaque color matching (`ColorSampler`):** samples the dominant perimeter-ring median color (resists edge ink strokes) and renders **100% opaque** fills with high-contrast text (`#111319` / `#F8F9FC`) and shape-adaptive corners (`bubble` / `box` / `sfx`), eliminating raw text bleed-through.
- **Sharper detection & deduplication:** updated prompt enforces `[top, left, bottom, right]` ordering with full punctuation/furigana coverage, `MangaJsonParser` repairs swapped corners and deduplicates overlapping boxes (`IoU > 0.72`), and JPEG quality is raised to **88%**.
- **Shifted 20-page instant scroll-back cache (`PageCache`):** remembers the past **20 translated pages** using exact **SHA-256** + **24×40 perceptual matching with vertical shift tolerance** (`dy = -2..+2` rows, `MAD ≤ 8.5`) and repositions cached bubbles vertically to match your exact scroll stop — restoring cached pages as soon as you settle without waiting for the full settle timer or calling the API.
- **Zero screen pausing & always translating:** ALL `ImageReader` polling, `Bitmap` decoding/scaling, JPEG encoding, and cache lookups run off the UI thread on `HandlerThread("CaptureWorker")` + separate HTTP thread, using `maxImages=3`, a static-screen scaled-frame fallback (`lastCleanScaled`), and one persistent overlay view (`FLAG_NOT_TOUCHABLE` touch pass-through). Single-tap on green **`文A`** forces an instant scan; long-press or notification **Stop** pauses/stops.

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

1. Download and install `downloads/manga-translate-overlay.apk` (updates right over v1.0.0–v1.3.0 with the same signing key, keeping your saved API key and settings; allow *Install unknown apps* if prompted).
2. Open **Manga Translate**:
   - Choose **Gemini Native** (default `gemini-3.5-flash-lite`, or `gemini-3.8-flash`) **or** **OpenAI-Compatible** (`gpt-4o-mini`, `gpt-4o`, OpenRouter, Groq, etc.).
   - Get a free-tier Gemini key at https://aistudio.google.com/apikey (stored privately on-device with `android:allowBackup="false"` and HTTPS-only networking).
   - Tap **Test API Connection**, pick your source comic languages (**East Asian** / **All** quick buttons), tune **Auto-Translate While Scrolling** if desired, then tap **Start Floating Overlay**.
3. Grant **Display over other apps**, allow **Notifications**, and approve screen capture (**Entire screen** or **Brave**).
4. Open **Brave** (or any manga app) and start scrolling — the green **`文A`** bubble updates each page automatically when you pause!

## Optimizations Built In

- **Zero external bloat (pure Android SDK Java):** no AndroidX, Compose, OkHttp, or Gradle dependencies — compiles directly via `aapt2` + `javac` + `d8` + `zipalign` + `apksigner`.
- **Android 14 (`API 34`) safe `mediaProjection` lifecycle:** `startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)` *before* `getMediaProjection()` and `registerCallback()` *before* `createVirtualDisplay()`. Reuses one `VirtualDisplay` + `ImageReader` across pages.
- **Row-stride-safe capture + JPEG 88% downscale:** configurable `1024px` / `1280px` / `1600px`.
- **Two-tier 20-page RAM LRU cache:** SHA-256 exact match + vertically shift-tolerant `24×40` perceptual thumbnail match (`dy = -2..+2`), scoped by source languages, target language, provider, and model.
- **Single-`Canvas` overlay + binary-search `StaticLayout` fit + dynamic badge chips:** positioned cleanly above Android's 3-button or gesture navigation bar via `WindowInsets`.

## Rebuild & Test

```bash
chmod +x build.sh
KEYSTORE_PASS=yourpass ./build.sh
```

Runs `MangaJsonParserTest`, `ScrollDetectorTest`, `PageCacheTest`, and `ColorSamplerTest` automatically before packaging `dist/manga-translate-overlay.apk`.
