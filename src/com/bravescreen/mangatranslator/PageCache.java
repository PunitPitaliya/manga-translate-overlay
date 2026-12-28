package com.bravescreen.mangatranslator;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java 20-entry two-tier LRU page cache:
 * 1) Exact SHA-256 hash match (O(1))
 * 2) Perceptual 24x40 grayscale thumbnail match with vertical shift tolerance (dy = -2..+2 rows,
 *    i.e. up to +/-5% thumb-scroll offset when scrolling back up to a previously translated page!)
 *
 * Scoped by (srcLangs|targetLang|provider|model) so changing settings never returns stale translations.
 * Zero Android dependencies so it is fully unit-testable on the JVM.
 */
public final class PageCache<T> {
    public static final int DEFAULT_CAPACITY = 20;
    public static final double DEFAULT_SCROLLBACK_MAD = 8.5;

    public static final class Entry<T> {
        public final String hashKey;
        public final String scopeKey;
        public final byte[] thumb;
        public final T value;

        Entry(String hashKey, String scopeKey, byte[] thumb, T value) {
            this.hashKey = hashKey;
            this.scopeKey = scopeKey;
            this.thumb = thumb != null ? thumb.clone() : null;
            this.value = value;
        }
    }

    public static final class Match<T> {
        public final T value;
        /** Row shift applied to cached thumb to align with current thumb (-2..+2 rows on THUMB_H=40). */
        public final int dyRows;
        public final double mad;

        Match(T value, int dyRows, double mad) {
            this.value = value;
            this.dyRows = dyRows;
            this.mad = mad;
        }

        /** Normalized [0..1000] vertical offset to shift cached boxes cleanly over the current screen. */
        public int yShiftNormalized() {
            return Math.round(dyRows * (1000f / ScrollDetector.THUMB_H));
        }
    }

    private final int capacity;
    private final LinkedHashMap<String, PageCache.Entry<T>> map;

    public PageCache() {
        this(DEFAULT_CAPACITY);
    }

    public PageCache(int capacity) {
        this.capacity = Math.max(1, capacity);
        this.map = new LinkedHashMap<String, PageCache.Entry<T>>(this.capacity + 4, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, PageCache.Entry<T>> eldest) {
                return size() > PageCache.this.capacity;
            }
        };
    }

    private static String compositeKey(String scopeKey, String hashKey) {
        return scopeKey + "#" + hashKey;
    }

    public synchronized void put(String scopeKey, String hashKey, byte[] thumb, T value) {
        if (scopeKey == null || hashKey == null || value == null) return;
        String ck = compositeKey(scopeKey, hashKey);
        map.put(ck, new Entry<>(hashKey, scopeKey, thumb, value));
    }

    public synchronized T getByHash(String scopeKey, String hashKey) {
        if (scopeKey == null || hashKey == null) return null;
        Entry<T> e = map.get(compositeKey(scopeKey, hashKey));
        return e != null ? e.value : null;
    }

    /** Backwards-compatible exact/unshifted perceptual lookup. */
    public synchronized T getByThumb(String scopeKey, byte[] thumb, double maxMad) {
        Match<T> m = findByThumbShift(scopeKey, thumb, maxMad);
        return m != null ? m.value : null;
    }

    /**
     * Searches cached pages newest-to-oldest across vertical shifts dy = -2..+2 rows.
     * Promotes the matched entry to MRU on hit so frequently revisited pages stay cached.
     */
    public synchronized Match<T> findByThumbShift(String scopeKey, byte[] thumb, double maxMad) {
        if (scopeKey == null || thumb == null || thumb.length != ScrollDetector.THUMB_SIZE || map.isEmpty()) {
            return null;
        }

        List<Map.Entry<String, PageCache.Entry<T>>> entries = new ArrayList<>(map.entrySet());
        String bestKey = null;
        PageCache.Entry<T> bestEntry = null;
        int bestDy = 0;
        double bestMad = maxMad + 0.0001;

        for (int i = entries.size() - 1; i >= 0; i--) {
            Map.Entry<String, PageCache.Entry<T>> me = entries.get(i);
            PageCache.Entry<T> e = me.getValue();
            if (!scopeKey.equals(e.scopeKey) || e.thumb == null || e.thumb.length != ScrollDetector.THUMB_SIZE) {
                continue;
            }
            // Prefer dy=0 first; only pick non-zero shift if it is meaningfully better (<= 6.5).
            double zeroMad = shiftedMad(thumb, e.thumb, 0);
            if (zeroMad <= maxMad && zeroMad < bestMad) {
                bestMad = zeroMad;
                bestKey = me.getKey();
                bestEntry = e;
                bestDy = 0;
                if (zeroMad < 1.2) break;
            }
            for (int dy : new int[]{-1, 1, -2, 2}) {
                double m = shiftedMad(thumb, e.thumb, dy);
                if (m <= Math.min(maxMad, 6.5) && m + 1.5 < zeroMad && m < bestMad) {
                    bestMad = m;
                    bestKey = me.getKey();
                    bestEntry = e;
                    bestDy = dy;
                }
            }
        }

        if (bestKey != null) {
            map.get(bestKey); // promote to MRU
            return new Match<>(bestEntry.value, bestDy, bestMad);
        }
        return null;
    }

    /**
     * Mean Absolute Difference comparing current[r + dy] against cached[r] across overlapping rows.
     */
    public static double shiftedMad(byte[] current, byte[] cached, int dy) {
        int w = ScrollDetector.THUMB_W;
        int h = ScrollDetector.THUMB_H;
        int startR = Math.max(0, -dy);
        int endR = Math.min(h, h - dy);
        if (endR <= startR) return 255.0;

        long sum = 0L;
        int count = 0;
        for (int r = startR; r < endR; r++) {
            int curOff = (r + dy) * w;
            int cacheOff = r * w;
            for (int c = 0; c < w; c++) {
                sum += Math.abs((current[curOff + c] & 0xFF) - (cached[cacheOff + c] & 0xFF));
                count++;
            }
        }
        return count > 0 ? sum / (double) count : 255.0;
    }

    public synchronized int size() {
        return map.size();
    }

    public synchronized void clear() {
        map.clear();
    }
}
