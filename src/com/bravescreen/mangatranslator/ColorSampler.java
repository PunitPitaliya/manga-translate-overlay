package com.bravescreen.mangatranslator;

import java.util.Arrays;

/**
 * Pure-Java speech-bubble background color sampler and contrast ink chooser.
 * Samples the perimeter ring of each detected box and picks the median R/G/B of the
 * dominant cluster (light vs dark) so black ink glyphs touching an edge don't pollute
 * a white manga bubble — and inverted black horror bubbles stay cleanly black!
 *
 * Zero Android dependencies so it is fully unit-testable on the JVM.
 */
public final class ColorSampler {
    private ColorSampler() {}

    public interface PixelSource {
        int getWidth();
        int getHeight();
        int getPixel(int x, int y);
    }

    /**
     * Computes opaque 0xFFRRGGBB fill color and high-contrast ink color (0xFF111319 or 0xFFF8F9FC)
     * for the given normalized [0..1000] bounding box. Returns {@code int[]{bgColor, textColor}}.
     */
    public static int[] sampleBubbleColors(PixelSource src, MangaBlock b) {
        int w = src.getWidth();
        int h = src.getHeight();
        if (w < 4 || h < 4) {
            return new int[]{0xFFFFFFFF, 0xFF111319};
        }

        int x0 = Math.max(0, Math.min(w - 1, Math.round((b.xMin / 1000f) * w)));
        int x1 = Math.max(0, Math.min(w - 1, Math.round((b.xMax / 1000f) * w)));
        int y0 = Math.max(0, Math.min(h - 1, Math.round((b.yMin / 1000f) * h)));
        int y1 = Math.max(0, Math.min(h - 1, Math.round((b.yMax / 1000f) * h)));

        // Sample slightly outward (2px) when space allows so we hit clean bubble paper, not glyph strokes.
        int padX = Math.min(3, Math.max(1, (x1 - x0) / 14));
        int padY = Math.min(3, Math.max(1, (y1 - y0) / 14));
        int sx0 = Math.max(0, x0 - padX);
        int sx1 = Math.min(w - 1, x1 + padX);
        int sy0 = Math.max(0, y0 - padY);
        int sy1 = Math.min(h - 1, y1 + padY);

        int[] samples = new int[28];
        int count = 0;

        // Top & bottom edges (6 points each)
        for (int i = 0; i < 6; i++) {
            int x = sx0 + ((sx1 - sx0) * i) / 5;
            if (count < samples.length) samples[count++] = src.getPixel(x, sy0);
            if (count < samples.length) samples[count++] = src.getPixel(x, sy1);
        }
        // Left & right edges (6 points each)
        for (int i = 0; i < 6; i++) {
            int y = sy0 + ((sy1 - sy0) * i) / 5;
            if (count < samples.length) samples[count++] = src.getPixel(sx0, y);
            if (count < samples.length) samples[count++] = src.getPixel(sx1, y);
        }
        // 4 outer corners
        if (count < samples.length) samples[count++] = src.getPixel(sx0, sy0);
        if (count < samples.length) samples[count++] = src.getPixel(sx1, sy0);
        if (count < samples.length) samples[count++] = src.getPixel(sx0, sy1);
        if (count < samples.length) samples[count++] = src.getPixel(sx1, sy1);

        // Sort samples by luminance and take the dominant cluster (avoids text strokes skewing median).
        int[] lums = new int[count];
        int lightCount = 0;
        for (int i = 0; i < count; i++) {
            int lum = luminance(samples[i]);
            lums[i] = lum;
            if (lum >= 128) lightCount++;
        }
        boolean preferLight = lightCount * 2 >= count;

        int[] rs = new int[count];
        int[] gs = new int[count];
        int[] bs = new int[count];
        int k = 0;
        for (int i = 0; i < count; i++) {
            if ((preferLight && lums[i] >= 128) || (!preferLight && lums[i] < 128)) {
                int p = samples[i];
                rs[k] = (p >> 16) & 0xFF;
                gs[k] = (p >> 8) & 0xFF;
                bs[k] = p & 0xFF;
                k++;
            }
        }
        if (k == 0) {
            return new int[]{0xFFFFFFFF, 0xFF111319};
        }

        Arrays.sort(rs, 0, k);
        Arrays.sort(gs, 0, k);
        Arrays.sort(bs, 0, k);
        int mid = k / 2;
        int r = rs[mid];
        int g = gs[mid];
        int bl = bs[mid];

        // Snap near-white manga paper cleanly to pure #FFFFFF and near-black to #111319.
        if (r > 236 && g > 236 && bl > 236) {
            r = 255; g = 255; bl = 255;
        } else if (r < 28 && g < 28 && bl < 28) {
            r = 17; g = 19; bl = 25;
        }

        int bg = 0xFF000000 | (r << 16) | (g << 8) | bl;
        int text = luminance(bg) >= 135 ? 0xFF111319 : 0xFFF8F9FC;
        return new int[]{bg, text};
    }

    public static int luminance(int argb) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        return (r * 77 + g * 150 + b * 29) >> 8;
    }
}
