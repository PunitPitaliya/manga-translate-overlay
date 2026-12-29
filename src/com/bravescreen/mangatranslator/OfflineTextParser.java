package com.bravescreen.mangatranslator;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java prompt builder, vertical-OCR normalizer, script detector, and numbered-output parser
 * for offline on-device LLM manga translation. Zero Android dependencies (JVM unit-testable).
 */
public final class OfflineTextParser {
    private static final Pattern THINK_BLOCK = Pattern.compile("<think>.*?</think>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern UNCLOSED_THINK = Pattern.compile("<think>.*$", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern LINE_INDEX = Pattern.compile("^\\s*(?:\\[(\\d+)\\]|\\((\\d+)\\)|(\\d+)[.):：])\\s*(.*)$");

    private OfflineTextParser() {}

    /** Returns a compact native-script reminder so small local LLMs don't echo English or output romanized Hinglish. */
    public static String targetScriptHint(String targetLang) {
        if (targetLang == null) return "";
        String k = targetLang.trim().toLowerCase(java.util.Locale.ROOT);
        switch (k) {
            case "hindi": case "marathi": case "nepali": return " (use Devanagari script, e.g. हिन्दी — no English/romanization)";
            case "bengali": return " (use Bengali script — no English/romanization)";
            case "tamil": return " (use Tamil script — no English/romanization)";
            case "telugu": return " (use Telugu script — no English/romanization)";
            case "gujarati": return " (use Gujarati script)";
            case "kannada": return " (use Kannada script)";
            case "malayalam": return " (use Malayalam script)";
            case "punjabi": return " (use Gurmukhi script)";
            case "odia": return " (use Odia script)";
            case "urdu": return " (use Urdu/Arabic script)";
            case "arabic": return " (use Arabic script)";
            case "persian": return " (use Persian script)";
            case "hebrew": return " (use Hebrew script)";
            case "russian": case "ukrainian": case "bulgarian": return " (use Cyrillic script)";
            case "greek": return " (use Greek script)";
            case "georgian": return " (use Georgian script)";
            case "japanese": return " (use Japanese kana/kanji)";
            case "korean": return " (use Korean Hangul)";
            case "chinese (simplified)": return " (use Simplified Chinese characters)";
            case "chinese (traditional)": return " (use Traditional Chinese characters)";
            case "thai": return " (use Thai script)";
            default: return "";
        }
    }

    /** Compact system instruction (~45 tokens) tuned for fast prefill, natural dialogue, and strict target script. */
    public static String buildSystemInstruction(String targetLang) {
        String lang = (targetLang == null || targetLang.trim().isEmpty()) ? "English" : targetLang.trim();
        return "Translate numbered bubbles into natural " + lang + targetScriptHint(lang)
                + ". Never echo source text. Output ONLY [N] lines.";
    }

    /** Formats all speech bubbles from a single page together so the local LLM gets full page context. */
    public static String buildBatchPrompt(List<String> lines, String targetLang) {
        String lang = (targetLang == null || targetLang.trim().isEmpty()) ? "English" : targetLang.trim();
        StringBuilder sb = new StringBuilder(Math.max(160, lines.size() * 64));
        sb.append("Translate into ").append(lang).append(targetScriptHint(lang)).append(":\n");
        for (int i = 0; i < lines.size(); i++) {
            String cleaned = normalizeOcrText(lines.get(i));
            sb.append("[").append(i + 1).append("] ").append(cleaned).append('\n');
        }
        return sb.toString().trim();
    }

    /**
     * Single-message instruction format recommended for Tencent Hy-MT2-1.8B
     * (translation-tuned model that expects instruction + text in one user message, no system role).
     */
    public static String buildHyMt2Prompt(List<String> lines, String targetLang) {
        String lang = (targetLang == null || targetLang.trim().isEmpty()) ? "English" : targetLang.trim();
        StringBuilder sb = new StringBuilder(Math.max(180, lines.size() * 64));
        sb.append("Translate the following numbered manga bubbles into natural, conversational ")
                .append(lang)
                .append(targetScriptHint(lang))
                .append(". Keep the exact [N] numbering, one per line. Never leave lines untranslated. Only output the translated lines:\n\n");
        for (int i = 0; i < lines.size(); i++) {
            String cleaned = normalizeOcrText(lines.get(i));
            sb.append("[").append(i + 1).append("] ").append(cleaned).append('\n');
        }
        return sb.toString().trim();
    }

    /**
     * Single-message prompt tailored to Tencent Hy-MT3-1.8B's verified README wording (102 languages).
     */
    public static String buildHyMt3Prompt(List<String> lines, String targetLang) {
        String lang = (targetLang == null || targetLang.trim().isEmpty()) ? "English" : targetLang.trim();
        StringBuilder sb = new StringBuilder(Math.max(180, lines.size() * 64));
        sb.append("Translate the following numbered comic lines into natural spoken ")
                .append(lang)
                .append(targetScriptHint(lang))
                .append(". Keep each [N] tag on its own line. Note that you should only output the translated result without any additional explanation:\n\n");
        for (int i = 0; i < lines.size(); i++) {
            String cleaned = normalizeOcrText(lines.get(i));
            sb.append("[").append(i + 1).append("] ").append(cleaned).append('\n');
        }
        return sb.toString().trim();
    }

    /** True when the target script typically expands into more tokens per source character (Indic, Arabic, CJK, etc.). */
    public static boolean isComplexTargetScript(String targetLang) {
        if (targetLang == null) return false;
        String k = targetLang.trim().toLowerCase(java.util.Locale.ROOT);
        switch (k) {
            case "hindi": case "marathi": case "nepali": case "bengali":
            case "tamil": case "telugu": case "gujarati": case "kannada":
            case "malayalam": case "punjabi": case "odia": case "urdu":
            case "arabic": case "persian": case "hebrew": case "thai":
            case "georgian": case "greek": case "russian": case "ukrainian":
            case "bulgarian": case "japanese": case "korean":
            case "chinese (simplified)": case "chinese (traditional)":
                return true;
            default:
                return false;
        }
    }

    /**
     * Computes a tight per-page maxOutputTokens cap (128..768) so runaway repetition stops quickly
     * without clipping normal manga pages, reducing RAM/KV pressure on 8 GB phones.
     */
    public static int estimateMaxOutputTokens(List<String> origLines, String targetLang) {
        if (origLines == null || origLines.isEmpty()) return 128;
        int totalChars = 0;
        for (String s : origLines) {
            totalChars += normalizeOcrText(s).length();
        }
        double perChar = isComplexTargetScript(targetLang) ? 2.2 : 1.5;
        int est = 36 + origLines.size() * 10 + (int) Math.ceil(totalChars * perChar);
        int rounded = ((est + 31) / 32) * 32;
        return Math.max(128, Math.min(768, rounded));
    }

    /** Marker-free prompt for 1-bubble pages or targeted single-bubble retries (prevents [1] echoing). */
    public static String buildSingleBubblePrompt(String orig, String srcCode, String targetLang, boolean isHyMt3) {
        String lang = (targetLang == null || targetLang.trim().isEmpty()) ? "English" : targetLang.trim();
        String cleaned = normalizeOcrText(orig);
        String srcHint = "";
        if (srcCode != null && !srcCode.trim().isEmpty() && !"auto".equalsIgnoreCase(srcCode.trim())) {
            String srcName = LanguageSupportMatrix.shortName(srcCode.trim());
            if (srcName != null && !srcName.isEmpty()) {
                srcHint = " from " + srcName;
            }
        }
        if (isHyMt3) {
            return "Translate the following comic line" + srcHint + " into natural spoken " + lang
                    + targetScriptHint(lang)
                    + ". Note that you should only output the translated result without any additional explanation:\n\n"
                    + cleaned;
        }
        return "Translate this comic dialogue" + srcHint + " into natural spoken " + lang
                + targetScriptHint(lang)
                + ". Never echo the source text. Output ONLY the translation:\n\n"
                + cleaned;
    }

    /** True if text is just punctuation, numbers, or a short all-caps acronym (e.g. OK, HP, TV, RPG). */
    public static boolean isShortAcronymOrNumber(String text) {
        if (text == null) return true;
        int letters = 0;
        boolean allAsciiUpper = true;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isLetter(ch)) {
                letters++;
                if (ch < 'A' || ch > 'Z') allAsciiUpper = false;
            }
        }
        return letters == 0 || (letters <= 4 && allAsciiUpper);
    }

    /**
     * Compares source and translated strings ignoring case, quotes, whitespace, and punctuation.
     * Catches near-verbatim echoes like "Wait!" -> "Wait." or "What are you doing?" -> "What are you doing".
     */
    public static boolean isEffectivelyUnchanged(String orig, String translated) {
        if (orig == null || translated == null) return true;
        String a = stripForCompare(orig);
        String b = stripForCompare(translated);
        if (b.isEmpty()) return true;
        if (a.isEmpty()) return false;
        return a.equals(b);
    }

    private static String stripForCompare(String s) {
        return s.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", "");
    }

    /**
     * Returns true when a strictly non-Latin target language (Hindi, Bengali, Tamil, Arabic, Russian,
     * Japanese, Korean, Chinese, Thai, etc.) receives output containing zero characters from its target script.
     * Catches untranslated English echoes and romanized outputs like Hinglish for Hindi.
     */
    public static boolean isWrongTargetScript(String translated, String targetLang) {
        if (translated == null || targetLang == null) return false;
        String k = targetLang.trim().toLowerCase(java.util.Locale.ROOT);
        if (!requiresNonLatinScript(k)) return false;
        if (isShortAcronymOrNumber(translated)) return false;

        int letters = 0;
        int targetChars = 0;
        for (int i = 0; i < translated.length(); i++) {
            char ch = translated.charAt(i);
            if (Character.isLetter(ch)) letters++;
            if (matchesTargetScript(ch, k)) targetChars++;
        }
        return letters >= 3 && targetChars == 0;
    }

    public static boolean requiresNonLatinScript(String targetLangLower) {
        switch (targetLangLower) {
            case "hindi": case "marathi": case "nepali":
            case "bengali": case "punjabi": case "gujarati":
            case "odia": case "tamil": case "telugu":
            case "kannada": case "malayalam": case "thai":
            case "georgian": case "hebrew": case "arabic":
            case "persian": case "urdu": case "russian":
            case "ukrainian": case "bulgarian": case "greek":
            case "japanese": case "korean":
            case "chinese (simplified)": case "chinese (traditional)":
                return true;
            default:
                return false;
        }
    }

    private static boolean matchesTargetScript(char ch, String k) {
        switch (k) {
            case "hindi": case "marathi": case "nepali":
                return ch >= 0x0900 && ch <= 0x097F;
            case "bengali":
                return ch >= 0x0980 && ch <= 0x09FF;
            case "punjabi":
                return ch >= 0x0A00 && ch <= 0x0A7F;
            case "gujarati":
                return ch >= 0x0A80 && ch <= 0x0AFF;
            case "odia":
                return ch >= 0x0B00 && ch <= 0x0B7F;
            case "tamil":
                return ch >= 0x0B80 && ch <= 0x0BFF;
            case "telugu":
                return ch >= 0x0C00 && ch <= 0x0C7F;
            case "kannada":
                return ch >= 0x0C80 && ch <= 0x0CFF;
            case "malayalam":
                return ch >= 0x0D00 && ch <= 0x0D7F;
            case "thai":
                return ch >= 0x0E00 && ch <= 0x0E7F;
            case "georgian":
                return ch >= 0x10A0 && ch <= 0x10FF;
            case "hebrew":
                return ch >= 0x0590 && ch <= 0x05FF;
            case "arabic": case "persian": case "urdu":
                return (ch >= 0x0600 && ch <= 0x06FF)
                        || (ch >= 0x0750 && ch <= 0x077F)
                        || (ch >= 0xFB50 && ch <= 0xFDFF)
                        || (ch >= 0xFE70 && ch <= 0xFEFF);
            case "russian": case "ukrainian": case "bulgarian":
                return ch >= 0x0400 && ch <= 0x04FF;
            case "greek":
                return ch >= 0x0370 && ch <= 0x03FF;
            case "japanese":
                return (ch >= 0x3040 && ch <= 0x30FF)
                        || (ch >= 0x31F0 && ch <= 0x31FF)
                        || (ch >= 0x4E00 && ch <= 0x9FFF)
                        || (ch >= 0x3400 && ch <= 0x4DBF);
            case "korean":
                return (ch >= 0xAC00 && ch <= 0xD7AF)
                        || (ch >= 0x1100 && ch <= 0x11FF)
                        || (ch >= 0x3130 && ch <= 0x318F);
            case "chinese (simplified)": case "chinese (traditional)":
                return (ch >= 0x4E00 && ch <= 0x9FFF)
                        || (ch >= 0x3400 && ch <= 0x4DBF);
            default:
                return false;
        }
    }

    /**
     * Extracts ONLY completed [N] lines while streaming tokens from a local LLM, so bubbles
     * pop in flicker-free as soon as each newline or subsequent [M] marker arrives.
     * Any unclosed &lt;think&gt; block is ignored completely.
     */
    public static String[] parseCompletedNumberedLines(String partialReply, int expectedCount) {
        String[] out = new String[Math.max(0, expectedCount)];
        if (partialReply == null || partialReply.isEmpty() || expectedCount <= 0) return out;
        String lower = partialReply.toLowerCase(java.util.Locale.ROOT);
        boolean unclosedThink = lower.lastIndexOf("<think>") > lower.lastIndexOf("</think>");
        boolean endsWithNewline = !unclosedThink
                && (partialReply.endsWith("\n") || partialReply.endsWith("\r"));
        String cleaned = stripThinking(partialReply).replace("\r\n", "\n").replace('\r', '\n');
        if (cleaned.isEmpty()) return out;

        String[] rawLines = cleaned.split("\n", -1);
        int completedBoundary = endsWithNewline ? rawLines.length : rawLines.length - 1;
        for (int i = 0; i < completedBoundary; i++) {
            String line = rawLines[i].trim();
            if (line.isEmpty()) continue;
            Matcher m = LINE_INDEX.matcher(line);
            if (!m.matches()) continue;
            String numStr = m.group(1) != null ? m.group(1) : (m.group(2) != null ? m.group(2) : m.group(3));
            int idx = parseIntSafe(numStr) - 1;
            String val = stripWrappingQuotes(m.group(4).trim());
            if (idx >= 0 && idx < expectedCount && !val.isEmpty()) {
                out[idx] = val;
            }
        }
        return out;
    }

    /**
     * Collapses vertical CJK/Kana/Hangul OCR line breaks ("何\nを\nし\nて") into fluent text ("何をして"),
     * while turning Latin line breaks into single spaces so translators don't break sentences mid-clause.
     */
    public static String normalizeOcrText(String raw) {
        if (raw == null) return "";
        String s = raw.replace("\r\n", "\n").replace('\r', '\n').trim();
        if (s.isEmpty()) return "";
        String[] parts = s.split("\\n+");
        if (parts.length == 1) {
            return parts[0].trim().replaceAll("\\s{2,}", " ");
        }
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i].trim();
            if (part.isEmpty()) continue;
            if (out.length() > 0) {
                char prev = out.charAt(out.length() - 1);
                char next = part.charAt(0);
                // Join CJK/Kana/Hangul characters directly without inserting artificial spaces.
                if (isCjkOrKana(prev) && isCjkOrKana(next)) {
                    // no separator
                } else {
                    out.append(' ');
                }
            }
            out.append(part);
        }
        return out.toString().replaceAll("\\s{2,}", " ").trim();
    }

    /** Removes any <think>...</think> reasoning block and outer markdown fences. */
    public static String stripThinking(String raw) {
        if (raw == null) return "";
        String s = THINK_BLOCK.matcher(raw).replaceAll("");
        s = UNCLOSED_THINK.matcher(s).replaceAll("");
        s = s.trim();
        if (s.startsWith("```")) {
            int firstNl = s.indexOf('\n');
            if (firstNl > 0) s = s.substring(firstNl + 1);
            int endFence = s.lastIndexOf("```");
            if (endFence >= 0) s = s.substring(0, endFence);
        }
        return s.trim();
    }

    /**
     * Parses numbered LLM lines ([1] ..., 1. ..., 1) ...) strictly into a fixed-size array.
     * Unmatched indices remain null so the caller can fall back per line without shifting bubbles.
     */
    public static String[] parseNumberedTranslations(String raw, int expectedCount) {
        String[] out = new String[Math.max(0, expectedCount)];
        if (expectedCount <= 0 || raw == null) return out;

        String cleaned = stripThinking(raw);
        if (cleaned.isEmpty()) return out;

        String[] lines = cleaned.split("\\r?\\n");
        int lastIdx = -1;
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            Matcher m = LINE_INDEX.matcher(trimmed);
            if (m.matches()) {
                String numStr = m.group(1) != null ? m.group(1) : (m.group(2) != null ? m.group(2) : m.group(3));
                int idx = parseIntSafe(numStr) - 1;
                if (idx >= 0 && idx < expectedCount) {
                    String val = stripWrappingQuotes(m.group(4).trim());
                    if (!val.isEmpty()) {
                        out[idx] = val;
                        lastIdx = idx;
                    }
                    continue;
                }
            }
            // Append wrapped continuation line to previous bubble if it isn't a generic preamble.
            if (lastIdx >= 0 && !trimmed.toLowerCase().startsWith("here ") && !trimmed.toLowerCase().startsWith("sure")) {
                out[lastIdx] = (out[lastIdx] + " " + stripWrappingQuotes(trimmed)).trim();
            }
        }

        // Single-bubble convenience: if model skipped "[1]" on a 1-bubble page, take the cleaned reply directly.
        if (expectedCount == 1 && out[0] == null && !cleaned.isEmpty()) {
            out[0] = stripWrappingQuotes(cleaned.replaceAll("\\s+", " ").trim());
            return out;
        }

        // Multi-bubble fallback: if the local LLM omitted [N] markers but returned the exact number of lines, map 1:1.
        boolean anyParsed = false;
        for (String v : out) {
            if (v != null) { anyParsed = true; break; }
        }
        if (!anyParsed && expectedCount > 1) {
            java.util.List<String> nonEmpty = new java.util.ArrayList<>();
            for (String line : lines) {
                String t = line.trim();
                if (t.isEmpty()) continue;
                String low = t.toLowerCase();
                if (low.startsWith("here ") || low.startsWith("sure") || low.startsWith("translation")) continue;
                nonEmpty.add(stripWrappingQuotes(t));
            }
            if (nonEmpty.size() == expectedCount) {
                for (int i = 0; i < expectedCount; i++) {
                    out[i] = nonEmpty.get(i);
                }
            }
        }
        return out;
    }

    /** Detects manga source language from OCR text using Unicode ranges & user's enabled languages. */
    public static String detectScriptLang(String text, List<String> enabledSourceLangs) {
        if (text == null || text.isEmpty()) {
            return (enabledSourceLangs != null && !enabledSourceLangs.isEmpty()) ? enabledSourceLangs.get(0) : "ja";
        }
        int kana = 0, hangul = 0, cjk = 0, devanagari = 0, bengali = 0, tamil = 0, telugu = 0, thai = 0, arabic = 0, cyrillic = 0, latin = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if ((ch >= 0x3040 && ch <= 0x30FF) || (ch >= 0x31F0 && ch <= 0x31FF)) {
                kana++;
            } else if ((ch >= 0xAC00 && ch <= 0xD7AF) || (ch >= 0x1100 && ch <= 0x11FF) || (ch >= 0x3130 && ch <= 0x318F)) {
                hangul++;
            } else if ((ch >= 0x4E00 && ch <= 0x9FFF) || (ch >= 0x3400 && ch <= 0x4DBF)) {
                cjk++;
            } else if (ch >= 0x0900 && ch <= 0x097F) {
                devanagari++;
            } else if (ch >= 0x0980 && ch <= 0x09FF) {
                bengali++;
            } else if (ch >= 0x0B80 && ch <= 0x0BFF) {
                tamil++;
            } else if (ch >= 0x0C00 && ch <= 0x0C7F) {
                telugu++;
            } else if (ch >= 0x0E00 && ch <= 0x0E7F) {
                thai++;
            } else if (ch >= 0x0600 && ch <= 0x06FF) {
                arabic++;
            } else if (ch >= 0x0400 && ch <= 0x04FF) {
                cyrillic++;
            } else if ((ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') || (ch >= 0x00C0 && ch <= 0x024F) || (ch >= 0x1E00 && ch <= 0x1EFF)) {
                latin++;
            }
        }
        if (kana > 0) return "ja";
        if (hangul > 0) return "ko";
        if (cjk > 0) {
            if (enabledSourceLangs != null) {
                if (enabledSourceLangs.contains("zh-TW") && !enabledSourceLangs.contains("zh-CN")) return "zh-TW";
                if (enabledSourceLangs.contains("zh-CN")) return "zh-CN";
                if (enabledSourceLangs.contains("ja")) return "ja";
            }
            return "zh-CN";
        }
        if (devanagari > 0) {
            if (enabledSourceLangs != null && enabledSourceLangs.contains("mr") && !enabledSourceLangs.contains("hi")) return "mr";
            return "hi";
        }
        if (bengali > 0) return "bn";
        if (tamil > 0) return "ta";
        if (telugu > 0) return "te";
        if (thai > 0) return "th";
        if (arabic > 0) {
            if (enabledSourceLangs != null) {
                if (enabledSourceLangs.contains("ur") && !enabledSourceLangs.contains("ar")) return "ur";
                if (enabledSourceLangs.contains("fa") && !enabledSourceLangs.contains("ar")) return "fa";
            }
            return "ar";
        }
        if (cyrillic > 0) {
            if (enabledSourceLangs != null && enabledSourceLangs.contains("uk") && !enabledSourceLangs.contains("ru")) return "uk";
            return "ru";
        }
        if (latin > 0 && enabledSourceLangs != null) {
            return detectLatinLang(text, enabledSourceLangs);
        }
        return "auto";
    }

    /** Lightweight diacritic + stopword detector for the 15 supported Latin source languages. */
    static String detectLatinLang(String text, List<String> enabledSourceLangs) {
        List<String> latinEnabled = new java.util.ArrayList<>();
        for (String code : enabledSourceLangs) {
            if (isLatinSourceLang(code)) latinEnabled.add(code);
        }
        if (latinEnabled.isEmpty()) return "auto";
        if (latinEnabled.size() == 1) return latinEnabled.get(0);

        String low = " " + text.toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}]+", " ") + " ";
        // Fast unambiguous diacritic checks first (excluding â/ê/ô/ã/õ which also appear in French/Portuguese).
        if (latinEnabled.contains("vi") && text.matches(".*[ăđơưĂĐƠƯảạắằẳẵặấầẩẫậẻẽẹếềểễệỉĩịỏọốồổỗộớờởỡợủũụứừửữựỳỷỹỵ].*")) return "vi";
        if (latinEnabled.contains("tr") && text.matches(".*[ğĞşŞıİ].*")) return "tr";
        if (latinEnabled.contains("pl") && text.matches(".*[ąćęłńśźżĄĆĘŁŃŚŹŻ].*")) return "pl";
        if (latinEnabled.contains("cs") && text.matches(".*[ěščřžůĚŠČŘŽŮ].*")) return "cs";
        if (latinEnabled.contains("de") && text.contains("ß")) return "de";
        if (latinEnabled.contains("pt") && text.matches(".*[ãõÃÕ].*")) return "pt";
        if (latinEnabled.contains("es") && (text.contains("ñ") || text.contains("Ñ") || text.contains("¿") || text.contains("¡"))) return "es";
        if (latinEnabled.contains("sv") && text.matches(".*[åÅ].*")) return "sv";

        String bestCode = "auto";
        int bestScore = 0;
        String[][] hints = {
                {"en", " the ", " you ", " and ", " not ", " what ", " that ", " this ", " are ", " have ", " for ", " with ", " is ", " it ", " my ", " yes ", " hey ", " stop ", " wait ", " don ", " didn ", " won ", " can ", " your ", " we ", " they "},
                {"es", " el ", " la ", " que ", " de ", " por ", " con ", " para ", " los ", " las ", " una ", " pero ", " qué ", " está ", " hola ", " gracias ", " espera ", " vamos ", " ahora "},
                {"fr", " le ", " la ", " les ", " des ", " que ", " pas ", " pour ", " dans ", " est ", " une ", " avec ", " je ", " tu ", " vous ", " mais ", " merci ", " oui ", " non ", " bonjour "},
                {"de", " der ", " die ", " das ", " und ", " ist ", " nicht ", " ich ", " du ", " ein ", " eine ", " mit ", " sie ", " was ", " aber ", " danke ", " nein ", " hallo "},
                {"pt", " que ", " não ", " com ", " para ", " uma ", " você ", " isso ", " está ", " mas ", " os ", " as ", " do ", " da ", " eu ", " obrigado ", " agora "},
                {"it", " che ", " non ", " per ", " con ", " una ", " sono ", " degli ", " della ", " questo ", " ma ", " io ", " tu ", " il ", " ciao ", " grazie ", " aspetta "},
                {"nl", " het ", " een ", " dat ", " niet ", " van ", " met ", " voor ", " maar ", " zijn ", " ik ", " je ", " en ", " op ", " bedankt "},
                {"id", " yang ", " dan ", " tidak ", " ini ", " itu ", " aku ", " kamu ", " untuk ", " dengan ", " dari ", " apa ", " bisa ", " sudah ", " tunggu "},
                {"ms", " yang ", " dan ", " tidak ", " ini ", " itu ", " saya ", " awak ", " untuk ", " dengan ", " daripada ", " boleh ", " sudah "},
                {"tl", " ang ", " ng ", " mga ", " hindi ", " ako ", " ikaw ", " siya ", " ito ", " iyan ", " na ", " sa ", " lang ", " naman ", " salamat "},
                {"pl", " nie ", " jest ", " się ", " jak ", " ale ", " czy ", " tak ", " bardzo ", " tylko ", " to ", " ja ", " ty "},
                {"tr", " bir ", " ve ", " bu ", " ne ", " değil ", " için ", " ben ", " sen ", " çok ", " ama ", " var ", " yok "},
                {"sv", " och ", " att ", " det ", " som ", " jag ", " inte ", " för ", " med ", " är ", " en ", " ett ", " på "},
                {"cs", " že ", " ale ", " jako ", " pro ", " není ", " jsem ", " co ", " tak ", " to ", " se ", " na "},
                {"vi", " không ", " của ", " là ", " và ", " tôi ", " bạn ", " anh ", " em ", " này ", " đó ", " có ", " một "}
        };
        for (String[] row : hints) {
            String code = row[0];
            if (!latinEnabled.contains(code)) continue;
            int score = 0;
            for (int k = 1; k < row.length; k++) {
                if (low.contains(row[k])) score++;
            }
            if (score > bestScore) {
                bestScore = score;
                bestCode = code;
            }
        }
        return bestCode;
    }

    /**
     * Pools text from all Latin bubbles on a page so ambiguous/short bubbles ("Gracias!", "No!", "Stop!")
     * inherit the page's dominant Latin language instead of defaulting to "en" or staying "auto".
     */
    public static List<MangaBlock> alignLatinBlocksToPageScript(List<MangaBlock> blocks, List<String> enabledSourceLangs) {
        if (blocks == null || blocks.isEmpty() || enabledSourceLangs == null) return blocks;
        StringBuilder pooled = new StringBuilder();
        java.util.Map<String, Integer> votes = new java.util.HashMap<>();
        int latinCount = 0;
        for (MangaBlock b : blocks) {
            if ("auto".equals(b.lang) || isLatinSourceLang(b.lang)) {
                boolean hasLatin = false;
                for (int i = 0; i < b.orig.length(); i++) {
                    char ch = b.orig.charAt(i);
                    if ((ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') || (ch >= 0x00C0 && ch <= 0x024F)) {
                        hasLatin = true;
                        break;
                    }
                }
                if (hasLatin) {
                    latinCount++;
                    pooled.append(' ').append(b.orig);
                    if (isLatinSourceLang(b.lang)) {
                        votes.put(b.lang, votes.getOrDefault(b.lang, 0) + 1);
                    }
                }
            }
        }
        if (latinCount == 0) return blocks;
        String dominant = detectLatinLang(pooled.toString(), enabledSourceLangs);
        if ("auto".equals(dominant)) {
            int maxVotes = 0;
            for (java.util.Map.Entry<String, Integer> e : votes.entrySet()) {
                if (e.getValue() > maxVotes) {
                    maxVotes = e.getValue();
                    dominant = e.getKey();
                }
            }
        }
        if ("auto".equals(dominant)) return blocks;

        List<MangaBlock> out = new java.util.ArrayList<>(blocks.size());
        for (MangaBlock b : blocks) {
            if ("auto".equals(b.lang) && hasReadableLetter(b.orig)) {
                out.add(new MangaBlock(b.yMin, b.xMin, b.yMax, b.xMax, b.orig, b.text, dominant, b.shape, b.bgColor, b.textColor));
            } else {
                out.add(b);
            }
        }
        return out;
    }

    public static boolean isLatinSourceLang(String code) {
        if (code == null) return false;
        switch (code) {
            case "en": case "de": case "fr": case "es": case "it":
            case "pt": case "pl": case "tr": case "nl": case "sv":
            case "cs": case "id": case "vi": case "ms": case "tl":
                return true;
            default:
                return false;
        }
    }

    public static boolean isDevanagariSourceLang(String code) {
        return "hi".equals(code) || "mr".equals(code);
    }

    /** Returns true if OCR text contains at least one real letter/ideograph (filters pure punctuation noise). */
    public static boolean hasReadableLetter(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isLetter(ch) || isCjkOrKana(ch)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isCjkOrKana(char ch) {
        return (ch >= 0x3040 && ch <= 0x30FF)
                || (ch >= 0x31F0 && ch <= 0x31FF)
                || (ch >= 0x3400 && ch <= 0x4DBF)
                || (ch >= 0x4E00 && ch <= 0x9FFF)
                || (ch >= 0xAC00 && ch <= 0xD7AF)
                || (ch >= 0x3000 && ch <= 0x303F)
                || (ch >= 0xFF01 && ch <= 0xFF60);
    }

    private static String stripWrappingQuotes(String s) {
        if (s.length() >= 2 && ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'")))) {
            return s.substring(1, s.length() - 1).trim();
        }
        return s;
    }

    private static int parseIntSafe(String s) {
        try { return Integer.parseInt(s); } catch (Exception e) { return -1; }
    }
}
