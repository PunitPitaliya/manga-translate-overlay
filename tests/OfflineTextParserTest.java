package com.bravescreen.mangatranslator;

import java.util.Arrays;
import java.util.Collections;

public final class OfflineTextParserTest {
    private static int passed = 0;

    private static void eq(Object actual, Object expected, String msg) {
        if ((actual == null && expected != null) || (actual != null && !actual.equals(expected))) {
            throw new AssertionError(msg + " — expected=<" + expected + "> actual=<" + actual + ">");
        }
        passed++;
    }

    private static void ok(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
        passed++;
    }

    public static void main(String[] args) {
        // 1. Vertical Japanese OCR normalization (no bogus spaces between kana/kanji)
        eq(OfflineTextParser.normalizeOcrText("何\nを\nし\nて\nる"), "何をしてる", "joins vertical kana/kanji");
        eq(OfflineTextParser.normalizeOcrText("Watch\nout!"), "Watch out!", "joins Latin line breaks with space");

        // 2. Thinking block stripping + code fences
        String withThink = "<think>hmm let me think about tone</think>\n[1] Hey, hold on!\n[2] Let's go!";
        String[] parsed = OfflineTextParser.parseNumberedTranslations(withThink, 2);
        eq(parsed[0], "Hey, hold on!", "parses bubble 1 after think block");
        eq(parsed[1], "Let's go!", "parses bubble 2 after think block");

        String fenced = "```\n1. \"Not a chance!\"\n2) Wait up...\n```";
        String[] parsed2 = OfflineTextParser.parseNumberedTranslations(fenced, 2);
        eq(parsed2[0], "Not a chance!", "strips quotes and handles 1.");
        eq(parsed2[1], "Wait up...", "handles 2)");

        // 3. Missing slot remains null (never shifts bubble 3 into slot 2)
        String gap = "[1] First\n[3] Third";
        String[] parsed3 = OfflineTextParser.parseNumberedTranslations(gap, 3);
        eq(parsed3[0], "First", "keeps slot 1");
        eq(parsed3[1], null, "keeps missing slot 2 null");
        eq(parsed3[2], "Third", "keeps slot 3 aligned");

        // 4. Single-bubble fallback without [1]
        String[] single = OfflineTextParser.parseNumberedTranslations("You're kidding me!", 1);
        eq(single[0], "You're kidding me!", "accepts unnumbered single bubble");

        // 5. Script detection
        eq(OfflineTextParser.detectScriptLang("やめろ！", Arrays.asList("ja", "ko")), "ja", "detects Japanese via kana");
        eq(OfflineTextParser.detectScriptLang("잠깐만!", Arrays.asList("ja", "ko")), "ko", "detects Korean via Hangul");
        eq(OfflineTextParser.detectScriptLang("怎麼可能", Arrays.asList("zh-TW")), "zh-TW", "respects zh-TW when enabled");
        eq(OfflineTextParser.detectScriptLang("Arrête !", Arrays.asList("ja", "fr")), "fr", "picks enabled Latin lang");
        ok(!OfflineTextParser.hasReadableLetter("...!? 123"), "filters pure punctuation/numbers");
        ok(OfflineTextParser.hasReadableLetter("あ！"), "keeps kana bubble");

        // 6. Batch prompt contains numbered bubbles & Hy-MT2 prompt keeps exact numbering
        String prompt = OfflineTextParser.buildBatchPrompt(Arrays.asList("待\nって", "大丈夫？"), "English");
        ok(prompt.contains("[1] 待って") && prompt.contains("[2] 大丈夫？"), "batch prompt normalizes and numbers lines");
        String hyPrompt = OfflineTextParser.buildHyMt2Prompt(Arrays.asList("待\nって", "行こう！"), "Hindi");
        ok(hyPrompt.contains("Hindi") && hyPrompt.contains("[1] 待って") && hyPrompt.contains("[2] 行こう！"), "Hy-MT2 prompt formats single-turn instruction");
        ok(OfflineTextParser.buildSystemInstruction("English").length() < 160, "system prompt stays compact for fast prefill");

        // Unclosed think block stripped cleanly
        eq(OfflineTextParser.stripThinking("Hello <think>truncated"), "Hello", "strips unclosed think block");

        // Unnumbered exact-line-count fallback for local LLMs
        String[] unnum = OfflineTextParser.parseNumberedTranslations("Here is the translation:\nHold on!\nLet's run!", 2);
        eq(unnum[0], "Hold on!", "unnumbered fallback line 1");
        eq(unnum[1], "Let's run!", "unnumbered fallback line 2");

        // Expanded script detection (Indian, Slavic, MENA, Latin)
        eq(OfflineTextParser.detectScriptLang("नमस्ते दोस्त", Arrays.asList("ja", "hi")), "hi", "detects Hindi Devanagari");
        eq(OfflineTextParser.detectScriptLang("नमस्कार मित्रा", Collections.singletonList("mr")), "mr", "detects Marathi Devanagari when mr enabled");
        eq(OfflineTextParser.detectScriptLang("তুমি কেমন আছো", Arrays.asList("bn")), "bn", "detects Bengali");
        eq(OfflineTextParser.detectScriptLang("வணக்கம்", Arrays.asList("ta")), "ta", "detects Tamil");
        eq(OfflineTextParser.detectScriptLang("నమస్కారం", Arrays.asList("te")), "te", "detects Telugu");
        eq(OfflineTextParser.detectScriptLang("سلام دوست", Collections.singletonList("fa")), "fa", "detects Persian when fa enabled");
        eq(OfflineTextParser.detectScriptLang("Привіт", Collections.singletonList("uk")), "uk", "detects Ukrainian when uk enabled");
        ok(OfflineTextParser.isLatinSourceLang("en") && OfflineTextParser.isLatinSourceLang("tl"), "recognizes expanded Latin source langs");
        ok(OfflineTextParser.isDevanagariSourceLang("hi") && OfflineTextParser.isDevanagariSourceLang("mr"), "recognizes Devanagari source langs");

        System.out.println("OfflineTextParserTest PASSED (" + passed + " assertions)");
    }
}
