package com.bravescreen.mangatranslator;

/**
 * Immutable translated speech-bubble block with normalized 0..1000 bounding box.
 */
public final class MangaBlock {
    public final int yMin;
    public final int xMin;
    public final int yMax;
    public final int xMax;
    public final String orig;
    public final String text;
    public final String lang;

    public MangaBlock(int yMin, int xMin, int yMax, int xMax, String orig, String text, String lang) {
        this.yMin = yMin;
        this.xMin = xMin;
        this.yMax = yMax;
        this.xMax = xMax;
        this.orig = orig == null ? "" : orig;
        this.text = text == null ? "" : text;
        this.lang = lang == null ? "" : lang;
    }
}
