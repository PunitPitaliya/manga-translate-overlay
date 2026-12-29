package com.bravescreen.mangatranslator;

import java.util.Arrays;

public final class BubbleStyleTest {
    private static int passed = 0;

    private static void ok(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
        passed++;
    }

    public static void main(String[] args) {
        // 1. Clamping
        BubbleStyle clamped = new BubbleStyle(3.0f, 0.2f, 99, -1, 9, true);
        ok(Math.abs(clamped.boxScale - BubbleStyle.MAX_BOX_SCALE) < 1e-4f, "clamps boxScale high");
        ok(Math.abs(clamped.textScale - BubbleStyle.MIN_TEXT_SCALE) < 1e-4f, "clamps textScale low");
        ok(clamped.fontFamily == BubbleStyle.FONT_SANS, "sanitizes invalid fontFamily");
        ok(clamped.textStyle == BubbleStyle.STYLE_BOLD, "sanitizes invalid textStyle");
        ok(clamped.cornerStyle == BubbleStyle.CORNER_AUTO, "sanitizes invalid cornerStyle");

        // 2. Box pad scales around 0 at 100%
        ok(Math.abs(BubbleStyle.DEFAULT.extraBoxPadDp()) < 1e-4f, "default box pad is 0dp");
        ok(new BubbleStyle(1.25f, 1.0f, 0, 0, 0, true).extraBoxPadDp() > 3.5f, "larger box expands pad");
        ok(new BubbleStyle(0.8f, 1.0f, 0, 0, 0, true).extraBoxPadDp() < -2.5f, "smaller box shrinks pad");

        // 3. Corner presets
        BubbleStyle pill = new BubbleStyle(1f, 1f, 0, 0, BubbleStyle.CORNER_PILL, true);
        BubbleStyle sharp = new BubbleStyle(1f, 1f, 0, 0, BubbleStyle.CORNER_SHARP, true);
        ok(pill.cornerRadiusDp("bubble", 100, 60) > sharp.cornerRadiusDp("bubble", 100, 60) * 5f, "pill corner larger than sharp");
        ok(Math.abs(BubbleStyle.DEFAULT.cornerRadiusDp("box", 100, 40) - 3.5f) < 1e-4f, "auto corner keeps narration box sharp");

        // 4. Original text size matching prevents short bubbles from dwarfing neighbors
        float shortEst = BubbleStyle.estimateOriginalSp("はい", 80, 50);
        float longEst = BubbleStyle.estimateOriginalSp("大丈夫？今すぐ逃げないと危ないよ！", 140, 64);
        ok(shortEst >= 9.5f && shortEst <= 20f, "short original estimate stays bounded");
        ok(longEst >= 9.5f && longEst <= 20f, "long original estimate stays bounded");
        float median = BubbleStyle.medianOriginalSp(Arrays.asList(
                new MangaBlock(0, 0, 100, 200, "はい", "Yes!", "ja", "bubble", 0, 0),
                new MangaBlock(0, 0, 120, 400, "大丈夫？今すぐ行こう！", "Are you okay? Let's go!", "ja", "bubble", 0, 0)
        ), 360, 800);
        float matchedMax = BubbleStyle.DEFAULT.maxFontSp("はい", 80, 50, median);
        float unmatchedMax = new BubbleStyle(1f, 1f, 0, 0, 0, false).maxFontSp("はい", 80, 50, median);
        ok(matchedMax <= unmatchedMax, "matched maxFontSp avoids blowing up short words");

        // 5. Text scale multiplies max size proportionally
        float scaled = new BubbleStyle(1f, 1.3f, 0, 1, 0, true).maxFontSp("はい", 80, 50, median);
        ok(scaled > matchedMax, "larger textScale raises maxFontSp");

        System.out.println("BubbleStyleTest PASSED (" + passed + " assertions)");
    }
}
