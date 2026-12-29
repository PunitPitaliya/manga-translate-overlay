package com.bravescreen.mangatranslator;

import java.util.Arrays;
import java.util.Collections;

public final class FreeTranslateBatcherTest {
    private static int passed = 0;

    private static void eq(Object actual, Object expected, String msg) {
        if ((actual == null && expected != null) || (actual != null && !actual.equals(expected))) {
            throw new AssertionError(msg + " — expected=<" + expected + "> actual=<" + actual + ">");
        }
        passed++;
    }

    public static void main(String[] args) {
        eq(FreeTranslateBatcher.targetLangCode("English"), "en", "maps English");
        eq(FreeTranslateBatcher.targetLangCode("Hindi"), "hi", "maps Hindi");
        eq(FreeTranslateBatcher.targetLangCode("Unknown"), "en", "defaults unknown to en");

        String packed = FreeTranslateBatcher.packBatch(Arrays.asList("待\nって", "大丈夫？"));
        eq(packed, "[[[0]]] 待って\n[[[1]]] 大丈夫？", "packs normalized lines with markers");

        // Tolerates whitespace added by machine translation around indices
        String[] unpacked = FreeTranslateBatcher.unpackBatch("[[[ 0 ]]] Wait up!\n[[[1]]] Are you okay?", 2);
        eq(unpacked[0], "Wait up!", "unpacks marker with spaces");
        eq(unpacked[1], "Are you okay?", "unpacks second marker");

        // Missing marker stays null instead of misaligning bubbles
        String[] gapped = FreeTranslateBatcher.unpackBatch("[[[0]]] One\n[[[2]]] Three", 3);
        eq(gapped[0], "One", "slot 0 intact");
        eq(gapped[1], null, "slot 1 stays null");
        eq(gapped[2], "Three", "slot 2 intact");

        // Single-line mode omits markers cleanly
        eq(FreeTranslateBatcher.packBatch(Collections.singletonList("Hey")), "Hey", "single item has no marker");
        eq(FreeTranslateBatcher.unpackBatch("Hey there", 1)[0], "Hey there", "single item unpacked directly");

        // Expanded global & Indian target language codes
        eq(FreeTranslateBatcher.targetLangCode("Japanese"), "ja", "maps Japanese");
        eq(FreeTranslateBatcher.targetLangCode("Chinese (Simplified)"), "zh-CN", "maps Chinese (Simplified)");
        eq(FreeTranslateBatcher.targetLangCode("Chinese (Traditional)"), "zh-TW", "maps Chinese (Traditional)");
        eq(FreeTranslateBatcher.targetLangCode("Punjabi"), "pa", "maps Punjabi");
        eq(FreeTranslateBatcher.targetLangCode("Urdu"), "ur", "maps Urdu");
        eq(FreeTranslateBatcher.targetLangCode("Ukrainian"), "uk", "maps Ukrainian");
        eq(FreeTranslateBatcher.targetLangCode("Swahili"), "sw", "maps Swahili");
        eq(FreeTranslateBatcher.targetLangCode("Filipino"), "tl", "maps Filipino");

        System.out.println("FreeTranslateBatcherTest PASSED (" + passed + " assertions)");
    }
}
