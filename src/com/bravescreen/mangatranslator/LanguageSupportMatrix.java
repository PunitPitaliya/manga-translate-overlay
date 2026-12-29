package com.bravescreen.mangatranslator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java single source of truth for per-language offline/online/Vision AI capability
 * transparency and plain-language data-flow summaries. Zero Android dependencies.
 */
public final class LanguageSupportMatrix {
    public static final int TOTAL_SOURCE_LANGS = 30;
    public static final int OFFLINE_OCR_COUNT = 21;
    public static final int VISION_ONLY_OCR_COUNT = 9;
    public static final int TOTAL_TARGET_LANGS = 52;
    public static final int MLKIT_TRANSLATE_TARGET_COUNT = 48;

    public static final int STATUS_GOOD = 0;    // 100% ready for selected mode
    public static final int STATUS_PARTIAL = 1; // Works with a limitation (e.g. LLM/cloud only or mixed scripts)
    public static final int STATUS_WARN = 2;    // Selected source/target requires switching mode

    public static final class TrustReport {
        public final int status;
        public final String headline;
        public final String detail;
        public final int offlineOcrSelected;
        public final int visionOnlySelected;
        public final boolean targetMlKitSupported;

        TrustReport(
                int status,
                String headline,
                String detail,
                int offlineOcrSelected,
                int visionOnlySelected,
                boolean targetMlKitSupported
        ) {
            this.status = status;
            this.headline = headline;
            this.detail = detail;
            this.offlineOcrSelected = offlineOcrSelected;
            this.visionOnlySelected = visionOnlySelected;
            this.targetMlKitSupported = targetMlKitSupported;
        }
    }

    private LanguageSupportMatrix() {}

    /** Matches OcrEngine's bundled ML Kit OCR v2 scripts: JP, KR, ZH (Hans/Hant), Devanagari (HI/MR), and 15 Latin. */
    public static boolean isOfflineOcrSupported(String sourceCode) {
        if (sourceCode == null) return false;
        String c = sourceCode.trim();
        return "ja".equals(c)
                || "ko".equals(c)
                || "zh-CN".equals(c)
                || "zh-TW".equals(c)
                || OfflineTextParser.isDevanagariSourceLang(c)
                || OfflineTextParser.isLatinSourceLang(c);
    }

    /** Matches MlKitTranslator: 48/52 target languages supported (excludes Malayalam, Punjabi, Odia, Nepali). */
    public static boolean isMlKitTranslateSupported(String langNameOrCode) {
        if (langNameOrCode == null || langNameOrCode.trim().isEmpty()) return false;
        String k = langNameOrCode.trim().toLowerCase(Locale.ROOT);
        switch (k) {
            case "ml": case "malayalam":
            case "pa": case "punjabi":
            case "or": case "odia":
            case "ne": case "nepali":
                return false;
            default:
                return true;
        }
    }

    /** Human-friendly short label for source language codes in transparency readouts. */
    public static String shortName(String code) {
        if (code == null) return "";
        switch (code) {
            case "ja": return "Japanese";
            case "ko": return "Korean";
            case "zh-CN": return "ZH-Simpl.";
            case "zh-TW": return "ZH-Trad.";
            case "en": return "English";
            case "de": return "German";
            case "fr": return "French";
            case "es": return "Spanish";
            case "it": return "Italian";
            case "pt": return "Portuguese";
            case "pl": return "Polish";
            case "tr": return "Turkish";
            case "nl": return "Dutch";
            case "sv": return "Swedish";
            case "cs": return "Czech";
            case "th": return "Thai";
            case "id": return "Indonesian";
            case "vi": return "Vietnamese";
            case "ms": return "Malay";
            case "tl": return "Filipino";
            case "hi": return "Hindi";
            case "mr": return "Marathi";
            case "bn": return "Bengali";
            case "ta": return "Tamil";
            case "te": return "Telugu";
            case "ur": return "Urdu";
            case "ru": return "Russian";
            case "uk": return "Ukrainian";
            case "ar": return "Arabic";
            case "fa": return "Persian";
            default: return code.toUpperCase(Locale.ROOT);
        }
    }

    /**
     * Generates a plain-language Trust & Compatibility report for the active mode,
     * selected source languages, and target language.
     */
    public static TrustReport buildReport(String mode, List<String> enabledSources, String targetLang) {
        String m = mode == null ? "vision" : mode;
        String tgt = (targetLang == null || targetLang.trim().isEmpty()) ? "English" : targetLang.trim();
        int offlineOk = 0;
        int visionOnly = 0;
        List<String> visionNames = new ArrayList<>();
        if (enabledSources != null) {
            for (String code : enabledSources) {
                if (isOfflineOcrSupported(code)) {
                    offlineOk++;
                } else {
                    visionOnly++;
                    visionNames.add(shortName(code));
                }
            }
        }
        int totalSel = offlineOk + visionOnly;
        boolean mlKitTgt = isMlKitTranslateSupported(tgt);

        if ("vision".equals(m)) {
            return new TrustReport(
                    STATUS_GOOD,
                    "Vision AI • " + totalSel + " source → " + tgt,
                    "Downscaled image sent directly over HTTPS to your chosen provider (no developer server).",
                    offlineOk, visionOnly, mlKitTgt
            );
        }

        if ("nokey".equals(m)) {
            if (offlineOk == 0 && visionOnly > 0) {
                return new TrustReport(
                        STATUS_WARN,
                        "Needs Vision AI • " + joinCompact(visionNames, 3),
                        "On-device OCR does not read " + joinCompact(visionNames, 4) + ". Switch to Vision AI or add an offline-supported language.",
                        offlineOk, visionOnly, mlKitTgt
                );
            }
            if (visionOnly > 0) {
                return new TrustReport(
                        STATUS_PARTIAL,
                        "Partial OCR • " + offlineOk + "/" + totalSel + " on-device",
                        "Text only (never images) sent over HTTPS to translate.googleapis.com. " + joinCompact(visionNames, 3) + " require Vision AI.",
                        offlineOk, visionOnly, mlKitTgt
                );
            }
            return new TrustReport(
                    STATUS_GOOD,
                    "Online Free • " + offlineOk + "/" + totalSel + " OCR on-device",
                    "Only extracted text (~1 KB/page) is sent over HTTPS to translate.googleapis.com. Screenshots stay on your phone.",
                    offlineOk, visionOnly, mlKitTgt
            );
        }

        // Offline AI mode
        if (offlineOk == 0 && visionOnly > 0) {
            return new TrustReport(
                    STATUS_WARN,
                    "Needs Vision AI • " + joinCompact(visionNames, 3),
                    "Bundled offline OCR supports 21/30 scripts (JP/KR/ZH/Devanagari/Latin). " + joinCompact(visionNames, 4) + " require Vision AI.",
                    offlineOk, visionOnly, mlKitTgt
            );
        }
        if (!mlKitTgt && visionOnly > 0) {
            return new TrustReport(
                    STATUS_PARTIAL,
                    "Offline limits • " + offlineOk + "/" + totalSel + " OCR • No ML Kit " + tgt,
                    "Zero data leaves your device. Use Qwen3/Hy-MT2 for " + tgt + "; " + joinCompact(visionNames, 3) + " OCR needs Vision AI.",
                    offlineOk, visionOnly, mlKitTgt
            );
        }
        if (!mlKitTgt) {
            return new TrustReport(
                    STATUS_PARTIAL,
                    "100% On-Device • " + tgt + " needs LLM (no ML Kit)",
                    "Zero data leaves your phone. ML Kit packs exclude " + tgt + " — use Qwen3 / Hy-MT2 Offline AI, Online Free, or Vision AI.",
                    offlineOk, visionOnly, mlKitTgt
            );
        }
        if (visionOnly > 0) {
            return new TrustReport(
                    STATUS_PARTIAL,
                    "100% On-Device • " + offlineOk + "/" + totalSel + " OCR supported",
                    "Zero data leaves your phone. " + joinCompact(visionNames, 3) + " OCR requires Vision AI mode.",
                    offlineOk, visionOnly, mlKitTgt
            );
        }
        return new TrustReport(
                STATUS_GOOD,
                "100% On-Device • " + offlineOk + "/" + totalSel + " OCR + " + tgt + " ready",
                "Zero images or text leave your phone. RAM-only cache clears automatically when the overlay stops.",
                offlineOk, visionOnly, mlKitTgt
        );
    }

    /** Returns plain-language data flow line per translation mode. */
    public static String dataFlowForMode(String mode) {
        if ("offline".equals(mode)) {
            return "Images: On-device only  •  Text: On-device only  •  Network: One-time model download";
        }
        if ("nokey".equals(mode)) {
            return "Images: On-device only  •  Text: HTTPS → translate.googleapis.com  •  API key: None";
        }
        return "Images: Downscaled JPEG → your HTTPS provider  •  API key: Local only (no backup)";
    }

    private static String joinCompact(List<String> items, int maxShown) {
        if (items.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        int n = Math.min(maxShown, items.size());
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append(", ");
            sb.append(items.get(i));
        }
        if (items.size() > n) {
            sb.append(" +").append(items.size() - n).append(" more");
        }
        return sb.toString();
    }
}
