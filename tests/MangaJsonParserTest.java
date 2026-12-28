package com.bravescreen.mangatranslator;

import java.util.Arrays;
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
        // 1) Legacy 3-boolean overload keeps compatibility and enables both zh-CN and zh-TW.
        String promptLegacy = MangaJsonParser.buildPrompt("English", true, true, true);
        check(promptLegacy.contains("Japanese"), "legacy prompt missing Japanese");
        check(promptLegacy.contains("Korean"), "legacy prompt missing Korean");
        check(promptLegacy.contains("Chinese Simplified"), "legacy prompt missing Chinese Simplified");
        check(promptLegacy.contains("Chinese Traditional"), "legacy prompt missing Chinese Traditional");
        check(promptLegacy.contains("English"), "legacy prompt missing target language");
        check(promptLegacy.contains("NEVER stiff"), "prompt missing natural translation instruction");
        check(promptLegacy.contains("omitted subjects"), "prompt missing omitted subject instruction");
        check(promptLegacy.contains("ENTIRE page context"), "prompt missing page context instruction");

        // 2) Specific list overload supports ZH-TW only and new global comic languages.
        String promptGlobal = MangaJsonParser.buildPrompt(
                "Hindi",
                Arrays.asList("zh-TW", "fr", "es", "it", "pt", "th", "id", "vi", "ru")
        );
        check(!promptGlobal.contains("Japanese"), "should exclude Japanese");
        check(!promptGlobal.contains("Chinese Simplified"), "should exclude Simplified Chinese when only zh-TW selected");
        check(promptGlobal.contains("Chinese Traditional"), "missing Traditional Chinese");
        check(promptGlobal.contains("French"), "missing French");
        check(promptGlobal.contains("Spanish"), "missing Spanish");
        check(promptGlobal.contains("Italian"), "missing Italian");
        check(promptGlobal.contains("Portuguese"), "missing Portuguese");
        check(promptGlobal.contains("Thai"), "missing Thai");
        check(promptGlobal.contains("Indonesian"), "missing Indonesian");
        check(promptGlobal.contains("Vietnamese"), "missing Vietnamese");
        check(promptGlobal.contains("Russian"), "missing Russian");
        check(promptGlobal.contains("Hindi"), "missing Hindi target");

        // 3) Language tag normalization keeps Simplified vs Traditional distinct.
        check("zh-CN".equals(MangaJsonParser.normalizeLangCode("zh-Hans")), "zh-Hans -> zh-CN");
        check("zh-CN".equals(MangaJsonParser.normalizeLangCode("zh_CN")), "zh_CN -> zh-CN");
        check("zh-TW".equals(MangaJsonParser.normalizeLangCode("zh-Hant")), "zh-Hant -> zh-TW");
        check("zh-TW".equals(MangaJsonParser.normalizeLangCode("zh-HK")), "zh-HK -> zh-TW");
        check("fr".equals(MangaJsonParser.normalizeLangCode("fr-FR")), "fr-FR -> fr");

        // 4) Parses fenced JSON with leading prose, JP/KR/ZH-CN/ZH-TW/FR tags, escaped quotes, and clamps boxes.
        String sample = "Here is the translation:\n```json\n"
                + "{\"blocks\":["
                + "{\"box_2d\":[-10, 50, 220, 480], \"orig\":\"何だって！？\", \"text\":\"What did you say?!\", \"lang\":\"ja\"},"
                + "{\"box_2d\":[240, 100, 380, 1050], \"orig\":\"잠깐만!\", \"text\":\"Wait a second! \\\"Now!\\\"\", \"lang\":\"ko\"},"
                + "{\"box_2d\":[400, 200, 520, 800], \"orig\":\"\\u4f60\\u597d\", \"text\":\"Hello!\", \"lang\":\"zh-Hans\"},"
                + "{\"box_2d\":[540, 200, 660, 800], \"orig\":\"歡迎光臨\", \"text\":\"Welcome!\", \"lang\":\"zh-TW\"},"
                + "{\"box_2d\":[680, 100, 780, 600], \"orig\":\"Allons-y !\", \"text\":\"Let's go!\", \"lang\":\"fr\"},"
                + "{\"box_2d\":[100, 100, 102, 500], \"orig\":\"tiny\", \"text\":\"Should drop\", \"lang\":\"ja\"},"
                + "{\"box_2d\":[100, 100, 200, 300], \"orig\":\"empty\", \"text\":\"   \", \"lang\":\"ja\"}"
                + "]}\n```";

        List<MangaBlock> blocks = MangaJsonParser.parseBlocks(sample);
        check(blocks.size() == 5, "expected 5 valid blocks, got " + blocks.size());
        check(blocks.get(0).yMin == 0 && "ja".equals(blocks.get(0).lang), "ja block check failed");
        check(blocks.get(1).xMax == 1000 && "Wait a second! \"Now!\"".equals(blocks.get(1).text), "ko block check failed");
        check("\u4f60\u597d".equals(blocks.get(2).orig) && "zh-CN".equals(blocks.get(2).lang), "zh-CN check failed");
        check("zh-TW".equals(blocks.get(3).lang) && "Welcome!".equals(blocks.get(3).text), "zh-TW check failed");
        check("fr".equals(blocks.get(4).lang), "fr check failed");

        // 5) Shape parsing, swapped-corner guard, and IoU duplicate suppression.
        String dupJson = "{\"blocks\":["
                + "{\"box_2d\":[300, 400, 100, 150], \"orig\":\"test\", \"text\":\"Short\", \"lang\":\"ja\", \"shape\":\"box\"},"
                + "{\"box_2d\":[105, 152, 295, 398], \"orig\":\"test\", \"text\":\"Longer better translation\", \"lang\":\"ja\", \"shape\":\"box\"},"
                + "{\"box_2d\":[500, 100, 620, 450], \"orig\":\"ドーン\", \"text\":\"BOOM\", \"lang\":\"ja\", \"shape\":\"sfx\"}"
                + "]}";
        List<MangaBlock> deduped = MangaJsonParser.parseBlocks(dupJson);
        check(deduped.size() == 2, "IoU > 0.72 duplicate should merge, got " + deduped.size());
        check("Longer better translation".equals(deduped.get(0).text), "merge should keep longer text");
        check("box".equals(deduped.get(0).shape) && deduped.get(0).yMin < deduped.get(0).yMax, "box shape & ordered coords");
        check("sfx".equals(deduped.get(1).shape), "sfx shape parsed");

        // 6) Empty / malformed responses safely return empty list.
        check(MangaJsonParser.parseBlocks("").isEmpty(), "empty string should return empty list");
        check(MangaJsonParser.parseBlocks("no json here").isEmpty(), "prose should return empty list");
        check(MangaJsonParser.parseBlocks("{\"blocks\":[]}").isEmpty(), "empty blocks array");

        System.out.println("MangaJsonParserTest PASSED (" + passed + " assertions)");
    }
}
