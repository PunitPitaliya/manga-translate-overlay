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
    public static final int FONT_MEDIUM = 4;
    public static final int FONT_CASUAL = 5;
    public static final int FONT_CURSIVE = 6;
    public static final int FONT_LIGHT = 7;

    public static final int STYLE_NORMAL = 0;
    public static final int STYLE_BOLD = 1;
    public static final int STYLE_ITALIC = 2;
    public static final int STYLE_BOLD_ITALIC = 3;

    public static final int CORNER_AUTO = 0;
    public static final int CORNER_PILL = 1;
    public static final int CORNER_SOFT = 2;
    public static final int CORNER_SHARP = 3;

    public static final int ALIGN_CENTER = 0;
    public static final int ALIGN_LEFT = 1;
    public static final int ALIGN_RIGHT = 2;
    public static final int ALIGN_JUSTIFY = 3;

    public static final int SPACING_TIGHT = 0;
    public static final int SPACING_NORMAL = 1;
    public static final int SPACING_AIRY = 2;

    public static final float MIN_BOX_SCALE = 0.75f;
    public static final float MAX_BOX_SCALE = 1.35f;
    public static final float MIN_TEXT_SCALE = 0.70f;
    public static final float MAX_TEXT_SCALE = 1.45f;

    public static final BubbleStyle DEFAULT = new BubbleStyle(
            1.0f, 1.0f, FONT_SANS, STYLE_BOLD, CORNER_AUTO, true,
            false, false, ALIGN_CENTER, SPACING_NORMAL, 0, 0);

    public final float boxScale;
    public final float textScale;
    public final int fontFamily;
    public final int textStyle;
    public final int cornerStyle;
    public final boolean matchOrigSize;
    public final boolean allCaps;
    public final boolean textOutline;
    public final int textAlign;
    public final int lineSpacingMode;
    /** 0 = Auto (sampled / theme contrast ink); non-zero = opaque 0xFFRRGGBB override. */
    public final int textColor;
    /** 0 = Auto (sampled comic bubble fill / theme default); non-zero = opaque 0xFFRRGGBB override. */
    public final int boxColor;

    public BubbleStyle(
            float boxScale,
            float textScale,
            int fontFamily,
            int textStyle,
            int cornerStyle,
            boolean matchOrigSize
    ) {
        this(boxScale, textScale, fontFamily, textStyle, cornerStyle, matchOrigSize,
                false, false, ALIGN_CENTER, SPACING_NORMAL, 0, 0);
    }

    public BubbleStyle(
            float boxScale,
            float textScale,
            int fontFamily,
            int textStyle,
            int cornerStyle,
            boolean matchOrigSize,
            boolean allCaps,
            boolean textOutline,
            int textAlign,
            int lineSpacingMode
    ) {
        this(boxScale, textScale, fontFamily, textStyle, cornerStyle, matchOrigSize,
                allCaps, textOutline, textAlign, lineSpacingMode, 0, 0);
    }

    public BubbleStyle(
            float boxScale,
            float textScale,
            int fontFamily,
            int textStyle,
            int cornerStyle,
            boolean matchOrigSize,
            boolean allCaps,
            boolean textOutline,
            int textAlign,
            int lineSpacingMode,
            int textColor,
            int boxColor
    ) {
        this.boxScale = clamp(boxScale, MIN_BOX_SCALE, MAX_BOX_SCALE);
        this.textScale = clamp(textScale, MIN_TEXT_SCALE, MAX_TEXT_SCALE);
        this.fontFamily = (fontFamily >= 0 && fontFamily <= FONT_LIGHT) ? fontFamily : FONT_SANS;
        this.textStyle = (textStyle >= 0 && textStyle <= STYLE_BOLD_ITALIC) ? textStyle : STYLE_BOLD;
        this.cornerStyle = (cornerStyle >= 0 && cornerStyle <= CORNER_SHARP) ? cornerStyle : CORNER_AUTO;
        this.matchOrigSize = matchOrigSize;
        this.allCaps = allCaps;
        this.textOutline = textOutline;
        this.textAlign = (textAlign >= 0 && textAlign <= ALIGN_JUSTIFY) ? textAlign : ALIGN_CENTER;
        this.lineSpacingMode = (lineSpacingMode >= 0 && lineSpacingMode <= SPACING_AIRY) ? lineSpacingMode : SPACING_NORMAL;
        this.textColor = textColor == 0 ? 0 : (0xFF000000 | (textColor & 0x00FFFFFF));
        this.boxColor = boxColor == 0 ? 0 : (0xFF000000 | (boxColor & 0x00FFFFFF));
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

    /** Applies ALL CAPS lettering to translated text while leaving raw original text untouched. */
    public String applyTextFormat(String text, boolean isOriginal) {
        if (text == null) return "";
        if (isOriginal || !allCaps) return text;
        return text.toUpperCase(java.util.Locale.getDefault());
    }

    /** Line spacing multiplier mapped from compact/normal/airy setting. */
    public float lineSpacingMultiplier() {
        switch (lineSpacingMode) {
            case SPACING_TIGHT: return 0.95f;
            case SPACING_AIRY: return 1.22f;
            case SPACING_NORMAL:
            default: return 1.05f;
        }
    }

    /** Picks a crisp white or dark outline stroke color that contrasts with the text fill color. */
    public static int contrastingOutlineColor(int textColor) {
        int r = (textColor >> 16) & 0xFF;
        int g = (textColor >> 8) & 0xFF;
        int b = textColor & 0xFF;
        int lum = (r * 77 + g * 150 + b * 29) >> 8;
        return lum >= 135 ? 0xFF0E1017 : 0xFFFFFFFF;
    }

    /** Formats an ARGB color override as "#RRGGBB", or "Auto" when 0. */
    public static String formatColorHex(int argb) {
        if (argb == 0) return "Auto";
        return String.format(java.util.Locale.ROOT, "#%06X", argb & 0x00FFFFFF);
    }

    /**
     * Parses "auto"/empty -> 0, or "#RGB"/"#RRGGBB"/"RRGGBB" -> opaque 0xFFRRGGBB.
     * Returns null when the input is invalid.
     */
    public static Integer parseColorHex(String raw) {
        if (raw == null) return 0;
        String s = raw.trim().toLowerCase(java.util.Locale.ROOT);
        if (s.isEmpty() || "auto".equals(s)) return 0;
        if (s.startsWith("#")) s = s.substring(1);
        if (s.length() == 3) {
            char r = s.charAt(0), g = s.charAt(1), b = s.charAt(2);
            s = "" + r + r + g + g + b + b;
        }
        if (s.length() != 6) return null;
        try {
            int rgb = Integer.parseInt(s, 16);
            return 0xFF000000 | rgb;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public String summaryLabel() {
        String[] fam = {"Sans", "Serif", "Condensed", "Mono", "Medium", "Casual", "Cursive", "Light"};
        String[] sty = {"Regular", "Bold", "Italic", "Bold Italic"};
        StringBuilder sb = new StringBuilder();
        sb.append(Math.round(boxScale * 100)).append("% box • ")
                .append(Math.round(textScale * 100)).append("% text • ")
                .append(fam[fontFamily]).append(' ').append(sty[textStyle]);
        if (matchOrigSize) sb.append(" • Matched");
        if (allCaps) sb.append(" • CAPS");
        if (textOutline) sb.append(" • Outline");
        if (textAlign == ALIGN_LEFT) sb.append(" • Left");
        else if (textAlign == ALIGN_RIGHT) sb.append(" • Right");
        else if (textAlign == ALIGN_JUSTIFY) sb.append(" • Justify");
        if (lineSpacingMode == SPACING_TIGHT) sb.append(" • Tight");
        else if (lineSpacingMode == SPACING_AIRY) sb.append(" • Airy");
        if (textColor != 0 || boxColor != 0) sb.append(" • Custom color");
        return sb.toString();
    }
}
