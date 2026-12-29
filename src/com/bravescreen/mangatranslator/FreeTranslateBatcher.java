package com.bravescreen.mangatranslator;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java batching and marker-parsing helper for the Online No-Key (free gtx) translator.
 * Packs all speech bubbles on a page into one tiny POST payload with resilient indexed markers
 * so bubble ordering never drifts. Zero Android dependencies (JVM unit-testable).
 */
public final class FreeTranslateBatcher {
    private static final Pattern MARKER_PATTERN = Pattern.compile("\\[\\[\\[\\s*(\\d+)\\s*\\]\\]\\]");
    private static final Map<String, String> TARGET_CODES;

    static {
        Map<String, String> m = new LinkedHashMap<>();
        // English & Indian languages
        m.put("english", "en");
        m.put("hindi", "hi");
        m.put("bengali", "bn");
        m.put("telugu", "te");
        m.put("marathi", "mr");
        m.put("tamil", "ta");
        m.put("gujarati", "gu");
        m.put("kannada", "kn");
        m.put("malayalam", "ml");
        m.put("punjabi", "pa");
        m.put("urdu", "ur");
        m.put("odia", "or");
        m.put("nepali", "ne");
        // East & Southeast Asian
        m.put("japanese", "ja");
        m.put("korean", "ko");
        m.put("chinese (simplified)", "zh-CN");
        m.put("chinese (traditional)", "zh-TW");
        m.put("indonesian", "id");
        m.put("malay", "ms");
        m.put("filipino", "tl");
        m.put("thai", "th");
        m.put("vietnamese", "vi");
        // European
        m.put("spanish", "es");
        m.put("french", "fr");
        m.put("german", "de");
        m.put("italian", "it");
        m.put("portuguese", "pt");
        m.put("russian", "ru");
        m.put("ukrainian", "uk");
        m.put("polish", "pl");
        m.put("dutch", "nl");
        m.put("swedish", "sv");
        m.put("norwegian", "no");
        m.put("danish", "da");
        m.put("finnish", "fi");
        m.put("czech", "cs");
        m.put("slovak", "sk");
        m.put("romanian", "ro");
        m.put("hungarian", "hu");
        m.put("bulgarian", "bg");
        m.put("croatian", "hr");
        m.put("slovenian", "sl");
        m.put("greek", "el");
        m.put("catalan", "ca");
        m.put("turkish", "tr");
        // Middle East, Africa & Others
        m.put("arabic", "ar");
        m.put("persian", "fa");
        m.put("hebrew", "he");
        m.put("swahili", "sw");
        m.put("georgian", "ka");
        m.put("icelandic", "is");
        m.put("welsh", "cy");
        TARGET_CODES = Collections.unmodifiableMap(m);
    }

    private FreeTranslateBatcher() {}

    public static String targetLangCode(String targetLangName) {
        if (targetLangName == null) return "en";
        String key = targetLangName.trim().toLowerCase();
        String code = TARGET_CODES.get(key);
        return code != null ? code : ((key.length() == 2 || key.equals("zh-cn") || key.equals("zh-tw")) ? key : "en");
    }

    /** Packs multiple lines with [[[i]]] anchors so a single HTTP POST translates an entire page. */
    public static String packBatch(List<String> lines) {
        if (lines == null || lines.isEmpty()) return "";
        if (lines.size() == 1) {
            return OfflineTextParser.normalizeOcrText(lines.get(0));
        }
        StringBuilder sb = new StringBuilder(lines.size() * 48);
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append("[[[").append(i).append("]]] ")
              .append(OfflineTextParser.normalizeOcrText(lines.get(i)));
        }
        return sb.toString();
    }

    /**
     * Unpacks a batch response using tolerant [[[i]]] matching (handles whitespace added by MT).
     * Missing entries remain null so the caller can retry just those individual bubbles.
     */
    public static String[] unpackBatch(String translated, int expectedCount) {
        String[] out = new String[Math.max(0, expectedCount)];
        if (expectedCount <= 0 || translated == null) return out;
        String trimmed = translated.trim();
        if (trimmed.isEmpty()) return out;

        if (expectedCount == 1) {
            out[0] = MARKER_PATTERN.matcher(trimmed).replaceAll("").trim();
            return out;
        }

        Matcher m = MARKER_PATTERN.matcher(translated);
        int prevIdx = -1;
        int prevEnd = -1;
        while (m.find()) {
            if (prevIdx >= 0 && prevIdx < expectedCount) {
                String seg = translated.substring(prevEnd, m.start()).trim();
                if (!seg.isEmpty()) out[prevIdx] = seg;
            }
            try {
                prevIdx = Integer.parseInt(m.group(1));
            } catch (Exception e) {
                prevIdx = -1;
            }
            prevEnd = m.end();
        }
        if (prevIdx >= 0 && prevIdx < expectedCount) {
            String seg = translated.substring(prevEnd).trim();
            if (!seg.isEmpty()) out[prevIdx] = seg;
        }
        return out;
    }
}
