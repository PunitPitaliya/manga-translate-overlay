package com.bravescreen.mangatranslator;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java, RAM-only LRU cache mapping individual normalized OCR bubble strings to
 * their translated text. Lets offline mode instantly reuse recently translated bubbles
 * when scrolling back up—even when webtoon bubbles shift vertically on screen.
 *
 * Zero Android dependencies (JVM unit-testable). Never persisted to disk.
 */
public final class TextTranslationCache {
    public static final int DEFAULT_CAPACITY = 100;

    private final int capacity;
    private final LinkedHashMap<String, String> entries;

    public TextTranslationCache(int capacity) {
        this.capacity = Math.max(1, capacity);
        this.entries = new LinkedHashMap<String, String>(Math.min(128, this.capacity + 1), 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                return size() > TextTranslationCache.this.capacity;
            }
        };
    }

    public synchronized int capacity() {
        return capacity;
    }

    public synchronized int size() {
        return entries.size();
    }

    public synchronized void clear() {
        entries.clear();
    }

    /** Returns the cached translation for this bubble text, or null on miss. */
    public synchronized String get(String scopeKey, String srcLang, String origText) {
        String key = buildKey(scopeKey, srcLang, origText);
        if (key == null) return null;
        return entries.get(key);
    }

    /**
     * Stores a translated bubble text in RAM LRU memory.
     * Skips empty text or unchanged raw source text so failed translations never poison scroll-back.
     */
    public synchronized void put(String scopeKey, String srcLang, String origText, String translatedText) {
        if (origText == null || translatedText == null) return;
        String normOrig = OfflineTextParser.normalizeOcrText(origText);
        String cleanTrans = translatedText.trim();
        if (normOrig.isEmpty() || cleanTrans.isEmpty()) return;
        if (cleanTrans.equals(origText.trim()) || cleanTrans.equals(normOrig)) return;
        String key = formatKey(scopeKey, srcLang, normOrig);
        entries.put(key, cleanTrans);
    }

    static String buildKey(String scopeKey, String srcLang, String origText) {
        if (origText == null) return null;
        String normOrig = OfflineTextParser.normalizeOcrText(origText);
        if (normOrig.isEmpty()) return null;
        return formatKey(scopeKey, srcLang, normOrig);
    }

    private static String formatKey(String scopeKey, String srcLang, String normOrig) {
        String scope = scopeKey == null ? "" : scopeKey;
        String src = (srcLang == null || srcLang.trim().isEmpty())
                ? "auto"
                : srcLang.trim().toLowerCase(Locale.ROOT);
        return scope + "|" + src + "|" + normOrig;
    }
}
