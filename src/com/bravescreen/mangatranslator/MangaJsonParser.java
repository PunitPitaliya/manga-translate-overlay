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
        List<String> langs = new ArrayList<>();
        if (ja) langs.add("Japanese (vertical right-to-left & horizontal; ignore separate furigana ruby text)");
        if (ko) langs.add("Korean (manhwa/webtoon vertical & horizontal)");
        if (zh) langs.add("Chinese (Simplified & Traditional manhua)");
        if (langs.isEmpty()) {
            langs.add("Japanese, Korean, or Chinese");
        }
        String joined = String.join(", ", langs);
        String tgt = (targetLang == null || targetLang.trim().isEmpty()) ? "English" : targetLang.trim();

        return "You are an expert manga, manhwa, and manhua OCR translator.\n"
                + "Find ALL readable speech bubbles, narration boxes, signs, and important dialogue on this screenshot written in: " + joined + ".\n"
                + "Also translate visible foreign webpage/UI headings only if relevant to reading the comic; ignore browser address bar, status bar, and navigation buttons.\n"
                + "Translate each text region naturally and accurately into " + tgt + ", keeping character tone and reading order.\n"
                + "Return ONLY valid JSON with this exact schema:\n"
                + "{\"blocks\":[{\"box_2d\":[ymin,xmin,ymax,xmax],\"orig\":\"source\",\"text\":\"translation\",\"lang\":\"ja|ko|zh\"}]}\n"
                + "Rules:\n"
                + "- box_2d values must be integers from 0 to 1000 normalized to the full image.\n"
                + "- Tightly wrap each speech bubble so the translated box fits inside cleanly.\n"
                + "- No duplicate bubbles. Return {\"blocks\":[]} if there is no foreign comic text.";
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
            String lang = asString(m.get("lang")).trim().toLowerCase();
            if (lang.length() > 2) lang = lang.substring(0, 2);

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
