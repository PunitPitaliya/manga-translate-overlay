# Privacy Policy — Manga Translate Overlay

*Last updated: December 28, 2026*

**Manga Translate Overlay** is designed for privacy-first, on-screen translation of manga, comics, and webtoons.

## 1. Screen Capture (`MediaProjection`)
- Screen frames are captured **only while you explicitly start the floating overlay service** and approve Android's system screen-capture prompt.
- Frames are processed temporarily in device memory (RAM) solely to detect text bounding boxes, sample bubble background colors, and translate text.
- **No screenshots, videos, or screen recordings are saved to storage, logged, or collected by the developer.**
- When a protected screen (`FLAG_SECURE` / black frame) is detected, the frame is skipped automatically.

## 2. How Text & Images Are Processed (Per Mode)
- **Offline AI Mode:** All OCR (Google ML Kit) and translation (`Qwen3` via LiteRT-LM or ML Kit Translate packs) run **100% on your device**. No screen images or text leave your phone. One-time model downloads fetch public Apache 2.0 `.litertlm` files directly from Hugging Face (or ML Kit packs from Google Play Services).
- **Online Free Mode:** OCR runs on-device. Only the **extracted text strings** (never screenshots) are sent over HTTPS to a third-party translation endpoint.
- **Vision AI Mode (BYO API Key):** You supply your own API key (Gemini or an OpenAI-compatible HTTPS endpoint). Downscaled JPEG screenshots are sent **directly from your device to the provider you choose** under that provider's own privacy policy. Your API key is stored locally inside app-private storage (`android:allowBackup="false"`).

## 3. Data Collection, Ads & Analytics
- This app has **no developer backend server**, **no account sign-in**, **no advertising SDKs**, and **no analytics/telemetry tracking**.
- The in-memory 20-page scroll-back cache lives solely in RAM and clears automatically when the overlay stops or closes.

## 4. Permissions Used
- **`SYSTEM_ALERT_WINDOW` (Display over other apps):** Required to draw the floating `文A` button and translated speech bubbles over your reader app.
- **`FOREGROUND_SERVICE_MEDIA_PROJECTION`:** Required on Android 14+ to maintain the user-approved screen capture session while reading.
- **`INTERNET` / `ACCESS_NETWORK_STATE`:** Used for user-chosen cloud translation requests and one-time offline model/pack downloads.
- **`POST_NOTIFICATIONS`:** Displays an ongoing notification with a quick **Stop** button while the overlay is active.

## 5. Your Controls & Data Deletion
- Stop capture anytime from the ongoing notification **Stop** button, the floating bubble menu, or inside the app.
- Delete downloaded offline models anytime from **Offline AI → Delete Downloaded Model**.
- Clearing app storage or uninstalling removes all local preferences, API keys, and downloaded models completely.

## 6. Contact
Questions or privacy requests: open an issue at https://github.com/PunitPitaliya/manga-translate-overlay/issues
