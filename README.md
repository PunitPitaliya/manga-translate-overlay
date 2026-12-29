# Manga Translate Overlay (Native Android 14/15 APK + Play Store AAB)

Native Android floating overlay (`minSdk 26`, **`targetSdk 35`**, `arm64-v8a`) that translates **manga, manhwa, manhua, webtoons, and global comics** directly on top of **Brave**, Mihon, Webtoon, Chrome, X, or any other Android app.

## Direct Download (`v2.5.2`)

- **Android 14/15 APK (`arm64-v8a`, `58,513,884` bytes):**
  https://raw.githubusercontent.com/PunitPitaliya/manga-translate-overlay/main/downloads/manga-translate-overlay.apk
  SHA-256: `9267350b78084faa083df8ce3ce42b36ccbd5e59d6c9a3200d52ba47055cbc60`
- **Google Play Store Bundle (`.aab`, `29,229,228` bytes — splits enabled):**
  https://raw.githubusercontent.com/PunitPitaliya/manga-translate-overlay/main/downloads/manga-translate-overlay.aab
  SHA-256: `81095d73f7d3f2dfa1ff8f51caec94b1316d65c8dd0e12726fd04917c2d1a232`
- **Privacy Policy (Play Console URL):**
  [PRIVACY_POLICY.md](PRIVACY_POLICY.md)
- **Play Store Submission Guide (copy, Data Safety, MediaProjection declaration):**
  [PLAY_STORE_LISTING.md](PLAY_STORE_LISTING.md)
- **Brave Extension CRX3 (`1.102+` / Nightly):**
  https://raw.githubusercontent.com/PunitPitaliya/manga-translate-overlay/main/downloads/brave-screen-translator.crx
- **Brave Extension ZIP (unpacked):**
  https://raw.githubusercontent.com/PunitPitaliya/manga-translate-overlay/main/downloads/brave-screen-translator.zip

Installs right over `v1.0.0–v2.5.1` using the same signing key (`29af0e93...e97b2`), preserving your downloaded models, API key, and settings.

## What's New in `v2.5.2`
- **Justified text paragraphs across the app:** applied Android's native inter-word justification (`JUSTIFICATION_MODE_INTER_WORD`, `HYPHENATION_FREQUENCY_NONE`, API 26+) to every multi-line description, hint, Trust & Privacy row, Language Trust detail, and Privacy / Screen Capture Disclosure dialog.
- **New `Justify` option for translated bubbles:** added `Justify` (`BubbleStyle.ALIGN_JUSTIFY`) as the 4th option in **`⚙ Settings → Style → Text align`**, wired into both live `StylePreviewView` and `BubbleOverlayView`.

## Previous Highlights (`v2.5.1` — Startup Crash Hotfix)
- **Fixed immediate crash on launch introduced in `v2.5.0`:** disabled R8 `minifyEnabled` / `shrinkResources` after confirming R8 stripped `com.google.firebase.components.ComponentRegistrar` (required at launch by `MlKitInitProvider`) and emitted Kotlin metadata parse warnings against `litertlm-android:0.19.1`. Added explicit keep rules for `ComponentRegistrar`, `androidx.startup`, `emoji2`, `lifecycle`, and `datatransport` in `proguard-rules.pro` for future re-enablement once tested on a physical phone.
- **Android 8–12 Predictive Back safety:** isolated `android.window.OnBackInvokedCallback` inside a lazy `MainActivity.BackInvokedHelper` class loaded only on Android 13+ (API 33+).
- Retains all `v2.5.0` **Trust & Privacy**, **Language Trust strip**, `x-goog-api-key` header hardening, `data_extraction_rules.xml`, `backup_rules.xml`, `network_security_config.xml`, adaptive icons, and AAB splits.

## Previous Highlights (`v2.5.0`)
- **Strong Trust & Transparency — in both `Languages` and `⚙ Settings`:**
  - **Live Language Trust Strip** inside the **Languages** card (`LanguageSupportMatrix`): color-coded status (`OFFLINE` / `PRIVACY` / `NOTICE` / `ACTION`) updating live as you toggle source languages, target language, or mode; tap **`Trust ▸`** to jump directly to the full tab.
  - **3-Tab `⚙ Settings` (`Theme` | `Style` | `Trust & Privacy`):** dedicated plain-language Trust Center with:
    - **Our Privacy Promises** (4 visual badge rows: `RAM ONLY`, `AUTO-CLEAR`, `NONE`, `AUTO-SKIP`)
    - **What Leaves Your Device** (3-mode data-flow matrix highlighting your `ACTIVE` mode)
    - **Your Selected Languages** (live compatibility + honest `21/30` offline OCR / `9` Vision-only / `48/52` ML Kit limits)
    - **Your Data & Controls** (storage readout, one-tap **`Delete All Offline Models`**, **`Clear Saved API Key`**, structured rows for Privacy Policy, Permissions & Data Safety, Licenses, and **`Open Hosted Privacy Policy ↗`**)
- **Play Store Compliance & Security Hardening:**
  - **API key header hardening (`VisionClient`):** Gemini keys now sent via `x-goog-api-key` header (never URL query strings), with HTTPS-only checks on all calls
  - **Android 12–15 compliance:** `data_extraction_rules.xml`, `backup_rules.xml`, `network_security_config.xml` (cleartext blocked, system trust anchors only), adaptive + monochrome launcher icons (`res/mipmap-anydpi-v26/`), `resConfigs 'en'`, AAB splits, and Predictive Back
  - Added **[PLAY_STORE_LISTING.md](PLAY_STORE_LISTING.md)** and synced **[PRIVACY_POLICY.md](PRIVACY_POLICY.md)**.

## Previous Highlights (`v2.4.0`)
- **Compact Language Selection (~66% shorter):** replaces the tall 10×3 checkbox grid with a single 4-chip preset row (`JP Only`, `East Asian`, `All (30)`, **`Pick…`**), a clickable active-languages summary pill opening a 30-language multi-select dialog, and side-by-side **`Translate into`** & **`Sharpness`** dropdowns.
- **100-Bubble Offline Text Memory (`TextTranslationCache`):** RAM-only LRU cache (scoped by mode, target language, model, and source script; normalized via `OfflineTextParser.normalizeOcrText`) that remembers your last 100 translated bubbles—well beyond 20—so scrolling back up on continuous webtoons restores bubbles instantaneously with zero LLM re-inference (even when bubbles shift vertically). Clears when the overlay stops to keep `PRIVACY_POLICY.md` 100% accurate.
- **More Text Formats (in `⚙ Settings → Appearance`):**
  - **8 built-in Android fonts** (zero APK bloat): `Sans-Serif`, `Serif / Book`, `Condensed (Manga)`, `Monospace`, `Medium (Clean)`, `Casual (Comic)`, `Cursive (Notes)`, and `Light (Narration)`
  - **`Text align`:** `Center`, `Left`, `Right`
  - **`Line spacing`:** `Tight` (`0.95×`), `Normal` (`1.05×`), `Airy` (`1.22×`)
  - **`ALL CAPS`** toggle (transforms translated comic lettering only; raw original peek stays untouched)
  - **`Text outline`** toggle (crisp contrasting stroke rendered identically in Live Preview and live overlay)

## Previous Highlights (`v2.3.1`)
- **Dedicated `⚙ Settings` screen:** replaces the top-right Light/Night pill on the main screen with **`⚙ Settings`**, giving the home screen a cleaner layout while grouping:
  - **Light Mode & Dark Mode** live switcher tabs
  - **Appearance (`Box & Text Style` with Live Preview)** — saves every change immediately
  - **Trust & Transparency (`About & Privacy`)** — Privacy Policy, Data Safety, and Open-Source Licenses dialogs
- Supports `← Back` and the system Back button, while preserving unsaved inputs and active model downloads.

## Previous Highlights (`v2.3.0`)

### 1. Maximum-Speed Translation Pipeline + 3 New High-Speed Models
- **3 new verified public Apache 2.0 offline models** (resumable HF download, zero login):
  - **`Hy-MT2 1.8B Translate` (`1.70 GB`):** Tencent's dedicated 33-language translation model (single-turn prompt, fast `prefill_16` + full GPU delegation + strong CPU speed).
  - **`Qwen3 1.7B INT8` (`1.63 GB`):** 3–5× faster than `wi4b32` on CPU and higher MMLU quality, with `2,064 tok/s` GPU prefill.
  - **`Qwen3 0.6B INT8` (`585 MB`):** fast CPU-friendly model alongside **`Qwen3 0.6B Turbo GPU`** (`328 MB`, up to `81.4 tok/s` GPU decode) and **`Qwen3 1.7B GPU`** (`932 MB`).
- **Pre-warming on service start:** loads your offline LLM and prefills the compact Qwen3 system prompt in the background while you open your reader app.
- **KV-prefix caching via `Conversation.clone()`:** Qwen3 pages clone the prefilled system prompt instead of re-prefilling it on every page (with automatic fallback if `clone()` fails; `Hy-MT2 1.8B` stays strictly single-turn).
- **Dual-Pass Instant Preview:** toggle **`Instant preview (ML Kit ~100ms → AI upgrade)`** (default ON) — flashes fast on-device ML Kit translations in ~100–250ms while Qwen3 / Hy-MT2 refines them to natural dialogue right behind it.
- **Parallel multi-script OCR (`OcrEngine`):** launches selected ML Kit script recognizers concurrently via `Tasks.whenAllComplete` (2–3× faster when multiple scripts are checked).
- **Zero wasted JPEG encoding:** skips `Bitmap.compress(JPEG)` outside Vision AI (saves ~100–250ms/page), drops OCR maxDim to `1800px`, lowers offline poll/cooldown (`200ms`/`300ms`), adds **`Turbo (0.25s)`** settle preset, scales CPU threads dynamically, and expands RAM `PageCache` to **60 pages**.

### 2. Customizable Box & Text Style with Live Preview
- New **Box & Text Style** card with a real-time **`StylePreviewView`** panel showing two realistic side-by-side manga bubbles as you adjust:
  - **Box Size (`75%–135%`)** & **Text Size (`70%–145%`)** sliders
  - **Font** (`Sans-Serif`, `Serif / Book`, `Condensed (Manga)`, `Monospace`) & **Style** (`Regular`, `Bold`, `Italic`, `Bold Italic`)
  - **Box Corners** (`Auto by shape`, `Pill / Oval`, `Soft Rounded`, `Sharp Box`)
  - **Match original text size** (default ON — estimates original glyph density & page median so short bubbles don't balloon past neighboring dialogue)
  - **Dark speech bubbles** toggle & **Reset** chip

## Previous Highlights (`v2.2.1`)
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

Runs all **10 pure-JVM test suites** (`MangaJsonParserTest`, `ScrollDetectorTest`, `PageCacheTest`, `ColorSamplerTest`, `OfflineTextParserTest`, `TextTranslationCacheTest`, `LanguageSupportMatrixTest`, `FreeTranslateBatcherTest`, `ThemePaletteTest`, `BubbleStyleTest`) before building both `dist/manga-translate-overlay.apk` and `dist/manga-translate-overlay.aab`.
