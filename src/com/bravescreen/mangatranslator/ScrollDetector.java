package com.bravescreen.mangatranslator;

/**
 * Pure-Java scroll/settle state machine with frame-diff hysteresis, cooldown,
 * rate-limit backoff, and all-black (FLAG_SECURE) frame detection.
 * Zero Android dependencies so every transition is unit-testable on the JVM.
 */
public final class ScrollDetector {
    public enum Action {
        NONE,
        HIDE_OVERLAY,
        TRIGGER_CAPTURE,
        SKIP_BLACK_FRAME
    }

    public static final int THUMB_W = 24;
    public static final int THUMB_H = 40;
    public static final int THUMB_SIZE = THUMB_W * THUMB_H;

    private final double moveThreshold;
    private final double changeThreshold;
    private final long settleDelayMs;
    private final long minCooldownMs;

    private byte[] lastPollThumb;
    private byte[] lastRefThumb; // Thumbnail of the last translated (or currently shown) screen
    private boolean moving = false;
    private long lastMoveTimeMs = 0L;
    private long lastTriggerTimeMs = 0L;
    private long backoffUntilMs = 0L;
    private boolean pendingCapture = false;
    private boolean blackNotified = false;

    public ScrollDetector(double moveThreshold, double changeThreshold, long settleDelayMs, long minCooldownMs) {
        this.moveThreshold = moveThreshold;
        this.changeThreshold = changeThreshold;
        this.settleDelayMs = Math.max(250L, settleDelayMs);
        this.minCooldownMs = Math.max(800L, minCooldownMs);
    }

    /**
     * Evaluates a sampled grayscale thumbnail (length THUMB_SIZE, unsigned bytes 0..255)
     * or {@code null} if ImageReader had no new frame (screen is static).
     *
     * @param thumb          Sampled luminance grid, or null when screen hasn't redrawn.
     * @param nowMs          Monotonic timestamp in ms.
     * @param overlayShowing Whether the translation overlay is currently visible.
     * @param busy           Whether a capture/API request is currently in flight.
     */
    public Action onFrame(byte[] thumb, long nowMs, boolean overlayShowing, boolean busy) {
        if (busy) return Action.NONE;

        if (thumb != null) {
            if (isAllBlack(thumb)) {
                lastPollThumb = thumb;
                lastRefThumb = null;
                moving = false;
                pendingCapture = false;
                if (!blackNotified) {
                    blackNotified = true;
                    return Action.SKIP_BLACK_FRAME;
                }
                return Action.NONE;
            }
            blackNotified = false;

            if (lastPollThumb == null) {
                lastPollThumb = thumb;
                // First frame after enabling auto-scroll: wait briefly and translate it.
                lastMoveTimeMs = nowMs;
                pendingCapture = true;
                return Action.NONE;
            }

            double deltaFromPrev = meanAbsDiff(thumb, lastPollThumb);
            lastPollThumb = thumb;

            if (deltaFromPrev >= moveThreshold) {
                moving = true;
                lastMoveTimeMs = nowMs;
                pendingCapture = true;
                if (overlayShowing) {
                    return Action.HIDE_OVERLAY;
                }
                return Action.NONE;
            }
        }

        // Screen appears static — check if we were waiting to settle.
        if (pendingCapture && nowMs - lastMoveTimeMs >= settleDelayMs) {
            moving = false;
            if (nowMs < backoffUntilMs) {
                return Action.NONE;
            }
            if (lastTriggerTimeMs > 0L && nowMs - lastTriggerTimeMs < minCooldownMs) {
                return Action.NONE;
            }
            // Skip API call if settled screen matches the last translated reference.
            if (lastRefThumb != null && lastPollThumb != null
                    && meanAbsDiff(lastPollThumb, lastRefThumb) < changeThreshold) {
                pendingCapture = false;
                return Action.NONE;
            }
            pendingCapture = false;
            lastTriggerTimeMs = nowMs;
            return Action.TRIGGER_CAPTURE;
        }

        return Action.NONE;
    }

    /**
     * Records the reference thumbnail of the screen right after rendering a fresh overlay
     * (or after completing a clean capture), so staying on the same page doesn't re-trigger.
     */
    public void markTranslatedReference(byte[] thumb) {
        if (thumb != null) {
            this.lastRefThumb = thumb.clone();
            this.lastPollThumb = thumb.clone();
        }
        this.moving = false;
        this.pendingCapture = false;
    }

    /** Delays automatic retries temporarily after HTTP 429 or transient failures while KEEPING the page queued. */
    public void applyBackoff(long nowMs, long durationMs) {
        this.backoffUntilMs = Math.max(this.backoffUntilMs, nowMs + durationMs);
        // Keep pendingCapture true so the page automatically retries once backoff expires!
        this.pendingCapture = true;
    }

    /** Records movement observed while an API request was already running so the new page translates next. */
    public void markMovedWhileBusy(byte[] thumb, long nowMs) {
        if (thumb != null) {
            this.lastPollThumb = thumb;
        }
        this.moving = true;
        this.lastMoveTimeMs = nowMs;
        this.pendingCapture = true;
    }

    /** Forces re-evaluation on next static tick (e.g., when returning from Settings). */
    public void forcePending(long nowMs) {
        this.lastMoveTimeMs = nowMs;
        this.pendingCapture = true;
    }

    /** Resets state when toggling Auto mode ON/OFF or rotating the screen. */
    public void reset() {
        lastPollThumb = null;
        lastRefThumb = null;
        moving = false;
        lastMoveTimeMs = 0L;
        lastTriggerTimeMs = 0L;
        backoffUntilMs = 0L;
        pendingCapture = false;
        blackNotified = false;
    }

    public boolean isMoving() {
        return moving;
    }

    /** Mean Absolute Difference in [0..255] between two unsigned-byte thumbnails. */
    public static double meanAbsDiff(byte[] a, byte[] b) {
        if (a == null || b == null || a.length != b.length || a.length == 0) return 255.0;
        long sum = 0L;
        for (int i = 0; i < a.length; i++) {
            int va = a[i] & 0xFF;
            int vb = b[i] & 0xFF;
            sum += Math.abs(va - vb);
        }
        return sum / (double) a.length;
    }

    /** Detects pure-black frames produced by Android FLAG_SECURE / DRM-protected apps. */
    public static boolean isAllBlack(byte[] thumb) {
        if (thumb == null || thumb.length == 0) return true;
        long sum = 0L;
        int max = 0;
        for (byte b : thumb) {
            int v = b & 0xFF;
            sum += v;
            if (v > max) max = v;
        }
        double avg = sum / (double) thumb.length;
        return avg < 1.5 && max <= 8;
    }
}
