package com.bravescreen.mangatranslator;

/**
 * Pure JVM unit tests for ColorSampler bubble background detection and contrast ink selection.
 */
public final class ColorSamplerTest {
    private static int passed = 0;

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
        passed++;
    }

    public static void main(String[] args) {
        // 1) White manga bubble with dark text stroke touching one edge point -> stays white + dark ink.
        ColorSampler.PixelSource whiteWithStroke = new ColorSampler.PixelSource() {
            @Override public int getWidth() { return 100; }
            @Override public int getHeight() { return 100; }
            @Override public int getPixel(int x, int y) {
                if (x == 50 && y == 19) return 0xFF000000; // dark glyph stroke outlier
                return 0xFFFAFAFA; // near-white manga paper
            }
        };
        int[] c1 = ColorSampler.sampleBubbleColors(whiteWithStroke, new MangaBlock(200, 200, 600, 600, "", "Hi", "ja"));
        check(c1[0] == 0xFFFFFFFF, "near-white paper should snap to pure white, got 0x" + Integer.toHexString(c1[0]));
        check(c1[1] == 0xFF111319, "white bubble must use dark ink");

        // 2) Inverted black horror bubble -> stays dark + white ink.
        ColorSampler.PixelSource blackBubble = new ColorSampler.PixelSource() {
            @Override public int getWidth() { return 100; }
            @Override public int getHeight() { return 100; }
            @Override public int getPixel(int x, int y) { return 0xFF121216; }
        };
        int[] c2 = ColorSampler.sampleBubbleColors(blackBubble, new MangaBlock(100, 100, 400, 500, "", "BOOM", "ko"));
        check(c2[0] == 0xFF111319, "near-black bubble should snap to #111319, got 0x" + Integer.toHexString(c2[0]));
        check(c2[1] == 0xFFF8F9FC, "black bubble must use crisp white ink");

        // 3) Tinted cream/yellow caption box -> preserves tint + dark ink.
        ColorSampler.PixelSource creamBox = new ColorSampler.PixelSource() {
            @Override public int getWidth() { return 100; }
            @Override public int getHeight() { return 100; }
            @Override public int getPixel(int x, int y) { return 0xFFF5E6C8; }
        };
        int[] c3 = ColorSampler.sampleBubbleColors(creamBox, new MangaBlock(100, 100, 300, 400, "", "Note", "fr"));
        check(c3[0] == 0xFFF5E6C8, "cream tint should be preserved exactly");
        check(c3[1] == 0xFF111319, "light cream box must use dark ink");

        System.out.println("ColorSamplerTest PASSED (" + passed + " assertions)");
    }
}
