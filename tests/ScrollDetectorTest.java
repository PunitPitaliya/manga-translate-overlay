package com.bravescreen.mangatranslator;

import java.util.Arrays;

/**
 * Pure JVM unit tests for ScrollDetector state machine, hysteresis, cooldown,
 * rate-limit backoff, and FLAG_SECURE black-frame detection.
 */
public final class ScrollDetectorTest {
    private static int passed = 0;

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
        passed++;
    }

    private static byte[] solid(int val) {
        byte[] b = new byte[ScrollDetector.THUMB_SIZE];
        Arrays.fill(b, (byte) (val & 0xFF));
        return b;
    }

    public static void main(String[] args) {
        ScrollDetector sd = new ScrollDetector(5.0, 12.0, 900L, 1800L);
        byte[] pageA = solid(180);
        byte[] pageB = solid(120);
        byte[] pageANoisy = solid(182); // diff = 2 (< moveThreshold 5)
        byte[] black = solid(0);

        // 1) First frame schedules initial translate after settleDelayMs.
        check(sd.onFrame(pageA, 0L, false, false) == ScrollDetector.Action.NONE, "first frame waits to settle");
        check(sd.onFrame(null, 500L, false, false) == ScrollDetector.Action.NONE, "not settled yet at 500ms");
        check(sd.onFrame(null, 950L, false, false) == ScrollDetector.Action.TRIGGER_CAPTURE, "triggers once settled");

        // 2) Record translated reference; static screen or tiny clock flicker does not re-trigger or hide overlay.
        sd.markTranslatedReference(pageA);
        check(sd.onFrame(pageANoisy, 1500L, true, false) == ScrollDetector.Action.NONE, "minor noise ignored");
        check(sd.onFrame(null, 3000L, true, false) == ScrollDetector.Action.NONE, "static page stays quiet");

        // 3) Scrolling hides stale overlay immediately and waits until settled for 900ms.
        check(sd.onFrame(pageB, 3100L, true, false) == ScrollDetector.Action.HIDE_OVERLAY, "scrolling hides overlay");
        check(sd.onFrame(pageB, 3600L, false, false) == ScrollDetector.Action.NONE, "still settling at +500ms");
        check(sd.onFrame(null, 4050L, false, false) == ScrollDetector.Action.TRIGGER_CAPTURE, "triggers after settle");

        // 4) Cooldown blocks back-to-back API bursts (< 1800ms since last trigger).
        sd.markTranslatedReference(pageB);
        check(sd.onFrame(pageA, 4200L, true, false) == ScrollDetector.Action.HIDE_OVERLAY, "new scroll hides overlay");
        check(sd.onFrame(null, 5200L, false, false) == ScrollDetector.Action.NONE, "cooldown holds back capture");
        check(sd.onFrame(null, 5900L, false, false) == ScrollDetector.Action.TRIGGER_CAPTURE, "triggers once cooldown passes");

        // 5) Returning to same reference thumbnail skips redundant API call.
        sd.markTranslatedReference(pageA);
        check(sd.onFrame(solid(188), 8000L, false, false) == ScrollDetector.Action.NONE, "delta 8 starts pending");
        check(sd.onFrame(null, 9000L, false, false) == ScrollDetector.Action.NONE, "diff 8 < changeThreshold 12 skips API");

        // 6) Busy state suppresses all triggers.
        check(sd.onFrame(pageB, 10000L, true, true) == ScrollDetector.Action.NONE, "busy suppresses polling");

        // 7) Rate-limit backoff pauses automatic triggers cleanly.
        sd.applyBackoff(10000L, 12000L);
        check(sd.onFrame(pageB, 11000L, false, false) == ScrollDetector.Action.NONE, "scroll during backoff");
        check(sd.onFrame(null, 15000L, false, false) == ScrollDetector.Action.NONE, "blocked by backoff");
        check(sd.onFrame(null, 22500L, false, false) == ScrollDetector.Action.TRIGGER_CAPTURE, "resumes after backoff");

        // 8) Pure-black (FLAG_SECURE) frame triggers single warning and skips API.
        check(sd.onFrame(black, 25000L, false, false) == ScrollDetector.Action.SKIP_BLACK_FRAME, "detects black frame once");
        check(sd.onFrame(black, 26000L, false, false) == ScrollDetector.Action.NONE, "does not spam black-frame toast");
        check(sd.onFrame(pageA, 27000L, false, false) == ScrollDetector.Action.NONE, "recovers on normal page");
        check(sd.onFrame(null, 28000L, false, false) == ScrollDetector.Action.TRIGGER_CAPTURE, "translates after leaving protected page");

        // 9) applyBackoff MUST keep pendingCapture true so page auto-retries without another scroll!
        sd.reset();
        check(sd.onFrame(pageA, 30000L, false, false) == ScrollDetector.Action.NONE, "init for backoff retry");
        check(sd.onFrame(null, 31000L, false, false) == ScrollDetector.Action.TRIGGER_CAPTURE, "first attempt fires");
        sd.applyBackoff(31000L, 6000L);
        check(sd.onFrame(null, 34000L, false, false) == ScrollDetector.Action.NONE, "waits during backoff");
        check(sd.onFrame(null, 37200L, false, false) == ScrollDetector.Action.TRIGGER_CAPTURE, "auto-retries page once backoff expires");

        // 10) markMovedWhileBusy ensures scrolling during an in-flight call translates the new page next.
        sd.markMovedWhileBusy(pageB, 38000L);
        check(sd.onFrame(null, 38500L, false, false) == ScrollDetector.Action.NONE, "waits to settle after busy scroll");
        check(sd.onFrame(null, 39100L, false, false) == ScrollDetector.Action.TRIGGER_CAPTURE, "translates new page after busy scroll");

        System.out.println("ScrollDetectorTest PASSED (" + passed + " assertions)");
    }
}
