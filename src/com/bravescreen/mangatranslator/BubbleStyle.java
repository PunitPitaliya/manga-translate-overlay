package com.bravescreen.mangatranslator;

/**
 * Pure-Java configuration and sizing math for speech bubble box size, corner style,
 * text size scaling, typography, and original-text-size matching.
 * Shared verbatim by BubbleOverlayView (live overlay) and StylePreviewView (Settings preview).
 */
public final class BubbleStyle {
    public static final int FONT_SANS = 0;
    public static final int FONT_SERIF = 1;
    public static final int FONT_CONDENSED = 2;
    public static final int FONT_MONO = 3;

    public static final int STYLE_NORMAL = 0;
    public static final int STYLE_BOLD = 1;
    public static final int STYLE_ITALIC = 2;
    public static final int STYLE_BOLD_ITALIC = 3;

    public static final int CORNER_AUTO = 0;
    public static final int CORNER_PILL = 1;
    public static final int CORNER_SOFT = 2;
    public static final int CORNER_SHARP = 3;

    public static final float MIN_BOX_SCALE = 0.75f;
    public static final float MAX_BOX_SCALE = 1.35f;
    public static final float MIN_TEXT_SCALE = 0.70f;
    public static final float MAX_TEXT_SCALE = 1.45f;

    public static final BubbleStyle DEFAULT = new BubbleStyle(1.0f, 1.0f, FONT_SANS, STYLE_BOLD, CORNER_AUTO, true);

    public final float boxScale;
    public final float textScale;
    public final int fontFamily;
    public final int textStyle;
    public final int cornerStyle;
    public final boolean matchOrigSize;

    public BubbleStyle(
            float boxScale,
            float textScale,
            int fontFamily,
            int textStyle,
            int cornerStyle,
            boolean matchOrigSize
    ) {
        this.boxScale = clamp(boxScale, MIN_BOX_SCALE, MAX_BOX_SCALE);
        this.textScale = clamp(textScale, MIN_TEXT_SCALE, MAX_TEXT_SCALE);
        this.fontFamily = (fontFamily >= 0 && fontFamily <= 3) ? fontFamily : FONT_SANS;
        this.textStyle = (textStyle >= 0 && textStyle <= 3) ? textStyle : STYLE_BOLD;
        this.cornerStyle = (cornerStyle >= 0 && cornerStyle <= 3) ? cornerStyle : CORNER_AUTO;
        this.matchOrigSize = matchOrigSize;
    }

    public static float clamp(float v, float lo, float hi) {
        if (Float.isNaN(v)) return lo;
        return Math.max(lo, Math.min(hi, v));
    }

    /** Extra horizontal/vertical expansion (in dp) applied symmetrically around a bubble's center. */
    public float extraBoxPadDp() {
        return (boxScale - 1.0f) * 16f;
    }

    /** Corner radius (in dp) given box shape and user's corner preset. */
    public float cornerRadiusDp(String shape, float boxWidthDp, float boxHeightDp) {
        float minSide = Math.max(8f, Math.min(boxWidthDp, boxHeightDp));
        switch (cornerStyle) {
            case CORNER_PILL:
                return Math.min(28f, minSide * 0.45f);
            case CORNER_SOFT:
                return Math.min(12f, minSide * 0.25f);
            case CORNER_SHARP:
                return 2.5f;
            case CORNER_AUTO:
            default:
                if ("box".equals(shape)) return 3.5f;
                if ("sfx".equals(shape)) return 7f;
                return Math.min(22f, minSide * 0.28f);
        }
    }

    /**
     * Estimates the visual font size (in sp) of the original OCR text inside the box so
     * translated text stays closely matched to neighboring bubbles instead of blowing up short words.
     */
    public static float estimateOriginalSp(String orig, float boxWidthDp, float boxHeightDp) {
        float w = Math.max(24f, boxWidthDp);
        float h = Math.max(16f, boxHeightDp);
        String text = orig != null ? orig.trim() : "";
        int chars = Math.max(1, text.replaceAll("\\s+", "").length());

        // Count CJK/Kana/Hangul characters (roughly square glyphs vs ~0.55x aspect Latin glyphs).
        int cjkCount = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if ((ch >= 0x3040 && ch <= 0x30FF)
                    || (ch >= 0x3400 && ch <= 0x9FFF)
                    || (ch >= 0xAC00 && ch <= 0xD7AF)) {
                cjkCount++;
            }
        }
        float glyphAspect = (cjkCount * 2 >= chars) ? 1.0f : 0.58f;
        float fillFactor = 0.72f;
        float areaPerGlyph = (w * h * fillFactor) / chars;
        float estSp = (float) Math.sqrt(areaPerGlyph / glyphAspect);
        return clamp(estSp, 9.5f, 20f);
    }

    /** Computes the upper bound (in sp) for fitting a bubble's translated text. */
    public float maxFontSp(String orig, float boxWidthDp, float boxHeightDp, float pageMedianSp) {
        float base;
        if (matchOrigSize) {
            float localEst = estimateOriginalSp(orig, boxWidthDp, boxHeightDp);
            float ref = pageMedianSp > 0f ? (localEst * 0.45f + pageMedianSp * 0.55f) : localEst;
            base = clamp(ref, 9.5f, 21f);
        } else {
            base = 21f;
        }
        return clamp(base * textScale, 7.5f, 28f);
    }

    /** Minimum readable font floor (in sp), gently honoring user's text scale. */
    public float minFontSp() {
        return clamp(8.0f * Math.min(textScale, 1.15f), 6.5f, 11.5f);
    }

    /** Computes median original font size across a list of blocks (returns 0 if empty). */
    public static float medianOriginalSp(java.util.List<MangaBlock> blocks, float refWdp, float refHdp) {
        if (blocks == null || blocks.isEmpty()) return 0f;
        float[] vals = new float[blocks.size()];
        int n = 0;
        for (MangaBlock b : blocks) {
            float bw = Math.max(24f, ((b.xMax - b.xMin) / 1000f) * refWdp);
            float bh = Math.max(16f, ((b.yMax - b.yMin) / 1000f) * refHdp);
            vals[n++] = estimateOriginalSp(b.orig, bw, bh);
        }
        java.util.Arrays.sort(vals, 0, n);
        if (n % 2 == 1) return vals[n / 2];
        return (vals[n / 2 - 1] + vals[n / 2]) * 0.5f;
    }

    public String summaryLabel() {
        String[] fam = {"Sans", "Serif", "Condensed", "Mono"};
        String[] sty = {"Regular", "Bold", "Italic", "Bold Italic"};
        return Math.round(boxScale * 100) + "% box • "
                + Math.round(textScale * 100) + "% text • "
                + fam[fontFamily] + " " + sty[textStyle]
                + (matchOrigSize ? " • Matched" : "");
    }
}
