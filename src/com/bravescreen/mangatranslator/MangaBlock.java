package com.bravescreen.mangatranslator;

/**
 * Immutable translated speech-bubble block with normalized 0..1000 bounding box,
 * shape hint ("bubble" | "box" | "sfx"), and optional sampled opaque fill/ink colors.
 */
public final class MangaBlock {
    public final int yMin;
    public final int xMin;
    public final int yMax;
    public final int xMax;
    public final String orig;
    public final String text;
    public final String lang;
    public final String shape;
    /** 0 means use theme default; non-zero is opaque 0xFFRRGGBB sampled from the source page. */
    public final int bgColor;
    public final int textColor;

    public MangaBlock(int yMin, int xMin, int yMax, int xMax, String orig, String text, String lang) {
        this(yMin, xMin, yMax, xMax, orig, text, lang, "bubble", 0, 0);
    }

    public MangaBlock(
            int yMin, int xMin, int yMax, int xMax,
            String orig, String text, String lang,
            String shape, int bgColor, int textColor
    ) {
        this.yMin = yMin;
        this.xMin = xMin;
        this.yMax = yMax;
        this.xMax = xMax;
        this.orig = orig == null ? "" : orig;
        this.text = text == null ? "" : text;
        this.lang = lang == null ? "" : lang;
        this.shape = (shape == null || shape.isEmpty()) ? "bubble" : shape;
        this.bgColor = bgColor;
        this.textColor = textColor;
    }

    public MangaBlock withColors(int newBgColor, int newTextColor) {
        return new MangaBlock(yMin, xMin, yMax, xMax, orig, text, lang, shape, newBgColor, newTextColor);
    }
}
