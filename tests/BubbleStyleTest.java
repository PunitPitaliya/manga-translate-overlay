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

        // 6. New v2.4.0 font families (0..7), text formats, and sanitizers
        BubbleStyle casual = new BubbleStyle(1f, 1f, BubbleStyle.FONT_CASUAL, BubbleStyle.STYLE_BOLD,
                BubbleStyle.CORNER_AUTO, true, true, true, BubbleStyle.ALIGN_LEFT, BubbleStyle.SPACING_AIRY);
        ok(casual.fontFamily == BubbleStyle.FONT_CASUAL, "accepts casual font");
        ok(new BubbleStyle(1f, 1f, BubbleStyle.FONT_CURSIVE, 0, 0, true).fontFamily == BubbleStyle.FONT_CURSIVE,
                "accepts cursive font");
        ok(new BubbleStyle(1f, 1f, BubbleStyle.FONT_MEDIUM, 0, 0, true).fontFamily == BubbleStyle.FONT_MEDIUM,
                "accepts medium font");
        ok(new BubbleStyle(1f, 1f, BubbleStyle.FONT_LIGHT, 0, 0, true).fontFamily == BubbleStyle.FONT_LIGHT,
                "accepts light font");
        ok("LET'S GO!".equals(casual.applyTextFormat("Let's go!", false)), "ALL CAPS transforms translated text");
        ok("Let's go!".equals(casual.applyTextFormat("Let's go!", true)), "ALL CAPS leaves original peek untouched");
        ok(casual.textAlign == BubbleStyle.ALIGN_LEFT, "preserves left alignment");
        ok(Math.abs(casual.lineSpacingMultiplier() - 1.22f) < 1e-4f, "airy spacing multiplier is 1.22");
        BubbleStyle tight = new BubbleStyle(1f, 1f, 0, 0, 0, true, false, false, 99, -2);
        ok(tight.textAlign == BubbleStyle.ALIGN_CENTER, "sanitizes invalid textAlign");
        ok(tight.lineSpacingMode == BubbleStyle.SPACING_NORMAL, "sanitizes invalid lineSpacingMode");
        ok(Math.abs(new BubbleStyle(1f, 1f, 0, 0, 0, true, false, false, 0, BubbleStyle.SPACING_TIGHT)
                .lineSpacingMultiplier() - 0.95f) < 1e-4f, "tight spacing multiplier is 0.95");
        ok(BubbleStyle.contrastingOutlineColor(0xFF111319) == 0xFFFFFFFF, "dark ink gets white outline");
        ok(BubbleStyle.contrastingOutlineColor(0xFFF6F7FB) == 0xFF0E1017, "light ink gets dark outline");
        String sum = casual.summaryLabel();
        ok(sum.contains("Casual") && sum.contains("CAPS") && sum.contains("Outline")
                && sum.contains("Left") && sum.contains("Airy"), "summary reflects active formats: " + sum);

        BubbleStyle justified = new BubbleStyle(1f, 1f, BubbleStyle.FONT_SERIF, BubbleStyle.STYLE_NORMAL,
                BubbleStyle.CORNER_AUTO, true, false, false, BubbleStyle.ALIGN_JUSTIFY, BubbleStyle.SPACING_NORMAL);
        ok(justified.textAlign == BubbleStyle.ALIGN_JUSTIFY, "preserves justify alignment");
        ok(justified.summaryLabel().contains("Justify"), "summary reflects Justify: " + justified.summaryLabel());

        System.out.println("BubbleStyleTest PASSED (" + passed + " assertions)");
    }
}
