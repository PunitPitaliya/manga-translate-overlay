package com.bravescreen.mangatranslator;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.View;

/**
 * Live interactive manga panel preview showing the exact expected box size, corner radius,
 * text size, font family, bold/italic style, dark bubble toggle, and original-size matching.
 */
public final class StylePreviewView extends View {
    private final Paint panelBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint framePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubblePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tagPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint tagTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint metaPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private BubbleStyle style = BubbleStyle.DEFAULT;
    private ThemePalette pal = ThemePalette.NIGHT;
    private boolean darkBubbles = false;
    private final float density;

    public StylePreviewView(Context ctx) {
        super(ctx);
        this.density = ctx.getResources().getDisplayMetrics().density;
        framePaint.setStyle(Paint.Style.STROKE);
        framePaint.setStrokeWidth(Math.max(1f, dp(1.5f)));
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(Math.max(1f, dp(1f)));
        tagPaint.setColor(0xFFFB542B);
        tagTextPaint.setColor(Color.WHITE);
        tagTextPaint.setTextSize(sp(9f));
        tagTextPaint.setFakeBoldText(true);
        metaPaint.setTextSize(sp(10f));
        metaPaint.setTextAlign(Paint.Align.CENTER);
    }

    private float dp(float v) { return v * density; }
    private float sp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics());
    }

    public void update(BubbleStyle style, boolean darkBubbles, ThemePalette pal) {
        this.style = style != null ? style : BubbleStyle.DEFAULT;
        this.darkBubbles = darkBubbles;
        this.pal = pal != null ? pal : ThemePalette.NIGHT;
        invalidate();
    }

    public static Typeface resolveTypeface(BubbleStyle style) {
        int tfStyle;
        switch (style.textStyle) {
            case BubbleStyle.STYLE_BOLD: tfStyle = Typeface.BOLD; break;
            case BubbleStyle.STYLE_ITALIC: tfStyle = Typeface.ITALIC; break;
            case BubbleStyle.STYLE_BOLD_ITALIC: tfStyle = Typeface.BOLD_ITALIC; break;
            default: tfStyle = Typeface.NORMAL; break;
        }
        switch (style.fontFamily) {
            case BubbleStyle.FONT_SERIF:
                return Typeface.create(Typeface.SERIF, tfStyle);
            case BubbleStyle.FONT_CONDENSED:
                return Typeface.create("sans-serif-condensed", tfStyle);
            case BubbleStyle.FONT_MONO:
                return Typeface.create(Typeface.MONOSPACE, tfStyle);
            case BubbleStyle.FONT_MEDIUM:
                return Typeface.create("sans-serif-medium", tfStyle);
            case BubbleStyle.FONT_CASUAL:
                return Typeface.create("casual", tfStyle);
            case BubbleStyle.FONT_CURSIVE:
                return Typeface.create("cursive", tfStyle);
            case BubbleStyle.FONT_LIGHT:
                return Typeface.create("sans-serif-light", tfStyle);
            case BubbleStyle.FONT_SANS:
            default:
                return Typeface.create(Typeface.SANS_SERIF, tfStyle);
        }
    }

    public static Layout.Alignment resolveAlignment(BubbleStyle style) {
        switch (style.textAlign) {
            case BubbleStyle.ALIGN_LEFT:
            case BubbleStyle.ALIGN_JUSTIFY:
                return Layout.Alignment.ALIGN_NORMAL;
            case BubbleStyle.ALIGN_RIGHT:
                return Layout.Alignment.ALIGN_OPPOSITE;
            case BubbleStyle.ALIGN_CENTER:
            default:
                return Layout.Alignment.ALIGN_CENTER;
        }
    }

    public static int resolveJustificationMode(BubbleStyle style) {
        return style.textAlign == BubbleStyle.ALIGN_JUSTIFY
                ? Layout.JUSTIFICATION_MODE_INTER_WORD
                : Layout.JUSTIFICATION_MODE_NONE;
    }

    /** Shared outline + fill StaticLayout renderer so preview and live overlay match pixel-for-pixel. */
    public static void drawFormattedLayout(
            Canvas canvas,
            StaticLayout layout,
            float x,
            float y,
            int fillColor,
            boolean outline,
            float strokeWidthPx
    ) {
        TextPaint p = layout.getPaint();
        int prevColor = p.getColor();
        Paint.Style prevStyle = p.getStyle();
        float prevStroke = p.getStrokeWidth();
        Paint.Join prevJoin = p.getStrokeJoin();
        Paint.Cap prevCap = p.getStrokeCap();

        canvas.save();
        canvas.translate(x, y);
        if (outline) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(strokeWidthPx);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(BubbleStyle.contrastingOutlineColor(fillColor));
            layout.draw(canvas);
        }
        p.setStyle(Paint.Style.FILL);
        p.setStrokeWidth(prevStroke);
        p.setColor(fillColor);
        layout.draw(canvas);
        canvas.restore();

        p.setColor(prevColor);
        p.setStyle(prevStyle);
        p.setStrokeWidth(prevStroke);
        p.setStrokeJoin(prevJoin);
        p.setStrokeCap(prevCap);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        // Manga panel backdrop with soft screentone dots
        panelBg.setColor(pal.isNight ? 0xFF202431 : 0xFFE8ECF4);
        framePaint.setColor(pal.isNight ? 0xFF3E465E : 0xFFBCC5D6);
        RectF panel = new RectF(dp(2), dp(2), w - dp(2), h - dp(2));
        canvas.drawRoundRect(panel, dp(12), dp(12), panelBg);

        dotPaint.setColor(pal.isNight ? 0x1EFFFFFF : 0x180F172A);
        float step = dp(10);
        for (float dy = dp(12); dy < h - dp(12); dy += step) {
            for (float dx = dp(12); dx < w - dp(12); dx += step) {
                canvas.drawCircle(dx, dy, dp(1.1f), dotPaint);
            }
        }
        canvas.drawRoundRect(panel, dp(12), dp(12), framePaint);

        // Two realistic sample bubbles so "Match original text size" is clearly visible.
        String shortOrig = "行こう";
        String shortTrans = "Let's go!";
        String longOrig = "大丈夫？今すぐ逃げないと危ないよ！";
        String longTrans = "Are you okay? If we don't run now, it's dangerous!";

        float leftW = Math.max(dp(72), w * 0.30f);
        float leftH = dp(46);
        float rightW = Math.max(dp(120), w * 0.50f);
        float rightH = dp(64);
        float medianOrigSp = (BubbleStyle.estimateOriginalSp(shortOrig, leftW / density, leftH / density)
                + BubbleStyle.estimateOriginalSp(longOrig, rightW / density, rightH / density)) * 0.5f;

        float centerY = (h - dp(20)) * 0.5f;
        drawSampleBubble(canvas, dp(14), centerY - leftH / 2f, leftW, leftH, shortOrig, shortTrans, "bubble", medianOrigSp);
        drawSampleBubble(canvas, w - rightW - dp(14), centerY - rightH / 2f, rightW, rightH, longOrig, longTrans, "bubble", medianOrigSp);

        // Preview badge + live summary line
        RectF tag = new RectF(dp(10), dp(8), dp(84), dp(23));
        canvas.drawRoundRect(tag, dp(5), dp(5), tagPaint);
        float tty = tag.centerY() - (tagTextPaint.descent() + tagTextPaint.ascent()) / 2f;
        canvas.drawText("LIVE PREVIEW", tag.left + dp(6), tty, tagTextPaint);

        metaPaint.setColor(pal.textSecondary);
        canvas.drawText(style.summaryLabel(), w / 2f, h - dp(8), metaPaint);
    }

    private void drawSampleBubble(
            Canvas canvas,
            float baseLeft,
            float baseTop,
            float baseW,
            float baseH,
            String orig,
            String translated,
            String shape,
            float medianOrigSp
    ) {
        float exp = dp(style.extraBoxPadDp());
        float l = Math.max(dp(6), baseLeft - exp);
        float t = Math.max(dp(26), baseTop - exp * 0.65f);
        float r = Math.min(getWidth() - dp(6), baseLeft + baseW + exp);
        float b = Math.min(getHeight() - dp(22), baseTop + baseH + exp * 0.65f);
        RectF box = new RectF(l, t, r, b);

        float rad = dp(style.cornerRadiusDp(shape, box.width() / density, box.height() / density));
        int fillBg;
        int fillInk;
        if (style.boxColor != 0) {
            fillBg = style.boxColor;
            int lum = ColorSampler.luminance(fillBg);
            strokePaint.setColor(lum >= 135 ? 0x33181A24 : 0x66FFFFFF);
            fillInk = style.textColor != 0 ? style.textColor : BubbleStyle.contrastingOutlineColor(fillBg);
        } else if (darkBubbles) {
            fillBg = 0xFF151822;
            strokePaint.setColor(0x99FB542B);
            fillInk = style.textColor != 0 ? style.textColor : 0xFFF6F7FB;
        } else {
            fillBg = 0xFFFFFFFF;
            strokePaint.setColor(0x33181A24);
            fillInk = style.textColor != 0 ? style.textColor : 0xFF111319;
        }
        bubblePaint.setColor(fillBg);
        textPaint.setColor(fillInk);
        canvas.drawRoundRect(box, rad, rad, bubblePaint);
        canvas.drawRoundRect(box, rad, rad, strokePaint);

        String displayText = style.applyTextFormat(translated, false);
        Layout.Alignment align = resolveAlignment(style);
        int justMode = resolveJustificationMode(style);
        float spacingMult = style.lineSpacingMultiplier();

        textPaint.setTypeface(resolveTypeface(style));
        float pad = dp(5f);
        int innerW = Math.max(20, Math.round(box.width() - pad * 2));
        int innerH = Math.max(16, Math.round(box.height() - pad * 2));
        float maxSp = style.maxFontSp(orig, baseW / density, baseH / density, medianOrigSp);
        float minSp = style.minFontSp();

        float lo = sp(Math.min(minSp, maxSp));
        float hi = sp(Math.max(minSp, maxSp));
        StaticLayout best = null;
        for (int i = 0; i < 8; i++) {
            float mid = (lo + hi) * 0.5f;
            textPaint.setTextSize(mid);
            StaticLayout cand = StaticLayout.Builder
                    .obtain(displayText, 0, displayText.length(), textPaint, innerW)
                    .setAlignment(align)
                    .setJustificationMode(justMode)
                    .setLineSpacing(0f, spacingMult)
                    .setIncludePad(false)
                    .build();
            if (cand.getHeight() <= innerH) {
                best = cand;
                lo = mid;
            } else {
                hi = mid;
            }
        }
        if (best == null) {
            textPaint.setTextSize(sp(Math.min(minSp, maxSp)));
            best = StaticLayout.Builder
                    .obtain(displayText, 0, displayText.length(), textPaint, innerW)
                    .setAlignment(align)
                    .setJustificationMode(justMode)
                    .setLineSpacing(0f, Math.min(spacingMult, 1.04f))
                    .setIncludePad(false)
                    .build();
        }
        float ty = box.top + (box.height() - best.getHeight()) * 0.5f;
        float outlinePx = Math.max(dp(1.6f), Math.min(dp(3.4f), best.getPaint().getTextSize() * 0.16f));
        drawFormattedLayout(canvas, best, box.left + pad, ty, fillInk, style.textOutline, outlinePx);
    }
}
