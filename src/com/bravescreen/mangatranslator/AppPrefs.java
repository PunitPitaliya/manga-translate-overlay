package com.bravescreen.mangatranslator;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * App-private SharedPreferences wrapper (allowBackup=false keeps API key local).
 * Supports separate Chinese Simplified/Traditional and major global manga/comic languages.
 */
public final class AppPrefs {
    public static final String PREF_NAME = "manga_translate_prefs";

    public static final String KEY_PROVIDER = "provider"; // "gemini" or "openai"
    public static final String KEY_ENGINE_MODE = "engine_mode"; // "vision" | "nokey" | "offline"
    public static final String KEY_OFFLINE_MODEL = "offline_model"; // "hy-mt3-1.8b" | "hy-mt2-1.8b" | "qwen3-1.7b" | ...
    public static final String KEY_OFFLINE_BACKEND = "offline_backend"; // "gpu_auto" | "cpu"
    public static final String KEY_INSTANT_PREVIEW = "instant_preview";
    public static final String KEY_API_KEY = "api_key";
    public static final String KEY_MODEL = "model";
    public static final String KEY_BASE_URL = "base_url";
    public static final String KEY_TARGET_LANG = "target_lang";
    public static final String KEY_LEGACY_LANG_ZH = "lang_zh";
    public static final String KEY_MAX_DIM = "max_dim";
    public static final String KEY_DARK_BUBBLES = "dark_bubbles";
    public static final String KEY_NIGHT_MODE = "night_mode";
    public static final String KEY_AUTO_SCROLL = "auto_scroll";
    public static final String KEY_SETTLE_MS = "settle_ms";
    public static final String KEY_SCROLL_SENSITIVITY = "scroll_sensitivity";
    public static final String KEY_FAB_SIDE = "fab_side"; // "right" | "left"
    public static final String KEY_FAB_Y_PCT = "fab_y_pct";

    public static final String MODE_VISION = "vision";
    public static final String MODE_NOKEY = "nokey";
    public static final String MODE_OFFLINE = "offline";

    public static final String OFFLINE_HY_MT3_1_8B = "hy-mt3-1.8b";
    public static final String OFFLINE_QWEN3_1_7B = "qwen3-1.7b";
    public static final String OFFLINE_QWEN3_1_7B_INT8 = "qwen3-1.7b-int8";
    public static final String OFFLINE_HY_MT2_1_8B = "hy-mt2-1.8b";
    public static final String OFFLINE_QWEN3_0_6B_INT8 = "qwen3-0.6b-int8";
    public static final String OFFLINE_QWEN35_0_8B = "qwen3.5-0.8b";
    public static final String OFFLINE_MLKIT_FAST = "mlkit-fast";

    public static final String BACKEND_GPU_AUTO = "gpu_auto";
    public static final String BACKEND_CPU = "cpu";

    public static final String DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite";
    public static final String DEFAULT_OPENAI_MODEL = "gpt-4o-mini";
    public static final String DEFAULT_OPENAI_BASE = "https://api.openai.com/v1";

    /**
     * Source language definition for the 3x4 manga/comic selector grid.
     */
    public static final class SourceLang {
        public final String code;
        public final String label;
        public final boolean defaultEnabled;

        SourceLang(String code, String label, boolean defaultEnabled) {
            this.code = code;
            this.label = label;
            this.defaultEnabled = defaultEnabled;
        }
    }

    public static final SourceLang[] SOURCE_LANGS = {
            // East Asian (default enabled)
            new SourceLang("ja", "Japanese", true),
            new SourceLang("ko", "Korean", true),
            new SourceLang("zh-CN", "ZH-Simpl.", true),
            new SourceLang("zh-TW", "ZH-Trad.", true),
            // English & European
            new SourceLang("en", "English", false),
            new SourceLang("de", "German", false),
            new SourceLang("fr", "French", false),
            new SourceLang("es", "Spanish", false),
            new SourceLang("it", "Italian", false),
            new SourceLang("pt", "Portuguese", false),
            new SourceLang("pl", "Polish", false),
            new SourceLang("tr", "Turkish", false),
            new SourceLang("nl", "Dutch", false),
            new SourceLang("sv", "Swedish", false),
            new SourceLang("cs", "Czech", false),
            // Southeast Asian
            new SourceLang("th", "Thai", false),
            new SourceLang("id", "Indonesian", false),
            new SourceLang("vi", "Vietnamese", false),
            new SourceLang("ms", "Malay", false),
            new SourceLang("tl", "Filipino", false),
            // Indian & South Asian
            new SourceLang("hi", "Hindi", false),
            new SourceLang("mr", "Marathi", false),
            new SourceLang("bn", "Bengali", false),
            new SourceLang("ta", "Tamil", false),
            new SourceLang("te", "Telugu", false),
            new SourceLang("ur", "Urdu", false),
            // Slavic & Middle Eastern
            new SourceLang("ru", "Russian", false),
            new SourceLang("uk", "Ukrainian", false),
            new SourceLang("ar", "Arabic", false),
            new SourceLang("fa", "Persian", false),
    };

    private final SharedPreferences prefs;

    public AppPrefs(Context ctx) {
        this.prefs = ctx.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    private static String langPrefKey(String code) {
        return "lang_" + code.toLowerCase().replace('-', '_');
    }

    public String getEngineMode() {
        String mode = prefs.getString(KEY_ENGINE_MODE, MODE_VISION);
        if (MODE_NOKEY.equals(mode) || MODE_OFFLINE.equals(mode)) return mode;
        return MODE_VISION;
    }

    public String getOfflineModel() {
        String m = prefs.getString(KEY_OFFLINE_MODEL, OFFLINE_HY_MT3_1_8B);
        if (OFFLINE_HY_MT3_1_8B.equals(m)
                || OFFLINE_QWEN3_1_7B.equals(m)
                || OFFLINE_QWEN3_1_7B_INT8.equals(m)
                || OFFLINE_HY_MT2_1_8B.equals(m)
                || OFFLINE_QWEN3_0_6B_INT8.equals(m)
                || OFFLINE_QWEN35_0_8B.equals(m)
                || OFFLINE_MLKIT_FAST.equals(m)) {
            return m;
        }
        return OFFLINE_HY_MT3_1_8B;
    }

    public String getOfflineBackend() {
        String b = prefs.getString(KEY_OFFLINE_BACKEND, BACKEND_GPU_AUTO);
        return BACKEND_CPU.equals(b) ? BACKEND_CPU : BACKEND_GPU_AUTO;
    }

    public String getProvider() {
        return prefs.getString(KEY_PROVIDER, "gemini");
    }

    public String getApiKey() {
        return prefs.getString(KEY_API_KEY, "").trim();
    }

    public String getModel() {
        String def = "openai".equals(getProvider()) ? DEFAULT_OPENAI_MODEL : DEFAULT_GEMINI_MODEL;
        String val = prefs.getString(KEY_MODEL, def).trim();
        return val.isEmpty() ? def : val;
    }

    public String getBaseUrl() {
        String val = prefs.getString(KEY_BASE_URL, DEFAULT_OPENAI_BASE).trim();
        return val.isEmpty() ? DEFAULT_OPENAI_BASE : val;
    }

    public String getTargetLang() {
        return prefs.getString(KEY_TARGET_LANG, "English");
    }

    public boolean isSourceLangEnabled(String code) {
        String key = langPrefKey(code);
        if (prefs.contains(key)) {
            return prefs.getBoolean(key, false);
        }
        // Migrate legacy combined Chinese flag from v1.0.0 smoothly.
        if (("zh-CN".equals(code) || "zh-TW".equals(code)) && prefs.contains(KEY_LEGACY_LANG_ZH)) {
            return prefs.getBoolean(KEY_LEGACY_LANG_ZH, true);
        }
        for (SourceLang sl : SOURCE_LANGS) {
            if (sl.code.equals(code)) return sl.defaultEnabled;
        }
        return false;
    }

    public List<String> getEnabledSourceLangs() {
        List<String> enabled = new ArrayList<>();
        for (SourceLang sl : SOURCE_LANGS) {
            if (isSourceLangEnabled(sl.code)) {
                enabled.add(sl.code);
            }
        }
        return enabled.isEmpty() ? Collections.singletonList("ja") : enabled;
    }

    public Map<String, Boolean> getSourceLangStates() {
        Map<String, Boolean> map = new LinkedHashMap<>();
        for (SourceLang sl : SOURCE_LANGS) {
            map.put(sl.code, isSourceLangEnabled(sl.code));
        }
        return map;
    }

    public int getMaxDim() {
        int v = prefs.getInt(KEY_MAX_DIM, 1280);
        if (v < 768) return 768;
        if (v > 2048) return 2048;
        return v;
    }

    public static final String KEY_BOX_SCALE_PCT = "box_scale_pct";
    public static final String KEY_TEXT_SCALE_PCT = "text_scale_pct";
    public static final String KEY_FONT_FAMILY = "font_family";
    public static final String KEY_TEXT_STYLE = "text_style";
    public static final String KEY_CORNER_STYLE = "corner_style";
    public static final String KEY_MATCH_ORIG_SIZE = "match_orig_size";
    public static final String KEY_ALL_CAPS = "all_caps";
    public static final String KEY_TEXT_OUTLINE = "text_outline";
    public static final String KEY_TEXT_ALIGN = "text_align";
    public static final String KEY_LINE_SPACING = "line_spacing";
    public static final String KEY_TEXT_COLOR = "bubble_text_color";
    public static final String KEY_BOX_COLOR = "bubble_box_color";

    public boolean isDarkBubbles() { return prefs.getBoolean(KEY_DARK_BUBBLES, false); }
    public boolean isNightMode() { return prefs.getBoolean(KEY_NIGHT_MODE, true); }
    public boolean isAutoScrollEnabled() { return prefs.getBoolean(KEY_AUTO_SCROLL, true); }
    public boolean isInstantPreviewEnabled() { return prefs.getBoolean(KEY_INSTANT_PREVIEW, true); }
    public BubbleStyle getBubbleStyle() {
        return new BubbleStyle(
                prefs.getInt(KEY_BOX_SCALE_PCT, 100) / 100f,
                prefs.getInt(KEY_TEXT_SCALE_PCT, 100) / 100f,
                prefs.getInt(KEY_FONT_FAMILY, BubbleStyle.FONT_SANS),
                prefs.getInt(KEY_TEXT_STYLE, BubbleStyle.STYLE_BOLD),
                prefs.getInt(KEY_CORNER_STYLE, BubbleStyle.CORNER_AUTO),
                prefs.getBoolean(KEY_MATCH_ORIG_SIZE, true),
                prefs.getBoolean(KEY_ALL_CAPS, false),
                prefs.getBoolean(KEY_TEXT_OUTLINE, false),
                prefs.getInt(KEY_TEXT_ALIGN, BubbleStyle.ALIGN_CENTER),
                prefs.getInt(KEY_LINE_SPACING, BubbleStyle.SPACING_NORMAL),
                prefs.getInt(KEY_TEXT_COLOR, 0),
                prefs.getInt(KEY_BOX_COLOR, 0)
        );
    }
    public long getSettleDelayMs() {
        int v = prefs.getInt(KEY_SETTLE_MS, 900);
        return Math.max(200, Math.min(2500, v));
    }
    /** Scroll change threshold (MAD 0..255): 8 = sensitive, 12 = balanced, 22 = page-flip. */
    public double getScrollSensitivity() {
        int v = prefs.getInt(KEY_SCROLL_SENSITIVITY, 12);
        return Math.max(5, Math.min(35, v));
    }
    public String getFabSide() { return prefs.getString(KEY_FAB_SIDE, "right"); }
    public int getFabYPct() { return Math.max(10, Math.min(88, prefs.getInt(KEY_FAB_Y_PCT, 62))); }

    public void saveConfig(
            String provider,
            String apiKey,
            String model,
            String baseUrl,
            String targetLang,
            Map<String, Boolean> sourceLangs,
            int maxDim,
            boolean darkBubbles
    ) {
        saveConfig(provider, apiKey, model, baseUrl, targetLang, sourceLangs, maxDim, darkBubbles,
                isAutoScrollEnabled(), (int) getSettleDelayMs(), (int) getScrollSensitivity());
    }

    public void saveConfig(
            String provider,
            String apiKey,
            String model,
            String baseUrl,
            String targetLang,
            Map<String, Boolean> sourceLangs,
            int maxDim,
            boolean darkBubbles,
            boolean autoScroll,
            int settleMs,
            int scrollSensitivity
    ) {
        saveConfig(getEngineMode(), getOfflineModel(), getOfflineBackend(),
                provider, apiKey, model, baseUrl, targetLang, sourceLangs, maxDim, darkBubbles,
                autoScroll, settleMs, scrollSensitivity);
    }

    public void saveConfig(
            String engineMode,
            String offlineModel,
            String offlineBackend,
            String provider,
            String apiKey,
            String model,
            String baseUrl,
            String targetLang,
            Map<String, Boolean> sourceLangs,
            int maxDim,
            boolean darkBubbles,
            boolean autoScroll,
            int settleMs,
            int scrollSensitivity
    ) {
        SharedPreferences.Editor ed = prefs.edit()
                .putString(KEY_ENGINE_MODE, engineMode)
                .putString(KEY_OFFLINE_MODEL, offlineModel)
                .putString(KEY_OFFLINE_BACKEND, offlineBackend)
                .putString(KEY_PROVIDER, provider)
                .putString(KEY_API_KEY, apiKey.trim())
                .putString(KEY_MODEL, model.trim())
                .putString(KEY_BASE_URL, baseUrl.trim())
                .putString(KEY_TARGET_LANG, targetLang)
                .putInt(KEY_MAX_DIM, maxDim)
                .putBoolean(KEY_DARK_BUBBLES, darkBubbles)
                .putBoolean(KEY_AUTO_SCROLL, autoScroll)
                .putInt(KEY_SETTLE_MS, settleMs)
                .putInt(KEY_SCROLL_SENSITIVITY, scrollSensitivity);

        if (sourceLangs != null) {
            for (SourceLang sl : SOURCE_LANGS) {
                Boolean on = sourceLangs.get(sl.code);
                if (on != null) ed.putBoolean(langPrefKey(sl.code), on);
            }
            ed.remove(KEY_LEGACY_LANG_ZH);
        }
        ed.apply();
    }

    public void setEngineMode(String mode) {
        prefs.edit().putString(KEY_ENGINE_MODE, mode).apply();
    }

    public void setOfflineModel(String model) {
        prefs.edit().putString(KEY_OFFLINE_MODEL, model).apply();
    }

    public void setOfflineBackend(String backend) {
        prefs.edit().putString(KEY_OFFLINE_BACKEND, backend).apply();
    }

    public void setDarkBubbles(boolean dark) {
        prefs.edit().putBoolean(KEY_DARK_BUBBLES, dark).apply();
    }

    public void setNightMode(boolean night) {
        prefs.edit().putBoolean(KEY_NIGHT_MODE, night).apply();
    }

    public void setAutoScrollEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_SCROLL, enabled).apply();
    }

    public void setInstantPreviewEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_INSTANT_PREVIEW, enabled).apply();
    }

    public void saveBubbleStyle(BubbleStyle s) {
        if (s == null) return;
        prefs.edit()
                .putInt(KEY_BOX_SCALE_PCT, Math.round(s.boxScale * 100f))
                .putInt(KEY_TEXT_SCALE_PCT, Math.round(s.textScale * 100f))
                .putInt(KEY_FONT_FAMILY, s.fontFamily)
                .putInt(KEY_TEXT_STYLE, s.textStyle)
                .putInt(KEY_CORNER_STYLE, s.cornerStyle)
                .putBoolean(KEY_MATCH_ORIG_SIZE, s.matchOrigSize)
                .putBoolean(KEY_ALL_CAPS, s.allCaps)
                .putBoolean(KEY_TEXT_OUTLINE, s.textOutline)
                .putInt(KEY_TEXT_ALIGN, s.textAlign)
                .putInt(KEY_LINE_SPACING, s.lineSpacingMode)
                .putInt(KEY_TEXT_COLOR, s.textColor)
                .putInt(KEY_BOX_COLOR, s.boxColor)
                .apply();
    }

    public void saveFabPos(String side, int yPct) {
        prefs.edit()
                .putString(KEY_FAB_SIDE, side)
                .putInt(KEY_FAB_Y_PCT, Math.max(10, Math.min(88, yPct)))
                .apply();
    }

    public void clearApiKey() {
        prefs.edit().remove(KEY_API_KEY).apply();
    }
}
