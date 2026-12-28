package com.bravescreen.mangatranslator;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java 20-entry two-tier LRU page cache:
 * 1) Exact SHA-256 hash match (O(1))
 * 2) Perceptual 24x40 grayscale thumbnail match (handles slight scroll-offset when scrolling back)
 *
 * Scoped by (srcLangs|targetLang|provider|model) so changing settings never returns stale translations.
 * Zero Android dependencies so it is fully unit-testable on the JVM.
 */
public final class PageCache<T> {
    public static final int DEFAULT_CAPACITY = 20;
    public static final double DEFAULT_SCROLLBACK_MAD = 6.5;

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

    private final int capacity;
    private final LinkedHashMap<String, Entry<T>> map;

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

    /**
     * Searches cached pages newest-to-oldest for a perceptual thumbnail match.
     * Promotes the matched entry to MRU on hit so frequently revisited pages stay cached.
     */
    public synchronized T getByThumb(String scopeKey, byte[] thumb, double maxMad) {
        if (scopeKey == null || thumb == null || map.isEmpty()) return null;

        List<Map.Entry<String, Entry<T>>> entries = new ArrayList<>(map.entrySet());
        String bestKey = null;
        Entry<T> bestEntry = null;
        double bestMad = maxMad + 0.0001;

        for (int i = entries.size() - 1; i >= 0; i--) {
            Map.Entry<String, Entry<T>> me = entries.get(i);
            Entry<T> e = me.getValue();
            if (!scopeKey.equals(e.scopeKey) || e.thumb == null) continue;
            double mad = ScrollDetector.meanAbsDiff(thumb, e.thumb);
            if (mad <= maxMad && mad < bestMad) {
                bestMad = mad;
                bestKey = me.getKey();
                bestEntry = e;
                if (mad < 1.0) break; // Practically identical — stop early.
            }
        }

        if (bestKey != null) {
            // Access via LinkedHashMap(accessOrder=true) to promote to MRU.
            map.get(bestKey);
            return bestEntry.value;
        }
        return null;
    }

    public synchronized int size() {
        return map.size();
    }

    public synchronized void clear() {
        map.clear();
    }
}
