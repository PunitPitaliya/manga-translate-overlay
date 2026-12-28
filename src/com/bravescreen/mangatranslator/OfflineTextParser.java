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

    /** Concise system instruction tuned for natural, punchy comic/manga dialogue on 0.8B-1.7B models. */
    public static String buildSystemInstruction(String targetLang) {
        String lang = (targetLang == null || targetLang.trim().isEmpty()) ? "English" : targetLang.trim();
        return "You are a skilled manga and comic translator. "
                + "Translate every numbered speech bubble into natural, idiomatic, conversational " + lang + ". "
                + "Use surrounding bubbles on the page for speaker tone, pronouns, and slang context. "
                + "Keep lines concise so they fit speech bubbles. "
                + "Do NOT output notes, romaji, pinyin, or explanations. "
                + "Output ONLY the translated lines with the exact same [N] numbering, one per line.";
    }

    /** Formats all speech bubbles from a single page together so the local LLM gets full page context. */
    public static String buildBatchPrompt(List<String> lines, String targetLang) {
        String lang = (targetLang == null || targetLang.trim().isEmpty()) ? "English" : targetLang.trim();
        StringBuilder sb = new StringBuilder(Math.max(128, lines.size() * 64));
        sb.append("Translate these ").append(lines.size()).append(" comic bubbles into natural ").append(lang).append(":\n");
        for (int i = 0; i < lines.size(); i++) {
            String cleaned = normalizeOcrText(lines.get(i));
            sb.append("[").append(i + 1).append("] ").append(cleaned).append('\n');
        }
        return sb.toString().trim();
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
        }
        return out;
    }

    /** Detects manga source language from OCR text using Unicode ranges & user's enabled languages. */
    public static String detectScriptLang(String text, List<String> enabledSourceLangs) {
        if (text == null || text.isEmpty()) {
            return (enabledSourceLangs != null && !enabledSourceLangs.isEmpty()) ? enabledSourceLangs.get(0) : "ja";
        }
        int kana = 0, hangul = 0, cjk = 0, thai = 0, cyrillic = 0, latin = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if ((ch >= 0x3040 && ch <= 0x30FF) || (ch >= 0x31F0 && ch <= 0x31FF)) {
                kana++;
            } else if ((ch >= 0xAC00 && ch <= 0xD7AF) || (ch >= 0x1100 && ch <= 0x11FF) || (ch >= 0x3130 && ch <= 0x318F)) {
                hangul++;
            } else if ((ch >= 0x4E00 && ch <= 0x9FFF) || (ch >= 0x3400 && ch <= 0x4DBF)) {
                cjk++;
            } else if (ch >= 0x0E00 && ch <= 0x0E7F) {
                thai++;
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
        if (thai > 0) return "th";
        if (cyrillic > 0) return "ru";
        if (latin > 0 && enabledSourceLangs != null) {
            for (String code : enabledSourceLangs) {
                if ("fr".equals(code) || "es".equals(code) || "it".equals(code)
                        || "pt".equals(code) || "id".equals(code) || "vi".equals(code)) {
                    return code;
                }
            }
        }
        return "auto";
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
