# Privacy Policy — Manga Translate Overlay

*Last updated: December 29, 2026*

**Manga Translate Overlay** is designed for privacy-first, on-screen translation of manga, comics, and webtoons.

## 1. Screen Capture (`MediaProjection`)
- Screen frames are captured **only after you start the floating overlay and approve Android's system screen-capture prompt**.
- Frames are processed temporarily in device memory (RAM) solely to find text boxes, sample bubble background colors, and translate text.
- **No screenshots, videos, or recordings are saved to storage, logged, or collected by the developer.**
- When a protected screen (`FLAG_SECURE` / black frame) is detected, the frame is skipped automatically.

## 2. What Leaves Your Device (Per Mode)
- **Offline AI Mode:** OCR (bundled Google ML Kit v2) and translation (`Qwen3` / `Hy-MT2 1.8B` via Google AI Edge LiteRT-LM, or optional ML Kit Translate packs) run **100% on your device**. No screenshots or text leave your phone. One-time model downloads fetch public Apache 2.0 `.litertlm` files over HTTPS from Hugging Face (verified by SHA-256) or ML Kit packs from Google Play Services.
- **Online Free Mode:** OCR runs on-device. Only the **extracted text strings** (~1 KB per page — never screenshots) are sent over HTTPS to `translate.googleapis.com`.
- **Vision AI Mode (BYO API Key):** You supply your own API key (Gemini or an OpenAI-compatible HTTPS endpoint). Downscaled JPEG screenshots are sent **directly from your device to the provider you choose** over HTTPS under that provider's own privacy policy. Gemini API keys are sent via the `x-goog-api-key` HTTP header (never in the URL query string). OpenAI-compatible keys are sent via the `Authorization: Bearer` header. Your key is stored only in app-private storage (`allowBackup="false"` and excluded from Android 12+ cloud backups & device transfers).

## 3. Data Collection, Ads & Analytics
- This app has **no developer backend server**, **no account sign-in**, **no advertising SDKs**, and **no analytics or telemetry tracking**.
- The **60-page screen cache** and **100-bubble offline text memory** live strictly in RAM and clear automatically when the overlay stops.

## 4. Permissions Used
- **`SYSTEM_ALERT_WINDOW` (Display over other apps):** Draws the floating `文A` button and translated speech bubbles above your reader app.
- **`FOREGROUND_SERVICE_MEDIA_PROJECTION`:** Required on Android 14/15 to keep the user-approved screen capture session running while you read.
- **`INTERNET` / `ACCESS_NETWORK_STATE`:** Used solely for user-chosen translation endpoints and one-time offline model/pack downloads. All traffic requires HTTPS (`usesCleartextTraffic="false"` and `network_security_config.xml`).
- **`POST_NOTIFICATIONS`:** Shows an ongoing status notification with a one-tap **Stop** button while the overlay is active.

## 5. Your Controls & Data Deletion
- Stop capture anytime from the ongoing notification **Stop** button, the floating bubble Quick Menu, or the main screen.
- Delete individual or all downloaded offline models anytime from **Settings → Trust & Privacy → Delete All Offline Models** or **Offline AI → Delete Downloaded Model**.
- Remove your saved API key anytime from **Settings → Trust & Privacy → Clear Saved API Key**.
- Clearing app storage or uninstalling removes all local preferences, API keys, and downloaded models completely.

## 6. Contact
Questions or privacy requests: open an issue at https://github.com/PunitPitaliya/manga-translate-overlay/issues
