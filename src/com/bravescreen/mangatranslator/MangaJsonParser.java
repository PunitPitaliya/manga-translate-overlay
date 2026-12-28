package com.bravescreen.mangatranslator;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java manga OCR prompt builder and strict JSON block parser.
 * Zero Android dependencies so it runs cleanly under JVM unit tests too.
 */
public final class MangaJsonParser {
    private MangaJsonParser() {}

    public static String buildPrompt(String targetLang, boolean ja, boolean ko, boolean zh) {
        List<String> codes = new ArrayList<>();
        if (ja) codes.add("ja");
        if (ko) codes.add("ko");
        if (zh) {
            codes.add("zh-CN");
            codes.add("zh-TW");
        }
        return buildPrompt(targetLang, codes);
    }

    public static String buildPrompt(String targetLang, List<String> sourceCodes) {
        List<String> langs = new ArrayList<>();
        if (sourceCodes != null) {
            for (String code : sourceCodes) {
                String desc = describeSourceLang(code);
                if (desc != null && !langs.contains(desc)) {
                    langs.add(desc);
                }
            }
        }
        if (langs.isEmpty()) {
            langs.add("Japanese, Korean, Chinese (Simplified & Traditional)");
        }
        String joined = String.join(", ", langs);
        String tgt = (targetLang == null || targetLang.trim().isEmpty()) ? "English" : targetLang.trim();

        return "You are a professional manga, manhwa, manhua, and comic localizer and OCR translator.\n"
                + "First understand the ENTIRE page context (who is speaking, mood, action, and relationship between characters) before translating individual bubbles.\n"
                + "Find ALL readable speech bubbles, narration boxes, signs, and important dialogue on this screenshot written in: " + joined + ".\n"
                + "Ignore text already written in " + tgt + ", and ignore browser address bar, status bar, and navigation buttons.\n"
                + "Natural translation rules (CRITICAL):\n"
                + "- Translate into natural, fluent, everyday spoken " + tgt + " — NEVER stiff, robotic, or word-for-word literal translation.\n"
                + "- Match each character's voice and emotion (casual, rude, shy, dramatic, formal, comedic) using natural contractions, phrasing, and punctuation (..., !?, —).\n"
                + "- Infer omitted subjects and pronouns (I, you, we, he, she, they) from page context instead of producing awkward fragments.\n"
                + "- Adapt idioms, slang, jokes, and cultural expressions by meaning so sentences read smoothly like a published comic.\n"
                + "- Keep phrasing concise enough to fit comfortably inside the speech bubble, reading vertical text right-to-left top-to-bottom and horizontal text left-to-right top-to-bottom.\n"
                + "- If a single sentence splits across two connected bubbles, translate it as one natural flowing sentence split naturally across those boxes.\n"
                + "Return ONLY valid JSON with this exact schema:\n"
                + "{\"blocks\":[{\"box_2d\":[ymin,xmin,ymax,xmax],\"orig\":\"source\",\"text\":\"translation\",\"lang\":\"ja|ko|zh-CN|zh-TW|fr|es|it|pt|th|id|vi|ru\"}]}\n"
                + "Schema rules:\n"
                + "- box_2d values must be integers from 0 to 1000 normalized to the full image.\n"
                + "- Tightly wrap each speech bubble so the translated box fits inside cleanly.\n"
                + "- Use lang=\"zh-CN\" for Simplified Chinese and lang=\"zh-TW\" for Traditional Chinese.\n"
                + "- No duplicate bubbles. Return {\"blocks\":[]} if there is no matching comic text.";
    }

    private static String describeSourceLang(String code) {
        if (code == null) return null;
        switch (normalizeLangCode(code)) {
            case "ja": return "Japanese (vertical RTL & horizontal manga; ignore separate furigana ruby text)";
            case "ko": return "Korean (manhwa/webtoon vertical & horizontal)";
            case "zh-CN": return "Chinese Simplified (Mainland manhua & webcomics)";
            case "zh-TW": return "Chinese Traditional (Taiwan/Hong Kong manhua, vertical RTL & horizontal)";
            case "fr": return "French (bande dessinee / manfra)";
            case "es": return "Spanish (manga / comic en espanol)";
            case "it": return "Italian (fumetti / manga)";
            case "pt": return "Portuguese (Brazilian/European comics & manga)";
            case "th": return "Thai (webtoons / comics)";
            case "id": return "Indonesian (komik / webtoons)";
            case "vi": return "Vietnamese (truyen tranh / comics)";
            case "ru": return "Russian (manga / comics)";
            default: return null;
        }
    }

    /**
     * Normalizes Vision AI language tags while preserving zh-CN vs zh-TW distinction.
     */
    public static String normalizeLangCode(String raw) {
        if (raw == null) return "";
        String lower = raw.trim().toLowerCase().replace('_', '-');
        if (lower.isEmpty()) return "";
        if (lower.equals("zh-cn") || lower.equals("zh-hans") || lower.equals("zh-sg") || lower.equals("chs") || lower.equals("simplified")) {
            return "zh-CN";
        }
        if (lower.equals("zh-tw") || lower.equals("zh-hant") || lower.equals("zh-hk") || lower.equals("zh-mo") || lower.equals("cht") || lower.equals("traditional")) {
            return "zh-TW";
        }
        if (lower.startsWith("zh")) return "zh-CN";
        if (lower.length() > 2) return lower.substring(0, 2);
        return lower;
    }

    /**
     * Parses Vision AI JSON output tolerating markdown code fences or leading/trailing prose.
     * Uses a minimal self-contained JSON parser so unit tests require zero org.json JAR.
     */
    public static List<MangaBlock> parseBlocks(String raw) {
        List<MangaBlock> out = new ArrayList<>();
        if (raw == null) return out;
        String s = raw.trim();
        if (s.startsWith("```")) {
            int firstNl = s.indexOf('\n');
            if (firstNl >= 0) s = s.substring(firstNl + 1);
            int lastFence = s.lastIndexOf("```");
            if (lastFence >= 0) s = s.substring(0, lastFence);
            s = s.trim();
        }

        int objStart = s.indexOf('{');
        int objEnd = s.lastIndexOf('}');
        if (objStart >= 0 && objEnd > objStart) {
            s = s.substring(objStart, objEnd + 1);
        } else {
            return out;
        }

        Object parsed = new MiniJson(s).parse();
        if (!(parsed instanceof java.util.Map)) return out;
        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> root = (java.util.Map<String, Object>) parsed;
        Object blocksObj = root.get("blocks");
        if (!(blocksObj instanceof List)) return out;

        for (Object item : (List<?>) blocksObj) {
            if (!(item instanceof java.util.Map)) continue;
            @SuppressWarnings("unchecked")
            java.util.Map<String, Object> m = (java.util.Map<String, Object>) item;
            String text = asString(m.get("text")).trim();
            if (text.isEmpty()) continue;
            Object boxObj = m.get("box_2d");
            if (!(boxObj instanceof List)) continue;
            List<?> coords = (List<?>) boxObj;
            if (coords.size() != 4) continue;

            int yMin = clampCoord(asDouble(coords.get(0)));
            int xMin = clampCoord(asDouble(coords.get(1)));
            int yMax = clampCoord(asDouble(coords.get(2)));
            int xMax = clampCoord(asDouble(coords.get(3)));
            if (yMax <= yMin + 4 || xMax <= xMin + 4) continue;

            String orig = asString(m.get("orig")).trim();
            String lang = normalizeLangCode(asString(m.get("lang")));

            out.add(new MangaBlock(yMin, xMin, yMax, xMax, orig, text, lang));
        }
        return out;
    }

    private static int clampCoord(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return 0;
        int i = (int) Math.round(v);
        return Math.max(0, Math.min(1000, i));
    }

    private static double asDouble(Object o) {
        if (o instanceof Number) return ((Number) o).doubleValue();
        if (o instanceof String) {
            try { return Double.parseDouble(((String) o).trim()); } catch (NumberFormatException ignored) {}
        }
        return Double.NaN;
    }

    private static String asString(Object o) {
        return o instanceof String ? (String) o : "";
    }

    /**
     * Minimal RFC 8259 JSON parser (pure JDK, zero external deps).
     */
    public static final class MiniJson {
        private final String s;
        private int i;

        public MiniJson(String s) {
            this.s = s;
            this.i = 0;
        }

        public Object parse() {
            skipWs();
            if (i >= s.length()) return null;
            char c = s.charAt(i);
            if (c == '{') return parseObj();
            if (c == '[') return parseArr();
            if (c == '"') return parseStr();
            if (c == 't' && s.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
            if (c == 'f' && s.startsWith("false", i)) { i += 5; return Boolean.FALSE; }
            if (c == 'n' && s.startsWith("null", i)) { i += 4; return null; }
            return parseNum();
        }

        private java.util.Map<String, Object> parseObj() {
            java.util.Map<String, Object> map = new java.util.LinkedHashMap<>();
            i++; // '{'
            skipWs();
            if (i < s.length() && s.charAt(i) == '}') { i++; return map; }
            while (i < s.length()) {
                skipWs();
                if (i >= s.length() || s.charAt(i) != '"') break;
                String k = parseStr();
                skipWs();
                if (i < s.length() && s.charAt(i) == ':') i++;
                Object v = parse();
                map.put(k, v);
                skipWs();
                if (i < s.length() && s.charAt(i) == ',') { i++; continue; }
                if (i < s.length() && s.charAt(i) == '}') { i++; break; }
                break;
            }
            return map;
        }

        private List<Object> parseArr() {
            List<Object> list = new ArrayList<>();
            i++; // '['
            skipWs();
            if (i < s.length() && s.charAt(i) == ']') { i++; return list; }
            while (i < s.length()) {
                list.add(parse());
                skipWs();
                if (i < s.length() && s.charAt(i) == ',') { i++; continue; }
                if (i < s.length() && s.charAt(i) == ']') { i++; break; }
                break;
            }
            return list;
        }

        private String parseStr() {
            i++; // '"'
            StringBuilder sb = new StringBuilder();
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '"') return sb.toString();
                if (c == '\\' && i < s.length()) {
                    char e = s.charAt(i++);
                    switch (e) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (i + 4 <= s.length()) {
                                String hex = s.substring(i, i + 4);
                                try {
                                    sb.append((char) Integer.parseInt(hex, 16));
                                } catch (NumberFormatException ignored) {}
                                i += 4;
                            }
                            break;
                        default: sb.append(e);
                    }
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        private Number parseNum() {
            int start = i;
            if (i < s.length() && s.charAt(i) == '-') i++;
            while (i < s.length()) {
                char c = s.charAt(i);
                if ((c >= '0' && c <= '9') || c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') i++;
                else break;
            }
            String num = s.substring(start, i);
            try { return Double.parseDouble(num); } catch (NumberFormatException e) { return 0; }
        }

        private void skipWs() {
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t') i++;
                else break;
            }
        }
    }
}
