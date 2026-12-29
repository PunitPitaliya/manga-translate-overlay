# Google Play Store Publishing Guide — Manga Translate Overlay (`v2.7.0`)

Ready-to-paste copy and exact policy declarations for submitting `downloads/manga-translate-overlay.aab` (`versionCode 17`, `versionName 2.7.0`, `targetSdk 35`) to Google Play Console.

## 1. Store Listing Copy

- **App Name (≤ 30 chars):** `Manga Translate Overlay`
- **Short Description (≤ 80 chars):** `Translate manga, manhwa & comics on screen — offline AI, no ads, zero tracking.`
- **Category:** `Tools` (or `Books & Reference`)
- **Full Description:**
  ```
  Read manga, manhwa, manhua, webtoons, and global comics in your own language — right on top of your browser or reader app.

  KEY FEATURES
  • 3 Translation Modes — pick your privacy & speed level:
    1) 100% Offline AI: Bundled ML Kit OCR + optional on-device Hy-MT3 1.8B (102 langs), Hy-MT2 1.8B, or Qwen3 models (Apache 2.0, live bubble-by-bubble streaming, zero internet after download).
    2) Online Free (No Key): On-device OCR sends only extracted text (~1 KB/page) — screenshots never leave your phone.
    3) Vision AI (BYO Key): Connect your own Gemini or OpenAI-compatible HTTPS API key for complex stylized fonts and SFX.
  • 30 Source × 52 Target Languages (Searchable + Select All): Japanese, Korean, Chinese (Simplified & Traditional), Hindi, Marathi, Spanish, French, German, Arabic, Russian, and more. Live Language Trust badges clearly show which scripts work offline vs require Vision AI.
  • Instant Scroll-Back Memory: Remembers the past 60 pages and last 100 offline bubbles strictly in RAM so scrolling back up is instantaneous.
  • Custom Box & Text Formatting: 8 built-in fonts, live side-by-side preview, box/text scaling, custom text & box colors (swatches or hex), ALL CAPS comic lettering, crisp contrasting outlines, alignment (including Justify), line spacing, and dark bubbles.
  • Light Mode & Dark Mode + Trust & Privacy Center: Transparent per-mode data-flow matrix, one-tap model deletion, and one-tap API key removal.

  PRIVACY & TRUST
  • No ads, no accounts, no analytics, and no developer servers.
  • Screen frames are processed in RAM only and never saved or recorded.
  • Protected (FLAG_SECURE) screens are skipped automatically.
  • API keys stay strictly on-device (excluded from cloud backup & device transfer) and are sent only over HTTPS headers.
  ```

## 2. Privacy Policy URL
`https://github.com/PunitPitaliya/manga-translate-overlay/blob/main/PRIVACY_POLICY.md`

## 3. Data Safety Form Answers
| Question | Answer |
| --- | --- |
| Does your app collect or share any of the required user data types? | **No** (no developer server, no analytics, no ad SDKs) |
| Ephemeral processing note | Screen frames live temporarily in RAM solely to render translations; Online Free sends extracted text over HTTPS to `translate.googleapis.com`; Vision AI sends user-initiated images directly to the user's chosen HTTPS endpoint. |
| Is all user data encrypted in transit? | **Yes** (`usesCleartextTraffic="false"` + `network_security_config.xml`) |
| Can users request data deletion? | **Yes** (no developer data stored; in-app **Delete All Offline Models** & **Clear Saved API Key** controls + clearing app data/uninstall) |

*Note: If Play Console considers optional ML Kit / Online Free / BYO-key third-party transfers as "User Content / App Info", declare `Photos/Videos` (Vision AI user-configured optional only, ephemeral, not collected by developer) and ensure reviewers understand Offline AI runs 100% locally.*

## 4. `FOREGROUND_SERVICE_MEDIA_PROJECTION` Declaration
- **Core purpose:** User-initiated real-time on-screen translation of comic/manga text displayed in another app.
- **Why MediaProjection is required:** Android provides no other API to read visual pixels rendered inside third-party comic readers/browsers with user consent.
- **Required short demo video (15–30s) for Play Console:**
  1. Show tapping **Start Floating Overlay** → prominent **Screen Capture Disclosure** dialog → Android system MediaProjection prompt.
  2. Open a public comic/manga page (non-copyrighted sample), scroll once, show translated speech bubbles appearing.
  3. Pull down notification shade and tap **Stop** to show immediate termination.

## 5. App Access (Reviewer Instructions)
- No login or account required.
- Reviewers can test immediately in **Online Free** mode (zero key) or **Offline AI** mode (tap **Download ML Kit Fallback Packs** or **Download Model**).
- Note on scripts: `21/30` source scripts run OCR 100% offline via bundled ML Kit v2; `9/30` (`Thai, Bengali, Tamil, Telugu, Urdu, Russian, Ukrainian, Arabic, Persian`) require Vision AI.

## 6. Pre-Publish Checklist
- [x] `targetSdk 35`, `minSdk 26`, `arm64-v8a`
- [x] Signed release `.aab` with split ABIs/densities/languages & `resConfigs 'en'` (`minifyEnabled` off in `v2.5.1` to keep ML Kit `ComponentRegistrar` & LiteRT-LM Kotlin metadata safe until device-tested with updated `proguard-rules.pro`)
- [x] Adaptive & monochrome launcher icon (`res/mipmap-anydpi-v26/`)
- [x] `data_extraction_rules.xml`, `backup_rules.xml`, `network_security_config.xml`
- [x] `android:enableOnBackInvokedCallback="true"` (Predictive Back, lazy API 33+ wrapper)
- [x] Prominent `MediaProjection` disclosure dialog before system prompt
- [x] Gemini API key moved to `x-goog-api-key` HTTP header (never in URL)
- [ ] **You must provide in Play Console:** 512×512 PNG store icon, 1024×500 feature graphic, 2–8 phone screenshots, and the 15–30s MediaProjection demo video. *(Enroll in Google Play App Signing using your upload key.)*
