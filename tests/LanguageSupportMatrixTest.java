package com.bravescreen.mangatranslator;

import java.util.Arrays;
import java.util.Collections;

public final class LanguageSupportMatrixTest {
    private static int passed = 0;

    private static void ok(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
        passed++;
    }

    public static void main(String[] args) {
        // 1. Offline OCR coverage counts match OcrEngine exactly (21/30 supported, 9 Vision-only)
        String[] allSources = {
                "ja", "ko", "zh-CN", "zh-TW",
                "en", "de", "fr", "es", "it", "pt", "pl", "tr", "nl", "sv", "cs",
                "th", "id", "vi", "ms", "tl",
                "hi", "mr", "bn", "ta", "te", "ur",
                "ru", "uk", "ar", "fa"
        };
        int offlineCount = 0;
        int visionOnlyCount = 0;
        for (String code : allSources) {
            if (LanguageSupportMatrix.isOfflineOcrSupported(code)) offlineCount++;
            else visionOnlyCount++;
        }
        ok(offlineCount == LanguageSupportMatrix.OFFLINE_OCR_COUNT, "21 offline OCR scripts, got " + offlineCount);
        ok(visionOnlyCount == LanguageSupportMatrix.VISION_ONLY_OCR_COUNT, "9 Vision-only scripts, got " + visionOnlyCount);
        ok(LanguageSupportMatrix.isOfflineOcrSupported("hi") && LanguageSupportMatrix.isOfflineOcrSupported("mr"),
                "Devanagari HI/MR bundled offline");
        ok(!LanguageSupportMatrix.isOfflineOcrSupported("th") && !LanguageSupportMatrix.isOfflineOcrSupported("ar")
                && !LanguageSupportMatrix.isOfflineOcrSupported("ru"), "Thai/Arabic/Russian require Vision AI OCR");

        // 2. ML Kit Translate target support (4 excluded)
        ok(!LanguageSupportMatrix.isMlKitTranslateSupported("Malayalam"), "Malayalam excluded from ML Kit");
        ok(!LanguageSupportMatrix.isMlKitTranslateSupported("Punjabi"), "Punjabi excluded from ML Kit");
        ok(!LanguageSupportMatrix.isMlKitTranslateSupported("Odia"), "Odia excluded from ML Kit");
        ok(!LanguageSupportMatrix.isMlKitTranslateSupported("Nepali"), "Nepali excluded from ML Kit");
        ok(LanguageSupportMatrix.isMlKitTranslateSupported("English"), "English supported by ML Kit");
        ok(LanguageSupportMatrix.isMlKitTranslateSupported("Hindi"), "Hindi supported by ML Kit");

        // 3. Offline AI reports
        LanguageSupportMatrix.TrustReport goodOffline = LanguageSupportMatrix.buildReport(
                "offline", Arrays.asList("ja", "ko", "zh-CN", "zh-TW"), "English");
        ok(goodOffline.status == LanguageSupportMatrix.STATUS_GOOD, "East Asian offline -> GOOD");
        ok(goodOffline.detail.toLowerCase().contains("zero"), "offline detail clearly states zero upload");

        LanguageSupportMatrix.TrustReport warnOffline = LanguageSupportMatrix.buildReport(
                "offline", Collections.singletonList("th"), "English");
        ok(warnOffline.status == LanguageSupportMatrix.STATUS_WARN, "Thai-only offline -> WARN");
        ok(warnOffline.headline.contains("Thai"), "Thai warning names Thai");

        LanguageSupportMatrix.TrustReport partialTarget = LanguageSupportMatrix.buildReport(
                "offline", Collections.singletonList("ja"), "Malayalam");
        ok(partialTarget.status == LanguageSupportMatrix.STATUS_PARTIAL, "Malayalam offline -> PARTIAL");
        ok(!partialTarget.targetMlKitSupported, "flags Malayalam unsupported by ML Kit");

        LanguageSupportMatrix.TrustReport mixedNoKey = LanguageSupportMatrix.buildReport(
                "nokey", Arrays.asList("ja", "ru"), "Hindi");
        ok(mixedNoKey.status == LanguageSupportMatrix.STATUS_PARTIAL, "mixed Online Free -> PARTIAL");
        ok(mixedNoKey.detail.contains("translate.googleapis.com"), "Online Free discloses endpoint honestly");

        LanguageSupportMatrix.TrustReport vision = LanguageSupportMatrix.buildReport(
                "vision", Arrays.asList("th", "ar"), "Malayalam");
        ok(vision.status == LanguageSupportMatrix.STATUS_GOOD, "Vision AI handles all scripts -> GOOD");
        ok(vision.detail.toLowerCase().contains("https"), "Vision AI discloses HTTPS transfer");

        // 4. Data flow summaries
        ok(LanguageSupportMatrix.dataFlowForMode("offline").contains("On-device"), "offline data flow");
        ok(LanguageSupportMatrix.dataFlowForMode("nokey").contains("translate.googleapis.com"), "nokey data flow");
        ok(LanguageSupportMatrix.dataFlowForMode("vision").contains("no backup"), "vision data flow");

        System.out.println("LanguageSupportMatrixTest PASSED (" + passed + " assertions)");
    }
}
