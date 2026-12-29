package com.bravescreen.mangatranslator;

public final class ThemePaletteTest {
    private static int passed = 0;

    private static void ok(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
        passed++;
    }

    public static void main(String[] args) {
        ThemePalette night = ThemePalette.of(true);
        ThemePalette light = ThemePalette.of(false);

        ok(night.isNight, "night palette flagged isNight=true");
        ok(!light.isNight, "light palette flagged isNight=false");
        ok(night.bg != light.bg, "night and light backgrounds differ");

        // Ensure AA contrast (>= 4.5:1) for primary and secondary text in both modes.
        ok(ThemePalette.contrastRatio(night.textPrimary, night.cardBg) >= 12.0, "night primary contrast");
        ok(ThemePalette.contrastRatio(night.textSecondary, night.cardBg) >= 5.0, "night secondary contrast");
        ok(ThemePalette.contrastRatio(night.buttonMutedText, night.buttonMutedBg) >= 10.0, "night muted button contrast");
        ok(ThemePalette.contrastRatio(night.overlayPillText, night.overlayPillBg) >= 10.0, "night overlay pill contrast");

        ok(ThemePalette.contrastRatio(light.textPrimary, light.cardBg) >= 12.0, "light primary contrast");
        ok(ThemePalette.contrastRatio(light.textSecondary, light.cardBg) >= 5.5, "light secondary contrast");
        ok(ThemePalette.contrastRatio(light.buttonMutedText, light.buttonMutedBg) >= 10.0, "light muted button contrast");
        ok(ThemePalette.contrastRatio(light.overlayPillText, light.overlayPillBg) >= 10.0, "light overlay pill contrast");
        ok(ThemePalette.contrastRatio(light.dangerText, light.dangerBg) >= 4.5, "light danger button contrast");
        ok(ThemePalette.contrastRatio(light.okText, light.cardBg) >= 4.5, "light ok status contrast");

        System.out.println("ThemePaletteTest PASSED (" + passed + " assertions)");
    }
}
