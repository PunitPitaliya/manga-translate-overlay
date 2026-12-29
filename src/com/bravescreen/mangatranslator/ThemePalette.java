package com.bravescreen.mangatranslator;

/**
 * Pure-Java Light & Night Mode color tokens for the app UI, floating Quick Menu,
 * and overlay control bar/status pills. Zero Android dependencies (JVM unit-testable).
 */
public final class ThemePalette {
    public final boolean isNight;
    public final int bg;
    public final int cardBg;
    public final int cardBorder;
    public final int inputBg;
    public final int inputBorder;
    public final int textPrimary;
    public final int textSecondary;
    public final int textBody;
    public final int hint;
    public final int buttonMutedBg;
    public final int buttonMutedText;
    public final int dangerBg;
    public final int dangerText;
    public final int statusAccent;
    public final int infoAccent;
    public final int okText;
    public final int dropdownBg;
    public final int quickMenuBg;
    public final int quickMenuBorder;
    public final int overlayBarBg;
    public final int overlayPillBg;
    public final int overlayPillText;
    public final int overlayInfoBg;
    public final int overlayInfoText;
    public final int overlayDim;
    public final int checkboxTint;

    public static final ThemePalette NIGHT = new ThemePalette(
            true,
            0xFF0F1117, // bg
            0xFF181B25, // cardBg
            0x1AFFFFFF, // cardBorder
            0xFF10131B, // inputBg
            0x24FFFFFF, // inputBorder
            0xFFF8F9FC, // textPrimary
            0xFF98A0B5, // textSecondary
            0xFFBAC2D4, // textBody
            0xFF667085, // hint
            0xFF25293A, // buttonMutedBg
            0xFFF8F9FC, // buttonMutedText
            0xFF322327, // dangerBg
            0xFFFFB19C, // dangerText
            0xFFFFB19C, // statusAccent
            0xFFC7D2FE, // infoAccent
            0xFF7EE2B8, // okText
            0xFF181B25, // dropdownBg
            0xF2171A24, // quickMenuBg
            0x26FFFFFF, // quickMenuBorder
            0xE614161F, // overlayBarBg
            0xFF25293A, // overlayPillBg
            0xFFFFFFFF, // overlayPillText
            0xCC14161F, // overlayInfoBg
            0xFFFFFFFF, // overlayInfoText
            0x28000000, // overlayDim
            0xFF98A0B5  // checkboxTint
    );

    public static final ThemePalette LIGHT = new ThemePalette(
            false,
            0xFFF3F5F9, // bg
            0xFFFFFFFF, // cardBg
            0x160F172A, // cardBorder
            0xFFF8FAFC, // inputBg
            0x260F172A, // inputBorder
            0xFF0F172A, // textPrimary
            0xFF475569, // textSecondary
            0xFF334155, // textBody
            0xFF64748B, // hint
            0xFFE2E8F0, // buttonMutedBg
            0xFF0F172A, // buttonMutedText
            0xFFFEE2E2, // dangerBg
            0xFFB91C1C, // dangerText
            0xFFC2410C, // statusAccent
            0xFF4338CA, // infoAccent
            0xFF047857, // okText
            0xFFFFFFFF, // dropdownBg
            0xF5FFFFFF, // quickMenuBg
            0x220F172A, // quickMenuBorder
            0xEEFFFFFF, // overlayBarBg
            0xFFE2E8F0, // overlayPillBg
            0xFF0F172A, // overlayPillText
            0xE0FFFFFF, // overlayInfoBg
            0xFF0F172A, // overlayInfoText
            0x18000000, // overlayDim
            0xFF475569  // checkboxTint
    );

    private ThemePalette(
            boolean isNight, int bg, int cardBg, int cardBorder, int inputBg, int inputBorder,
            int textPrimary, int textSecondary, int textBody, int hint,
            int buttonMutedBg, int buttonMutedText, int dangerBg, int dangerText,
            int statusAccent, int infoAccent, int okText, int dropdownBg,
            int quickMenuBg, int quickMenuBorder, int overlayBarBg, int overlayPillBg,
            int overlayPillText, int overlayInfoBg, int overlayInfoText, int overlayDim,
            int checkboxTint
    ) {
        this.isNight = isNight;
        this.bg = bg;
        this.cardBg = cardBg;
        this.cardBorder = cardBorder;
        this.inputBg = inputBg;
        this.inputBorder = inputBorder;
        this.textPrimary = textPrimary;
        this.textSecondary = textSecondary;
        this.textBody = textBody;
        this.hint = hint;
        this.buttonMutedBg = buttonMutedBg;
        this.buttonMutedText = buttonMutedText;
        this.dangerBg = dangerBg;
        this.dangerText = dangerText;
        this.statusAccent = statusAccent;
        this.infoAccent = infoAccent;
        this.okText = okText;
        this.dropdownBg = dropdownBg;
        this.quickMenuBg = quickMenuBg;
        this.quickMenuBorder = quickMenuBorder;
        this.overlayBarBg = overlayBarBg;
        this.overlayPillBg = overlayPillBg;
        this.overlayPillText = overlayPillText;
        this.overlayInfoBg = overlayInfoBg;
        this.overlayInfoText = overlayInfoText;
        this.overlayDim = overlayDim;
        this.checkboxTint = checkboxTint;
    }

    public static ThemePalette of(boolean nightMode) {
        return nightMode ? NIGHT : LIGHT;
    }

    /** WCAG relative contrast ratio between two opaque/semi-opaque colors (ignoring alpha). */
    public static double contrastRatio(int argbA, int argbB) {
        double l1 = relativeLuminance(argbA);
        double l2 = relativeLuminance(argbB);
        double hi = Math.max(l1, l2);
        double lo = Math.min(l1, l2);
        return (hi + 0.05) / (lo + 0.05);
    }

    private static double relativeLuminance(int argb) {
        double r = linearize(((argb >> 16) & 0xFF) / 255.0);
        double g = linearize(((argb >> 8) & 0xFF) / 255.0);
        double b = linearize((argb & 0xFF) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double linearize(double c) {
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}
