package com.bravescreen.mangatranslator;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * App-private SharedPreferences wrapper (allowBackup=false keeps API key local).
 */
public final class AppPrefs {
    public static final String PREF_NAME = "manga_translate_prefs";

    public static final String KEY_PROVIDER = "provider"; // "gemini" or "openai"
    public static final String KEY_API_KEY = "api_key";
    public static final String KEY_MODEL = "model";
    public static final String KEY_BASE_URL = "base_url";
    public static final String KEY_TARGET_LANG = "target_lang";
    public static final String KEY_LANG_JA = "lang_ja";
    public static final String KEY_LANG_KO = "lang_ko";
    public static final String KEY_LANG_ZH = "lang_zh";
    public static final String KEY_MAX_DIM = "max_dim";
    public static final String KEY_DARK_BUBBLES = "dark_bubbles";
    public static final String KEY_FAB_SIDE = "fab_side"; // "right" | "left"
    public static final String KEY_FAB_Y_PCT = "fab_y_pct";

    public static final String DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite";
    public static final String DEFAULT_OPENAI_MODEL = "gpt-4o-mini";
    public static final String DEFAULT_OPENAI_BASE = "https://api.openai.com/v1";

    private final SharedPreferences prefs;

    public AppPrefs(Context ctx) {
        this.prefs = ctx.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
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

    public boolean isJaEnabled() { return prefs.getBoolean(KEY_LANG_JA, true); }
    public boolean isKoEnabled() { return prefs.getBoolean(KEY_LANG_KO, true); }
    public boolean isZhEnabled() { return prefs.getBoolean(KEY_LANG_ZH, true); }

    public int getMaxDim() {
        int v = prefs.getInt(KEY_MAX_DIM, 1280);
        if (v < 768) return 768;
        if (v > 2048) return 2048;
        return v;
    }

    public boolean isDarkBubbles() { return prefs.getBoolean(KEY_DARK_BUBBLES, false); }
    public String getFabSide() { return prefs.getString(KEY_FAB_SIDE, "right"); }
    public int getFabYPct() { return Math.max(10, Math.min(88, prefs.getInt(KEY_FAB_Y_PCT, 62))); }

    public void saveConfig(
            String provider,
            String apiKey,
            String model,
            String baseUrl,
            String targetLang,
            boolean ja,
            boolean ko,
            boolean zh,
            int maxDim,
            boolean darkBubbles
    ) {
        prefs.edit()
                .putString(KEY_PROVIDER, provider)
                .putString(KEY_API_KEY, apiKey.trim())
                .putString(KEY_MODEL, model.trim())
                .putString(KEY_BASE_URL, baseUrl.trim())
                .putString(KEY_TARGET_LANG, targetLang)
                .putBoolean(KEY_LANG_JA, ja)
                .putBoolean(KEY_LANG_KO, ko)
                .putBoolean(KEY_LANG_ZH, zh)
                .putInt(KEY_MAX_DIM, maxDim)
                .putBoolean(KEY_DARK_BUBBLES, darkBubbles)
                .apply();
    }

    public void setDarkBubbles(boolean dark) {
        prefs.edit().putBoolean(KEY_DARK_BUBBLES, dark).apply();
    }

    public void saveFabPos(String side, int yPct) {
        prefs.edit()
                .putString(KEY_FAB_SIDE, side)
                .putInt(KEY_FAB_Y_PCT, Math.max(10, Math.min(88, yPct)))
                .apply();
    }
}
