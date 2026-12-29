package com.bravescreen.mangatranslator;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Lightweight single-Canvas overlay that paints crisp, auto-fitted translated
 * speech bubbles directly over Vision AI [yMin, xMin, yMax, xMax] bounding boxes.
 *
 * Optimizations:
 * - Zero nested ViewGroups / TextViews (single custom View)
 * - Pre-computes scaled RectFs and StaticLayouts once per page capture
 * - Binary-searches largest font size that fits cleanly inside each bubble
 * - Tap any bubble to peek original JP/KR/ZH text; tap empty area to close
 */
public final class BubbleOverlayView extends View {
    public interface Listener {
        void onDismiss();
        void onRescan();
        void onToggleTheme();
    }

    private static final class RenderedBubble {
        final MangaBlock block;
        final RectF rect;
        final StaticLayout layout;
        final float textX;
        final float textY;
        final boolean isOrig;

        RenderedBubble(MangaBlock block, RectF rect, StaticLayout layout, float textX, float textY, boolean isOrig) {
            this.block = block;
            this.rect = rect;
            this.layout = layout;
            this.textX = textX;
            this.textY = textY;
            this.isOrig = isOrig;
        }
    }

    private final Listener listener;
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint uiPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint badgeTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private List<MangaBlock> blocks = new ArrayList<>();
    private final List<RenderedBubble> rendered = new ArrayList<>();
    private final Set<Integer> peekingIndices = new HashSet<>();
    private boolean showAllOriginal = false;
    private boolean darkBubbles = false;
    private boolean nightMode = true;
    private ThemePalette palette = ThemePalette.NIGHT;
    private BubbleStyle style = BubbleStyle.DEFAULT;
    private boolean passThrough = false;
    private String metaText = "";
    private String errorText = null;

    private int lastW = 0;
    private int lastH = 0;
    private int lastOx = 0;
    private int lastOy = 0;
    private int captureW = 0;
    private int captureH = 0;
    private final int[] winLoc = new int[2];

    // Control bar buttons (computed on layout/draw)
    private final RectF barRect = new RectF();
    private final RectF btnOrig = new RectF();
    private final RectF btnTheme = new RectF();
    private final RectF btnRescan = new RectF();
    private final RectF btnClose = new RectF();

    private final float density;

    public BubbleOverlayView(Context ctx, Listener listener) {
        super(ctx);
        this.listener = listener;
        this.density = ctx.getResources().getDisplayMetrics().density;

        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(Math.max(1f, density * 0.9f));

        barBgPaint.setColor(palette.overlayBarBg);
        pillPaint.setColor(palette.overlayPillBg);
        badgePaint.setColor(0xFFFB542B);

        uiPaint.setColor(palette.overlayPillText);
        uiPaint.setTextSize(sp(12.5f));
        uiPaint.setTextAlign(Paint.Align.CENTER);
        uiPaint.setFakeBoldText(true);

        badgeTextPaint.setColor(Color.WHITE);
        badgeTextPaint.setTextSize(sp(9.5f));
        badgeTextPaint.setTextAlign(Paint.Align.CENTER);
        badgeTextPaint.setFakeBoldText(true);
    }

    private float dp(float v) { return v * density; }
    private float sp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics());
    }

    /** Sets the exact MediaProjection capture dimensions so boxes never drift due to cutout/nav insets. */
    public void setCaptureBounds(int cw, int ch) {
        this.captureW = cw;
        this.captureH = ch;
    }

    public void setResults(List<MangaBlock> newBlocks, String meta, boolean dark) {
        this.blocks = newBlocks != null ? newBlocks : new ArrayList<>();
        this.peekingIndices.clear();
        this.showAllOriginal = false;
        this.darkBubbles = dark;
        this.metaText = meta != null ? meta : "";
        this.errorText = null;
        rebuildLayouts(getWidth(), getHeight());
        invalidate();
    }

    public void setError(String msg) {
        this.blocks = new ArrayList<>();
        this.rendered.clear();
        this.errorText = msg;
        this.metaText = "";
        invalidate();
    }

    public void setDarkBubbles(boolean dark) {
        this.darkBubbles = dark;
        invalidate();
    }

    public void setStyle(BubbleStyle newStyle) {
        BubbleStyle s = newStyle != null ? newStyle : BubbleStyle.DEFAULT;
        this.style = s;
        textPaint.setTypeface(StylePreviewView.resolveTypeface(s));
        if (lastW > 0 && lastH > 0 && !blocks.isEmpty()) {
            rebuildLayouts(lastW, lastH);
        }
        invalidate();
    }

    public void setNightMode(boolean night) {
        this.nightMode = night;
        this.palette = ThemePalette.of(night);
        barBgPaint.setColor(palette.overlayBarBg);
        pillPaint.setColor(palette.overlayPillBg);
        uiPaint.setColor(palette.overlayPillText);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) {
            layoutControlBar(w, h);
            rebuildLayouts(w, h);
        }
    }

    private int bottomInsetPx = 0;

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        requestApplyInsets();
    }

    @Override
    public android.view.WindowInsets onApplyWindowInsets(android.view.WindowInsets insets) {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            bottomInsetPx = insets.getInsets(android.view.WindowInsets.Type.systemBars()).bottom;
        } else {
            bottomInsetPx = insets.getSystemWindowInsetBottom();
        }
        if (getWidth() > 0 && getHeight() > 0) {
            layoutControlBar(getWidth(), getHeight());
            invalidate();
        }
        return super.onApplyWindowInsets(insets);
    }

    private void layoutControlBar(int w, int h) {
        float barH = dp(48);
        float margin = dp(12);
        // Ensure control bar sits cleanly above 3-button nav bar even before insets arrive.
        float safeBottom = Math.max(dp(56), bottomInsetPx + dp(12));
        float bottom = h - safeBottom;
        barRect.set(margin, bottom - barH, w - margin, bottom);

        float pad = dp(6);
        float innerW = barRect.width() - pad * 5;
        float bw = innerW / 4f;
        float top = barRect.top + dp(6);
        float bot = barRect.bottom - dp(6);

        float x = barRect.left + pad;
        btnOrig.set(x, top, x + bw, bot);
        x += bw + pad;
        btnTheme.set(x, top, x + bw, bot);
        x += bw + pad;
        btnRescan.set(x, top, x + bw, bot);
        x += bw + pad;
        btnClose.set(x, top, x + bw, bot);
    }

    private void rebuildLayouts(int w, int h) {
        rendered.clear();
        if (w <= 0 || h <= 0 || blocks.isEmpty()) return;
        lastW = w;
        lastH = h;

        // Exact mapping: normalized [0..1000] -> full MediaProjection screen coords -> local View coords.
        int refW = captureW > 0 ? captureW : w;
        int refH = captureH > 0 ? captureH : h;
        getLocationOnScreen(winLoc);
        lastOx = winLoc[0];
        lastOy = winLoc[1];
        float ox = lastOx;
        float oy = lastOy;

        // Small outward bleed covers punctuation/furigana strokes cleanly without leaving raw ghosts.
        float bleed = dp(2.5f + style.extraBoxPadDp());
        float pad = dp(4f);
        float pageMedianSp = style.matchOrigSize
                ? BubbleStyle.medianOriginalSp(blocks, refW / density, refH / density)
                : 0f;
        textPaint.setTypeface(StylePreviewView.resolveTypeface(style));

        for (int idx = 0; idx < blocks.size(); idx++) {
            MangaBlock b = blocks.get(idx);
            float baseW = Math.max(24f, ((b.xMax - b.xMin) / 1000f) * refW);
            float baseH = Math.max(16f, ((b.yMax - b.yMin) / 1000f) * refH);
            float left = (b.xMin / 1000f) * refW - ox - bleed;
            float top = (b.yMin / 1000f) * refH - oy - bleed * 0.75f;
            float right = (b.xMax / 1000f) * refW - ox + bleed;
            float bottom = (b.yMax / 1000f) * refH - oy + bleed * 0.75f;

            // Clamp inside visible view without drifting box centers.
            left = Math.max(dp(1), left);
            top = Math.max(dp(1), top);
            right = Math.min(w - dp(1), right);
            bottom = Math.min(h - dp(1), bottom);

            // Enforce minimum readable box size while keeping exact center aligned.
            float minW = dp(38 * Math.min(style.boxScale, 1.15f));
            float minH = dp(22 * Math.min(style.boxScale, 1.15f));
            if (right - left < minW) {
                float cx = (left + right) / 2f;
                left = Math.max(dp(1), cx - minW / 2f);
                right = Math.min(w - dp(1), left + minW);
                if (right - left < minW) left = Math.max(dp(1), right - minW);
            }
            if (bottom - top < minH) {
                float cy = (top + bottom) / 2f;
                top = Math.max(dp(1), cy - minH / 2f);
                bottom = Math.min(h - dp(1), top + minH);
                if (bottom - top < minH) top = Math.max(dp(1), bottom - minH);
            }

            RectF rect = new RectF(left, top, right, bottom);
            boolean useOrig = showAllOriginal || peekingIndices.contains(idx);
            String rawLabel = useOrig && !b.orig.isEmpty() ? b.orig : b.text;
            boolean isOrigShown = useOrig && !b.orig.isEmpty();
            String label = style.applyTextFormat(rawLabel, isOrigShown);
            int innerW = Math.max(18, Math.round(rect.width() - pad * 2));
            int innerH = Math.max(14, Math.round(rect.height() - pad * 2));
            float maxSp = style.maxFontSp(b.orig, baseW / density, baseH / density, pageMedianSp);
            float minSp = style.minFontSp();

            StaticLayout layout = fitTextLayout(label, innerW, innerH, minSp, maxSp);
            float textY = rect.top + (rect.height() - layout.getHeight()) / 2f;
            float textX = rect.left + pad;
            rendered.add(new RenderedBubble(b, rect, layout, textX, textY, isOrigShown));
        }
    }

    /**
     * Binary-searches the largest text size (minSp..maxSp) that fits inside (maxW, maxH).
     */
    private StaticLayout fitTextLayout(String text, int maxW, int maxH, float minSp, float maxSp) {
        float lo = sp(Math.min(minSp, maxSp));
        float hi = sp(Math.max(minSp, maxSp));
        Layout.Alignment align = StylePreviewView.resolveAlignment(style);
        int justMode = StylePreviewView.resolveJustificationMode(style);
        float spacingMult = style.lineSpacingMultiplier();
        StaticLayout best = null;
        for (int iter = 0; iter < 8; iter++) {
            float mid = (lo + hi) / 2f;
            textPaint.setTextSize(mid);
            StaticLayout candidate = StaticLayout.Builder
                    .obtain(text, 0, text.length(), textPaint, maxW)
                    .setAlignment(align)
                    .setJustificationMode(justMode)
                    .setLineSpacing(0f, spacingMult)
                    .setIncludePad(false)
                    .build();
            if (candidate.getHeight() <= maxH) {
                best = candidate;
                lo = mid;
            } else {
                hi = mid;
            }
        }
        if (best != null) return best;
        textPaint.setTextSize(sp(Math.min(minSp, maxSp)));
        return StaticLayout.Builder
                .obtain(text, 0, text.length(), textPaint, maxW)
                .setAlignment(align)
                .setJustificationMode(justMode)
                .setLineSpacing(0f, Math.min(spacingMult, 1.04f))
                .setIncludePad(false)
                .build();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (barRect.isEmpty()) layoutControlBar(w, h);

        // Very subtle tint in manual mode; transparent in pass-through auto-scroll mode.
        if (!passThrough) {
            canvas.drawColor(palette.overlayDim);
        }

        // Re-check origin on draw in case Android adjusted window placement after layout.
        if (!blocks.isEmpty()) {
            getLocationOnScreen(winLoc);
            if (lastW != w || lastH != h || lastOx != winLoc[0] || lastOy != winLoc[1]) {
                rebuildLayouts(w, h);
            }
        }

        for (int i = 0; i < rendered.size(); i++) {
            RenderedBubble rb = rendered.get(i);
            MangaBlock mb = rb.block;
            boolean hasSampled = !darkBubbles && mb.bgColor != 0;

            // 100% opaque fill prevents faint raw CJK/Hangul strokes from bleeding through underneath.
            if (style.boxColor != 0) {
                bgPaint.setColor(style.boxColor);
                int lum = ColorSampler.luminance(style.boxColor);
                strokePaint.setColor(lum >= 135 ? 0x30181A24 : 0x55FFFFFF);
                textPaint.setColor(style.textColor != 0
                        ? style.textColor
                        : BubbleStyle.contrastingOutlineColor(style.boxColor));
            } else if (hasSampled) {
                bgPaint.setColor(mb.bgColor);
                textPaint.setColor(style.textColor != 0 ? style.textColor : mb.textColor);
                int lum = ColorSampler.luminance(mb.bgColor);
                strokePaint.setColor(lum >= 135 ? 0x18000000 : 0x22FFFFFF);
            } else if (darkBubbles) {
                bgPaint.setColor(0xFF151822);
                strokePaint.setColor(0x88FB542B);
                textPaint.setColor(style.textColor != 0 ? style.textColor : 0xFFF6F7FB);
            } else {
                bgPaint.setColor(0xFFFFFFFF);
                strokePaint.setColor(0x22181A24);
                textPaint.setColor(style.textColor != 0 ? style.textColor : 0xFF111319);
            }

            // Expand vertically just enough if minimum-font text needs slightly taller clearance.
            float drawTop = Math.max(dp(1), Math.min(rb.rect.top, rb.textY - dp(2.5f)));
            float drawBottom = Math.min(h - dp(1), Math.max(rb.rect.bottom, rb.textY + rb.layout.getHeight() + dp(2.5f)));
            RectF box = new RectF(rb.rect.left, drawTop, rb.rect.right, drawBottom);

            // Shape-adaptive or user-selected corner radius.
            float rad = dp(style.cornerRadiusDp(mb.shape, box.width() / density, box.height() / density));

            canvas.drawRoundRect(box, rad, rad, bgPaint);
            // Draw hairline border for custom/unmatched/dark/sfx boxes so they stand out cleanly.
            if (style.boxColor != 0 || !hasSampled || "sfx".equals(mb.shape)) {
                canvas.drawRoundRect(box, rad, rad, strokePaint);
            }

            // Render crisp contrasting outline (if enabled on translated text) + filled ink.
            int fillInk = textPaint.getColor();
            float outlinePx = Math.max(dp(1.6f), Math.min(dp(3.4f), rb.layout.getPaint().getTextSize() * 0.16f));
            StylePreviewView.drawFormattedLayout(
                    canvas, rb.layout, rb.textX, rb.textY,
                    fillInk, style.textOutline && !rb.isOrig, outlinePx);

            // Show subtle language chip when peeking original text (dynamic width for ZH-CN / ZH-TW).
            if ((showAllOriginal || peekingIndices.contains(i)) && !mb.lang.isEmpty()) {
                String badgeLabel = mb.lang.toUpperCase();
                float chipW = Math.max(dp(24), badgeTextPaint.measureText(badgeLabel) + dp(10));
                RectF chip = new RectF(box.left + dp(3), Math.max(dp(2), box.top - dp(10)), box.left + dp(3) + chipW, Math.max(dp(17), box.top + dp(5)));
                canvas.drawRoundRect(chip, dp(4), dp(4), badgePaint);
                float ty = chip.centerY() - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f;
                canvas.drawText(badgeLabel, chip.centerX(), ty, badgeTextPaint);
            }
        }

        // Status / empty / error pill above control bar (skip empty banner in auto-scroll mode to stay unobtrusive).
        String banner = errorText != null
                ? errorText
                : (rendered.isEmpty() ? (passThrough ? "" : "No matching manga/comic text detected for selected languages.") : metaText);
        if (banner != null && !banner.isEmpty()) {
            float hPad = dp(12);
            float maxTextW = Math.max(dp(100), barRect.width() - hPad * 2);
            Paint infoBg = new Paint(Paint.ANTI_ALIAS_FLAG);
            infoBg.setColor(errorText != null ? 0xEB9C2314 : palette.overlayInfoBg);
            TextPaint infoPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            infoPaint.setColor(errorText != null ? Color.WHITE : palette.overlayInfoText);
            infoPaint.setTextSize(sp(11f));
            infoPaint.setTextAlign(Paint.Align.LEFT);
            StaticLayout sl = StaticLayout.Builder
                    .obtain(banner, 0, banner.length(), infoPaint, Math.round(maxTextW))
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .build();
            float bh = sl.getHeight() + dp(10);
            float bw = Math.min(barRect.width(), Math.max(dp(130), hPad * 2 + maxLineWidth(sl)));
            float infoBottom = passThrough ? barRect.bottom : (barRect.top - dp(8));
            RectF infoRect = new RectF((w - bw) / 2f, infoBottom - bh, (w + bw) / 2f, infoBottom);
            canvas.drawRoundRect(infoRect, dp(12), dp(12), infoBg);
            canvas.save();
            canvas.translate(infoRect.left + (infoRect.width() - maxTextW) / 2f, infoRect.top + dp(5));
            sl.draw(canvas);
            canvas.restore();
        }

        // Bottom interactive control bar (manual mode only; hidden in pass-through auto-scroll mode).
        if (!passThrough) {
            canvas.drawRoundRect(barRect, dp(18), dp(18), barBgPaint);
            drawBarButton(canvas, btnOrig, showAllOriginal ? "Trans" : "Orig", false);
            drawBarButton(canvas, btnTheme, darkBubbles ? "Light" : "Dark", false);
            drawBarButton(canvas, btnRescan, "Rescan", false);
            drawBarButton(canvas, btnClose, "Close", true);
        }
    }

    public void setPassThrough(boolean pt) {
        if (this.passThrough != pt) {
            this.passThrough = pt;
            invalidate();
        }
    }

    public void toggleAllOriginal() {
        showAllOriginal = !showAllOriginal;
        peekingIndices.clear();
        rebuildLayouts(lastW, lastH);
        invalidate();
    }

    public boolean isShowingAllOriginal() {
        return showAllOriginal;
    }

    private float maxLineWidth(StaticLayout sl) {
        float m = 0;
        for (int i = 0; i < sl.getLineCount(); i++) {
            m = Math.max(m, sl.getLineWidth(i));
        }
        return m;
    }

    private void drawBarButton(Canvas c, RectF r, String label, boolean accent) {
        pillPaint.setColor(accent ? 0xFFFB542B : palette.overlayPillBg);
        uiPaint.setColor(accent ? Color.WHITE : palette.overlayPillText);
        c.drawRoundRect(r, dp(11), dp(11), pillPaint);
        float ty = r.centerY() - (uiPaint.descent() + uiPaint.ascent()) / 2f;
        c.drawText(label, r.centerX(), ty, uiPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (passThrough) return false;
        if (ev.getAction() != MotionEvent.ACTION_UP) return true;
        float x = ev.getX();
        float y = ev.getY();

        if (btnClose.contains(x, y)) {
            listener.onDismiss();
            return true;
        }
        if (btnRescan.contains(x, y)) {
            listener.onRescan();
            return true;
        }
        if (btnTheme.contains(x, y)) {
            darkBubbles = !darkBubbles;
            listener.onToggleTheme();
            invalidate();
            return true;
        }
        if (btnOrig.contains(x, y)) {
            toggleAllOriginal();
            return true;
        }
        if (barRect.contains(x, y)) return true;

        // Check if user tapped a specific bubble to peek its original JP/KR/ZH text.
        for (int i = rendered.size() - 1; i >= 0; i--) {
            if (rendered.get(i).rect.contains(x, y)) {
                if (peekingIndices.contains(i)) peekingIndices.remove(i);
                else peekingIndices.add(i);
                rebuildLayouts(lastW, lastH);
                invalidate();
                return true;
            }
        }

        // Tapping blank artwork closes overlay cleanly so user can scroll to next page.
        listener.onDismiss();
        return true;
    }
}
