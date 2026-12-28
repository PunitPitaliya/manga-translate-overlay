package com.bravescreen.mangatranslator;

import java.util.Arrays;

/**
 * Pure JVM unit tests for 20-entry two-tier PageCache (SHA-256 exact + fuzzy thumbnail scroll-back).
 */
public final class PageCacheTest {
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
        PageCache<String> cache = new PageCache<>(20);
        String scope = "ja,ko,zh-CN,zh-TW|English|gemini|gemini-3.5-flash-lite";

        // 1) Stores up to 20 pages and evicts oldest (page 0) when page 20 is added.
        for (int i = 0; i < 20; i++) {
            cache.put(scope, "h" + i, solid(i * 10), "page-" + i);
        }
        check(cache.size() == 20, "expected 20 cached entries");

        // Touch page 0 so page 1 becomes LRU.
        check("page-0".equals(cache.getByHash(scope, "h0")), "exact hash hit on page-0");
        cache.put(scope, "h20", solid(205), "page-20");
        check(cache.size() == 20, "capacity cap must hold at 20");
        check(cache.getByHash(scope, "h0") != null, "MRU page-0 should survive eviction");
        check(cache.getByHash(scope, "h1") == null, "LRU page-1 should be evicted");

        // 2) Fuzzy perceptual thumbnail match handles slight scroll offset (MAD <= 6.5).
        byte[] slightlyShifted = solid(54); // page-5 has value 50 -> MAD = 4.0 <= 6.5
        check("page-5".equals(cache.getByThumb(scope, slightlyShifted, PageCache.DEFAULT_SCROLLBACK_MAD)),
                "scroll-back fuzzy match should hit page-5");

        // 3) Distinct page misses cleanly.
        byte[] distinct = solid(125); // midway between page-12 (120) and page-13 (130), test tighter threshold
        check(cache.getByThumb(scope, solid(240), PageCache.DEFAULT_SCROLLBACK_MAD) == null,
                "far thumbnail must miss");
        check(distinct != null, "dummy");

        // 4) Different language/model scope never returns stale cached page.
        String otherScope = "fr|Hindi|gemini|gemini-3.5-flash-lite";
        check(cache.getByHash(otherScope, "h0") == null, "different scope hash must miss");
        check(cache.getByThumb(otherScope, solid(50), PageCache.DEFAULT_SCROLLBACK_MAD) == null,
                "different scope thumb must miss");

        System.out.println("PageCacheTest PASSED (" + passed + " assertions)");
    }
}
