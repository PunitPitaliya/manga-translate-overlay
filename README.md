# Manga Translate Overlay (Native Android 14 APK)

Native Android floating overlay (`minSdk 26`, `targetSdk 34` / Android 14 compliant, `arm64-v8a`) that translates **manga, manhwa, manhua, webtoons, and global comics** directly on top of **Brave `1.101.68`**, Mihon, Webtoon, Chrome, X, or any other Android app — **no `brave://extensions` or Brave Nightly needed**.

## Direct Download (`v2.0.0`)

- **Android 14 Floating Overlay APK (`58,068,524` bytes / ~55.4 MB):**
  https://raw.githubusercontent.com/PunitPitaliya/manga-translate-overlay/main/downloads/manga-translate-overlay.apk
- **Brave Extension CRX3 (`1.102+` / Nightly):**
  https://raw.githubusercontent.com/PunitPitaliya/manga-translate-overlay/main/downloads/brave-screen-translator.crx
- **Brave Extension ZIP (unpacked):**
  https://raw.githubusercontent.com/PunitPitaliya/manga-translate-overlay/main/downloads/brave-screen-translator.zip

Installs right over `v1.0.0–v1.4.0` using the same signing key (`29af0e93...e97b2`), preserving your saved API key and settings.

## 3 Translation Modes (`v2.0.0`)

| Mode | Internet? | API Key? | Engine | Best For |
| --- | --- | --- | --- | --- |
| **1. Vision AI** | Yes (~150–300 KB image) | Free-tier key (Gemini / OpenAI-compatible) | Gemini `gemini-3.5-flash-lite` or OpenAI-compatible Vision | Highest accuracy on stylized vertical manga, furigana, hand-drawn SFX, Thai & Russian |
| **2. Online Free** | Yes (~1 KB text only) | **None** | Bundled on-device **ML Kit OCR v2** + indexed HTTPS text batching | Zero key setup, tiny mobile data usage |
| **3. Offline AI** | **No** (after one-time download) | **None** | Bundled **ML Kit OCR v2** + **LiteRT-LM `0.19.1`** (`Qwen3-1.7B` ~932 MB or `Qwen3-0.6B` ~328 MB) + optional **ML Kit Translate** (~30 MB/lang fallback) | **100% offline** natural, context-aware manga dialogue |

### How Offline AI Sounds More Natural
- Batches **every speech bubble on the page together** into a single numbered prompt (`[1] ...`, `[2] ...`) so `Qwen3-1.7B` (`932 MB`, Apache 2.0, `gated=False`) or `Qwen3-0.6B` (`328 MB`, fast/low-RAM) sees surrounding dialogue for tone, pronouns, and slang.
- Disables Qwen3 chain-of-thought (`ThinkingConfig(false)` + `enable_thinking=false`) and strips any stray `<think>` tags for low latency.
- Resumable in-app downloader (`HTTP Range` + `.part` file + full **SHA-256 verification** + rotation-safe `configChanges`) with **GPU → CPU(4) auto-fallback** and **no Hugging Face login required**.
- Collapses vertical CJK/Kana/Hangul OCR line breaks (`何\nを\nし\nて` → `何をして`) and runs **page-level script voting** so pure-Kanji bubbles on Japanese pages stay tagged `ja`.
- Falls back cleanly per bubble to **ML Kit Translate** (~30 MB/lang) if a line index is missing or before the LLM is downloaded.

*Note: On-device ML Kit OCR v2 supports Japanese, Korean, Chinese (Simplified & Traditional), and Latin (`fr`, `es`, `it`, `pt`, `id`, `vi`); **Thai** and **Russian** OCR require **Vision AI** mode. ML Kit Translate fallback does not include **Malayalam** (use Qwen3 Offline AI, Online Free, or Vision AI).*

## Kept from `v1.0.0–v1.4.0`

- **Exact full-screen alignment:** `layoutInDisplayCutoutMode = ALWAYS` (API 30+; `SHORT_EDGES` API 28–29), `setFitInsetsTypes(0)`, exact `MediaProjection` bounds mapping, and `lastOx`/`lastOy` origin re-check on draw.
- **Seamless opaque color matching (`ColorSampler`):** perimeter-ring median color sampling with **100% opaque fills**, high-contrast ink (`#111319` / `#F8F9FC`), and shape-adaptive corners (`bubble` / `box` / `sfx`) across **all 3 modes**.
- **Shifted 20-page instant scroll-back cache (`PageCache`):** exact SHA-256 + `24×40` perceptual matching (`dy = -2..+2` rows, `MAD ≤ 8.5`) scoped by active engine mode, restoring bubbles immediately on settle without waiting out the `900ms` timer.
- **Zero screen pausing & always translating:** all capture, OCR, bitmap, JPEG-88, and cache work runs off the UI thread (`HandlerThread("CaptureWorker")` + dedicated executors) with `maxImages=3`, static-screen `lastCleanScaled` fallback, one persistent `FLAG_NOT_TOUCHABLE` overlay, auto-retry on `429`/transient failures, and `FLAG_SECURE` black-frame skipping.
- **12 source comic languages + 18 target languages:** `ja`, `ko`, `zh-CN`, `zh-TW`, `fr`, `es`, `it`, `pt`, `th`, `id`, `vi`, `ru` with `East Asian` / `Select All (12)` presets and dynamic language badge chips on bubble peek.

## Install & Setup

1. Download and install `downloads/manga-translate-overlay.apk` (allow *Install unknown apps* if prompted).
2. Open **Manga Translate** and pick a mode:
   - **Vision AI:** paste a Gemini key (free tier at https://aistudio.google.com/apikey) or OpenAI-compatible key.
   - **Online Free:** tap **Start Floating Overlay** right away — no key needed.
   - **Offline AI:** tap **Download Model** for `Qwen3 1.7B Natural (932 MB)` (or `Qwen3 0.6B Fast (328 MB)` / **ML Kit Fallback Packs ~30 MB/lang**), then start!
3. Grant **Display over other apps**, **Notifications**, and screen capture (**Entire screen** or **Brave**).
4. Open **Brave** (or any manga app) and start scrolling — green **`文A`** keeps translating automatically. Single-tap forces an instant scan; long-press opens the menu (Pause/Resume, Show Original, Light/Dark Bubbles, Settings, Stop).

## Rebuild & Test

```bash
chmod +x build.sh
KEYSTORE_PASS=yourpass ./build.sh
```

Runs all **6 pure-JVM test suites** (`MangaJsonParserTest`, `ScrollDetectorTest`, `PageCacheTest`, `ColorSamplerTest`, `OfflineTextParserTest`, `FreeTranslateBatcherTest` — **112 assertions**) before running `gradle assembleRelease` and verifying signatures/metadata.
