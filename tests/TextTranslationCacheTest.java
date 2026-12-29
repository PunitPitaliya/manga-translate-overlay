package com.bravescreen.mangatranslator;

public final class TextTranslationCacheTest {
    private static int passed = 0;

    private static void ok(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
        passed++;
    }

    public static void main(String[] args) {
        TextTranslationCache cache = new TextTranslationCache(20);

        // 1. Exact hit & miss
        ok(cache.get("offline|English|qwen", "ja", "行こう！") == null, "initial lookup misses");
        cache.put("offline|English|qwen", "ja", "行こう！", "Let's go!");
        ok("Let's go!".equals(cache.get("offline|English|qwen", "ja", "行こう！")), "exact lookup hits");

        // 2. Vertical OCR line-break normalization hit
        cache.put("offline|English|qwen", "ja", "何\nを\nし\nて", "What are you doing?");
        ok("What are you doing?".equals(cache.get("offline|English|qwen", "ja", "何をして")),
                "collapsed vertical CJK matches multi-line entry");
        ok("What are you doing?".equals(cache.get("offline|English|qwen", "ja", "何\r\nを\nして")),
                "re-wrapped vertical CJK matches");

        // 3. Latin whitespace normalization
        cache.put("offline|Spanish|qwen", "en", "Hold   on\nthere!", "¡Espera ahí!");
        ok("¡Espera ahí!".equals(cache.get("offline|Spanish|qwen", "en", "Hold on there!")),
                "Latin line breaks normalize to single space");

        // 4. Scope & source language isolation
        ok(cache.get("offline|Hindi|qwen", "ja", "行こう！") == null, "different target scope misses");
        ok(cache.get("offline|English|mlkit-fast", "ja", "行こう！") == null, "different model scope misses");
        ok(cache.get("offline|English|qwen", "zh-CN", "行こう！") == null, "different source lang misses");

        // 5. Case-insensitive source lang normalization
        ok("Let's go!".equals(cache.get("offline|English|qwen", "JA", "行こう！")),
                "source lang lookup is case-insensitive");

        // 6. Never caches blank or raw unchanged text
        int before = cache.size();
        cache.put("offline|English|qwen", "ja", "テスト", "テスト");
        cache.put("offline|English|qwen", "ja", "何\nだ", "何だ");
        cache.put("offline|English|qwen", "ja", "テスト２", "   ");
        cache.put("offline|English|qwen", "ja", "   ", "Blank");
        ok(cache.size() == before, "skips unchanged/blank translations");

        // 7. LRU eviction keeps the 20 most recently used entries
        TextTranslationCache lru = new TextTranslationCache(20);
        for (int i = 1; i <= 20; i++) {
            lru.put("s", "ja", "line-" + i, "trans-" + i);
        }
        // Touch line-1 so line-2 becomes oldest
        ok("trans-1".equals(lru.get("s", "ja", "line-1")), "touching entry keeps it hot");
        lru.put("s", "ja", "line-21", "trans-21");
        ok(lru.size() == 20, "LRU stays capped at 20");
        ok("trans-1".equals(lru.get("s", "ja", "line-1")), "recently used line-1 survives eviction");
        ok(lru.get("s", "ja", "line-2") == null, "least recently used line-2 evicted");
        ok("trans-21".equals(lru.get("s", "ja", "line-21")), "newest line-21 cached");

        // 8. Clear wipes RAM cache cleanly
        lru.clear();
        ok(lru.size() == 0 && lru.get("s", "ja", "line-21") == null, "clear removes all entries");

        System.out.println("TextTranslationCacheTest PASSED (" + passed + " assertions)");
    }
}
