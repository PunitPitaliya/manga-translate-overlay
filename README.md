# Manga Translate Overlay (Native Android 14/15 APK + Play Store AAB)

Native Android floating overlay (`minSdk 26`, **`targetSdk 35`**, `arm64-v8a`) that translates **manga, manhwa, manhua, webtoons, and global comics** directly on top of **Brave**, Mihon, Webtoon, Chrome, X, or any other Android app.

## Direct Download (`v2.2.1`)

- **Android 14/15 APK (`arm64-v8a`, `58,727,065` bytes):**
  https://raw.githubusercontent.com/PunitPitaliya/manga-translate-overlay/main/downloads/manga-translate-overlay.apk
  SHA-256: `929530a51e9a0b261adc789cc4df81c459a45d9800b4f7deae0a68c2cee369ec`
- **Google Play Store Bundle (`.aab`, `29,272,587` bytes):**
  https://raw.githubusercontent.com/PunitPitaliya/manga-translate-overlay/main/downloads/manga-translate-overlay.aab
  SHA-256: `612b8885f65e1a76908459ab80272c6f74b4c5a65b19e3c4b24fccdf3cc5a2b4`
- **Privacy Policy (for Play Console listing):**
  [PRIVACY_POLICY.md](PRIVACY_POLICY.md)
- **Brave Extension CRX3 (`1.102+` / Nightly):**
  https://raw.githubusercontent.com/PunitPitaliya/manga-translate-overlay/main/downloads/brave-screen-translator.crx
- **Brave Extension ZIP (unpacked):**
  https://raw.githubusercontent.com/PunitPitaliya/manga-translate-overlay/main/downloads/brave-screen-translator.zip

Installs right over `v1.0.0–v2.2.0` using the same signing key (`29af0e93...e97b2`), preserving your saved API key and settings.

## What's New in `v2.2.1` (Critical Offline Mode Hotfix)
- **Declared optional OpenCL / VNDK native libraries in `AndroidManifest.xml`** (`libvndksupport.so`, `libOpenCL.so`) required by LiteRT-LM on Android 12–15, plus `android:largeHeap="true"`.
- **Automatic GPU→CPU fallback on first inference (`LocalLlmTranslator`):** handles LiteRT-LM issue #1860 where `Engine.initialize()` succeeds on GPU and `sendMessage()` fails later with missing OpenCL — closes GPU engine once, retries on CPU automatically, and remembers the fallback for the session.
- **Improved Qwen3 non-thinking output:** passes `enable_thinking=false` directly to `sendMessage(prompt, extraContext)`, sets `ThinkingConfig(false, 0)`, raises `maxOutputToken` to `1024`, and reports channel sizes on empty replies.
- **No more toast-cancelled offline jobs (`OverlayService`):** manual taps are never auto-cancelled, and auto-scroll ignores bottom-screen toast luminance changes while the offline LLM runs.
- **Hardened ML Kit fallback & diagnostics:** raised pack-query (`10s`) and translate (`20s`) timeouts, throws real errors instead of caching raw text when all translations fail, and shows a full diagnostic dialog if `Test Offline Translation` fails.

## Previous Highlights (`v2.2.0`)

### 1. Massive Language Expansion (30 Source × 52 Target) + Devanagari Offline OCR
- **30 source languages** (up from 12): East Asian (`ja`, `ko`, `zh-CN`, `zh-TW`), English & European (`en`, `de`, `fr`, `es`, `it`, `pt`, `pl`, `tr`, `nl`, `sv`, `cs`), Southeast Asian (`th`, `id`, `vi`, `ms`, `tl`), Indian & South Asian (`hi`, `mr`, `bn`, `ta`, `te`, `ur`), and Slavic & Middle Eastern (`ru`, `uk`, `ar`, `fa`).
- **52 target languages** (up from 18): English + 12 Indian languages (`Hindi`, `Bengali`, `Telugu`, `Marathi`, `Tamil`, `Gujarati`, `Kannada`, `Malayalam`, `Punjabi`, `Urdu`, `Odia`, `Nepali`), 9 East/SEA languages, 23 European languages, and 7 MENA/African/other languages (`Arabic`, `Persian`, `Hebrew`, `Swahili`, `Georgian`, `Icelandic`, `Welsh`).
- **Bundled Devanagari OCR (`com.google.mlkit:text-recognition-devanagari:16.0.1`):** reads **Hindi & Marathi** comics completely offline alongside Japanese, Korean, Chinese (Simplified/Traditional), and 15 Latin languages (21 of 30 source languages offline).
- **New `JP Only` preset chip** alongside `East Asian (4)` and `All (30)` for 2–3× faster Japanese-only offline OCR.
- Clear error message in **Offline AI / Online Free** modes if only Vision-AI-only scripts are selected.

### 2. Light Mode & Night Mode
- Full cohesive **Light Mode** and **Night Mode** palettes (`ThemePalette`, WCAG contrast-checked) covering the entire setup UI, system status/navigation bars + light/dark icons, chevron-styled dropdowns, tinted checkboxes, floating **Quick Menu**, and overlay control bar/status pills.
- Toggle anytime from the header **`☀ Light` / `🌙 Night`** pill or **live while reading** via the floating bubble Quick Menu (`Switch to Light/Night Mode`).

### 3. Google Play Store UI & Compliance Readiness
- Modern Material-inspired card layout with rounded **`文A`** brand badge, version chip, edge-to-edge safe `WindowInsets` (`statusBars` + `navigationBars` + `displayCutout`), and **`targetSdk 35`**.
- Interactive **Permissions & Start** card with live `GRANTED ✓` / `GRANT` / `ALLOW` status chips.
- Prominent **`MediaProjection` Screen Capture Disclosure** dialog before capture starts (explains RAM-only processing, zero recording, `FLAG_SECURE` skip).
- **About & Privacy** card with 1-tap dialogs for **Privacy Policy**, **Data Safety & Permissions**, and **Open-Source Licenses** (Apache 2.0 attribution for Qwen3 & LiteRT-LM, Google ML Kit Terms).
- Generates signed **`.aab` (Android App Bundle)** alongside the `.apk` via `build.sh`.

### 4. Critical Offline Mode Fixes
- **High-resolution OCR capture (`2200px`):** stops squashing `1080×2400` portrait screenshots down to `576px` wide in **Offline AI** / **Online Free** modes so small manga glyphs stay sharp above ML Kit's minimum size (Vision AI keeps your `1024/1280/1600px` setting for fast uploads).
- **LiteRT-LM text-only fix:** leaves `maxNumImages = null` (unset instead of `0`), ensures `litertlm_cache/` exists, emits a toast during first-time model loading (~10–20s), and adds an **unnumbered exact-line-count fallback** in `OfflineTextParser`.
- **No silent failures or raw-text caching:** `OcrEngine` now propagates real OCR errors instead of returning empty pages, `LocalLlmTranslator` throws a clear error instead of painting/caching raw untranslated text when parsing fails, and `OverlayService` logs (`MangaTranslate`) + displays throttled error toasts on auto-scroll.
- **In-app `Test Offline Translation` button:** tests your downloaded `Qwen3` model or `ML Kit` packs in 1 tap, displaying the translated sample, active backend (`GPU`/`CPU`), latency, or exact error.

## 3 Translation Modes

| Mode | Internet? | API Key? | Engine |
| --- | --- | --- | --- |
| **Vision AI** | Yes (~150–300 KB image) | Free-tier key (Gemini / OpenAI-compatible) | `gemini-3.5-flash-lite` or OpenAI-compatible Vision |
| **Online Free** | Yes (~1 KB text only) | None | Bundled **ML Kit OCR v2** + indexed HTTPS text batching |
| **Offline AI** | **No** (after download) | None | Bundled **ML Kit OCR v2** + **LiteRT-LM `0.19.1`** (`Qwen3 1.7B` 932 MB / `Qwen3 0.6B` 328 MB) + optional **ML Kit Translate** (~30 MB/lang fallback) |

*Script & Pack Limitations:*
- *Bundled ML Kit OCR v2 supports **21 of 30 source languages** offline: Japanese, Korean, Chinese (Simplified & Traditional), Devanagari (`Hindi`, `Marathi`), and 15 Latin languages (`en`, `de`, `fr`, `es`, `it`, `pt`, `pl`, `tr`, `nl`, `sv`, `cs`, `id`, `vi`, `ms`, `tl`). The remaining 9 scripts (**Thai, Bengali, Tamil, Telugu, Urdu, Russian, Ukrainian, Arabic, Persian**) require **Vision AI** mode for OCR.*
- *Optional ML Kit Translate fallback packs support 48 of the 52 target languages; **Malayalam, Punjabi, Odia, and Nepali** are not included in ML Kit Translate (use `Qwen3` Offline AI, Online Free, or Vision AI for those 4 targets).*

## Retained Features (`v1.0.0–v2.0.0`)
- **Cutout-aligned full-bleed overlay + 100% opaque `ColorSampler` fills** matching bubble background colors across all 3 modes.
- **20-page shifted instant scroll-back cache (`PageCache.findByThumbShift`, `dy = -2..+2`)**, scoped per engine mode, plus off-UI-thread `CaptureWorker`, `FLAG_NOT_TOUCHABLE` touch pass-through, and `FLAG_SECURE` black-frame skip.

## Rebuild & Test

```bash
chmod +x build.sh
KEYSTORE_PASS=yourpass ./build.sh
```

Runs all **7 pure-JVM test suites** (`MangaJsonParserTest`, `ScrollDetectorTest`, `PageCacheTest`, `ColorSamplerTest`, `OfflineTextParserTest`, `FreeTranslateBatcherTest`, `ThemePaletteTest`) before building both `dist/manga-translate-overlay.apk` and `dist/manga-translate-overlay.aab`.
