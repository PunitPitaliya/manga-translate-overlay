# Manga Translate Overlay (Native Android 14 APK)

Ultra-light **native Android floating overlay** (`minSdk 26`, `targetSdk 34` / Android 14 compliant) that translates **Japanese manga**, **Korean manhwa**, and **Chinese manhua** directly on top of **Brave `1.101.68`**, Mihon, Webtoon, Chrome, X, or any other Android app — **no `brave://extensions` or Brave Nightly needed**.

## Install & Setup

1. Transfer `dist/manga-translate-overlay.apk` to your Android phone and install it (enable *Install unknown apps* for your Files app when prompted).
2. Open **Manga Translate**:
   - Choose **Gemini Native** (default model `gemini-3.5-flash-lite`, fast & affordable; or `gemini-3.8-flash` for harder stylized SFX) **or** **OpenAI-Compatible** (`gpt-4o-mini`, `gpt-4o`, OpenRouter, Groq, etc.).
   - Paste your Vision AI API key (stored privately on-device with `android:allowBackup="false"` and HTTPS-only enforcement).
   - Tap **Test API Connection** to confirm your key works.
   - Keep **JP**, **KR**, and **ZH** checked (all 3 enabled by default), select your **target language**, and optionally toggle **Dark speech bubbles** for AMOLED night reading.
3. Tap **Start Floating Overlay**:
   - Grant **Display over other apps** when prompted.
   - Allow **Notifications** (required to display the Android 14 foreground service indicator with the **Stop** button).
   - Approve screen capture (**Entire screen** or **Brave**).
4. Switch to **Brave `1.101.68`** (or any manga app) and tap the floating orange **`文A`** bubble:
   - **Tap bubble:** captures screen cleanly (hiding itself first), runs Vision AI OCR + translation, and paints auto-fitted rounded speech bubbles over the page.
   - **Tap any translated bubble:** peek at the original JP/KR/ZH text + language badge (`JA`/`KO`/`ZH`).
   - **Bottom bar:** `Orig/Trans` (flip all bubbles), `Dark/Light`, `Rescan`, `Close` (tapping blank artwork also closes the overlay).
   - **Long-press bubble:** open quick menu (`Translate Screen`, `Clear Overlay`, `Open Settings`, `Stop Service`).
   - **Drag bubble:** snaps smoothly to left or right edge and remembers position.

## Optimizations Built In

- **Zero external bloat (pure Android SDK Java):** no AndroidX, Compose, OkHttp, or Gradle dependencies — compiles directly to a tiny APK via `aapt2` + `javac` + `d8` + `zipalign` + `apksigner`.
- **Android 14 (`API 34`) safe `mediaProjection` lifecycle:** calls `startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)` *before* `getMediaProjection()` and registers `MediaProjection.Callback` *before* `createVirtualDisplay()`. Reuses a single `VirtualDisplay` + `ImageReader` across pages so you only approve capture once per session.
- **Row-stride-safe capture + JPEG 82% downscale:** avoids skewed screenshots on Snapdragon/MediaTek GPUs and compresses ~4 MB frames down to ~150–250 KB at `1280px` (configurable: `1024px` / `1280px` / `1600px`).
- **SHA-256 12-page RAM LRU cache:** re-tapping Translate on an unchanged page returns cached bubbles immediately with zero API cost.
- **Single-`Canvas` overlay + binary-search `StaticLayout` fit:** draws all bubbles in one lightweight custom `View` positioned cleanly above Android's 3-button or gesture navigation bar via `WindowInsets`.

## Rebuild & Test

```bash
chmod +x build.sh
./build.sh
```

Outputs:
- `dist/manga-translate-overlay.apk` (signed v1+v2+v3, zipaligned)
- Runs `MangaJsonParserTest` (pure JVM unit tests) automatically before packaging.
