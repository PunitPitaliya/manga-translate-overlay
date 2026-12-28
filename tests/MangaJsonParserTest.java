package com.bravescreen.mangatranslator;

import java.util.List;

/**
 * Pure JVM unit tests for MangaJsonParser and MangaBlock validation.
 */
public final class MangaJsonParserTest {
    private static int passed = 0;

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
        passed++;
    }

    public static void main(String[] args) {
        // 1) Prompt includes all 3 languages when enabled.
        String promptAll = MangaJsonParser.buildPrompt("English", true, true, true);
        check(promptAll.contains("Japanese"), "prompt missing Japanese");
        check(promptAll.contains("Korean"), "prompt missing Korean");
        check(promptAll.contains("Chinese"), "prompt missing Chinese");
        check(promptAll.contains("English"), "prompt missing target language");

        // 2) Single-language prompt excludes others.
        String promptJa = MangaJsonParser.buildPrompt("Hindi", true, false, false);
        check(promptJa.contains("Japanese"), "ja prompt missing Japanese");
        check(!promptJa.contains("Korean"), "ja prompt should not include Korean");
        check(promptJa.contains("Hindi"), "ja prompt missing Hindi target");

        // 3) Parses fenced JSON with leading prose, Unicode JP/KR/ZH text, escaped quotes, and clamps boxes.
        String sample = "Here is the translation:\n```json\n"
                + "{\"blocks\":["
                + "{\"box_2d\":[-10, 50, 220, 480], \"orig\":\"何だって！？\", \"text\":\"What did you say?!\", \"lang\":\"ja\"},"
                + "{\"box_2d\":[300, 100, 520, 1050], \"orig\":\"잠깐만!\", \"text\":\"Wait a second! \\\"Now!\\\"\", \"lang\":\"ko\"},"
                + "{\"box_2d\":[600, 200, 760, 800], \"orig\":\"\\u4f60\\u597d\", \"text\":\"Hello!\", \"lang\":\"zh\"},"
                + "{\"box_2d\":[100, 100, 102, 500], \"orig\":\"tiny\", \"text\":\"Should drop\", \"lang\":\"ja\"},"
                + "{\"box_2d\":[100, 100, 200, 300], \"orig\":\"empty\", \"text\":\"   \", \"lang\":\"ja\"}"
                + "]}\n```";

        List<MangaBlock> blocks = MangaJsonParser.parseBlocks(sample);
        check(blocks.size() == 3, "expected 3 valid blocks, got " + blocks.size());

        MangaBlock b0 = blocks.get(0);
        check(b0.yMin == 0 && b0.xMin == 50 && b0.yMax == 220 && b0.xMax == 480, "clamping yMin failed");
        check("What did you say?!".equals(b0.text), "ja translation mismatch");
        check("ja".equals(b0.lang), "ja lang tag mismatch");

        MangaBlock b1 = blocks.get(1);
        check(b1.xMax == 1000, "clamping xMax to 1000 failed");
        check("Wait a second! \"Now!\"".equals(b1.text), "escaped quote mismatch: " + b1.text);
        check("ko".equals(b1.lang), "ko lang tag mismatch");

        MangaBlock b2 = blocks.get(2);
        check("\u4f60\u597d".equals(b2.orig), "unicode escape decode failed");
        check("zh".equals(b2.lang), "zh lang tag mismatch");

        // 4) Empty / malformed responses safely return empty list.
        check(MangaJsonParser.parseBlocks("").isEmpty(), "empty string should return empty list");
        check(MangaJsonParser.parseBlocks("no json here").isEmpty(), "prose should return empty list");
        check(MangaJsonParser.parseBlocks("{\"blocks\":[]}").isEmpty(), "empty blocks array");

        System.out.println("MangaJsonParserTest PASSED (" + passed + " assertions)");
    }
}
