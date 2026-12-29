package com.bravescreen.mangatranslator;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Play-Store-ready Material-inspired setup UI with cohesive Light Mode & Night Mode,
 * edge-to-edge safe insets (Android 14/15), prominent MediaProjection disclosure,
 * Privacy Policy / Data Safety / Open-Source Licenses dialogs, live Box & Text Style preview,
 * and all 3 translation modes:
 * 1) Vision AI (API key — Gemini Native / OpenAI-Compatible)
 * 2) Online Free (No key — parallel on-device ML Kit OCR + free text batching)
 * 3) 100% Offline AI (No internet — parallel ML Kit OCR + Hy-MT2 1.8B / Qwen3 via LiteRT-LM,
 *    optional dual-pass ML Kit instant preview -> AI upgrade)
 */
public final class MainActivity extends Activity {
    private static final int REQ_OVERLAY = 1001;
    private static final int REQ_CAPTURE = 1002;
    private static final int REQ_NOTIF = 1003;

    private static final String[] TARGET_LANGS = {
            // English & Indian languages (13)
            "English", "Hindi", "Bengali", "Telugu", "Marathi", "Tamil",
            "Gujarati", "Kannada", "Malayalam", "Punjabi", "Urdu", "Odia", "Nepali",
            // East & Southeast Asian (9)
            "Japanese", "Korean", "Chinese (Simplified)", "Chinese (Traditional)",
            "Indonesian", "Malay", "Filipino", "Thai", "Vietnamese",
            // European (23)
            "Spanish", "French", "German", "Italian", "Portuguese", "Russian",
            "Ukrainian", "Polish", "Dutch", "Swedish", "Norwegian", "Danish",
            "Finnish", "Czech", "Slovak", "Romanian", "Hungarian", "Bulgarian",
            "Croatian", "Slovenian", "Greek", "Catalan", "Turkish",
            // Middle East, Africa & Others (7)
            "Arabic", "Persian", "Hebrew", "Swahili", "Georgian", "Icelandic", "Welsh"
    };
    private static final String[] QUALITIES = {"1024px Fast", "1280px Std", "1600px Sharp"};
    private static final int[] QUALITY_VALS = {1024, 1280, 1600};
    private static final String[] SETTLE_LABELS = {"Turbo (0.25s)", "Fast (0.5s)", "Balanced (0.9s)", "Token-saver (1.5s)"};
    private static final int[] SETTLE_VALS = {250, 500, 900, 1500};
    private static final String[] SENS_LABELS = {"Sensitive (small scroll)", "Balanced (normal)", "Page flip (large change)"};
    private static final int[] SENS_VALS = {8, 12, 22};

    private static final String[] OFFLINE_MODEL_LABELS = {
            "Hy-MT3 1.8B Translate (1.74 GB — Best 102 langs, 8 GB RAM)",
            "Hy-MT2 1.8B Translate (1.70 GB — Dedicated 33 langs)",
            "Qwen3 0.6B Turbo GPU (328 MB — Fastest GPU, 81 tok/s)",
            "Qwen3 1.7B INT8 (1.63 GB — Fast CPU+GPU, Natural)",
            "Qwen3 1.7B GPU (932 MB — Fast 1.7B GPU decode)",
            "Qwen3 0.6B INT8 (585 MB — Fast CPU)",
            "ML Kit Translate Only (~30 MB/lang — Instant ~100ms)"
    };
    private static final String[] OFFLINE_MODEL_IDS = {
            AppPrefs.OFFLINE_HY_MT3_1_8B,
            AppPrefs.OFFLINE_HY_MT2_1_8B,
            AppPrefs.OFFLINE_QWEN35_0_8B,
            AppPrefs.OFFLINE_QWEN3_1_7B_INT8,
            AppPrefs.OFFLINE_QWEN3_1_7B,
            AppPrefs.OFFLINE_QWEN3_0_6B_INT8,
            AppPrefs.OFFLINE_MLKIT_FAST
    };
    private static final String[] OFFLINE_BACKEND_LABELS = {
            "Auto (GPU if supported → 4 big-core CPU fallback)",
            "CPU Only (4 big cores — cooler & faster)"
    };
    private static final String[] FONT_FAMILY_LABELS = {
            "Sans-Serif", "Serif / Book", "Condensed (Manga)", "Monospace",
            "Medium (Clean)", "Casual (Comic)", "Cursive (Notes)", "Light (Narration)"
    };
    private static final String[] TEXT_STYLE_LABELS = {"Regular", "Bold", "Italic", "Bold Italic"};
    private static final String[] CORNER_STYLE_LABELS = {"Auto (by shape)", "Pill / Oval", "Soft Rounded", "Sharp Box"};
    private static final String[] TEXT_ALIGN_LABELS = {"Center", "Left", "Right", "Justify"};
    private static final String[] LINE_SPACING_LABELS = {"Tight", "Normal", "Airy"};

    private static final int ACCENT_VISION = 0xFFFB542B;
    private static final int ACCENT_NOKEY = 0xFF0E9F6E;
    private static final int ACCENT_OFFLINE = 0xFF6366F1;

    public static volatile boolean isVisible = false;

    private AppPrefs prefs;
    private ThemePalette pal = ThemePalette.NIGHT;
    private String selectedMode = AppPrefs.MODE_VISION;
    private final ExecutorService bgExec = Executors.newSingleThreadExecutor();
    private final AtomicBoolean downloadCancel = new AtomicBoolean(false);
    private volatile boolean isDownloadingModel = false;
    private int lastProgressPermille = 0;
    private String lastProgressText = "";

    // Mode tabs & cards
    private Button btnModeVision;
    private Button btnModeNoKey;
    private Button btnModeOffline;
    private View visionCard;
    private View nokeyCard;
    private View offlineCard;

    // Vision AI fields
    private Spinner spProvider;
    private EditText etApiKey;
    private EditText etModel;
    private EditText etBaseUrl;
    private View baseUrlWrap;
    private TextView tvStatus;

    // Offline AI fields
    private Spinner spOfflineModel;
    private Spinner spOfflineBackend;
    private View backendWrap;
    private CheckBox cbInstantPreview;
    private TextView tvOfflineStatus;
    private ProgressBar pbOffline;
    private Button btnDownloadModel;
    private Button btnDeleteModel;
    private Button btnDownloadMlKit;
    private TextView tvMlKitPacks;

    // Navigation & Settings state
    private static final int[] TEXT_COLOR_SWATCHES = {
            0xFF111319, 0xFFFFFFFF, 0xFFFFE066, 0xFFEF4444, 0xFFFB542B,
            0xFF3B82F6, 0xFF10B981, 0xFFA855F7, 0xFFEC4899
    };
    private static final int[] BOX_COLOR_SWATCHES = {
            0xFFFFFFFF, 0xFFFFF8E7, 0xFF0E1017, 0xFF1E293B, 0xFFFEF08A,
            0xFFE0F2FE, 0xFFDCFCE7, 0xFFFCE7F3, 0xFFFFEDD5
    };

    private static final int TAB_THEME = 0;
    private static final int TAB_APPEARANCE = 1;
    private static final int TAB_TRUST = 2;
    private boolean showingSettings = false;
    private int settingsTab = TAB_APPEARANCE;
    private boolean bindingSettings = false;
    private boolean bindingMain = false;
    private Object backCallback;
    private Button btnSettings;
    private Button btnTabTheme;
    private Button btnTabStyle;
    private Button btnTabTrust;
    private Button btnLightMode;
    private Button btnDarkMode;

    // Live style preview fields (Settings → Style)
    private StylePreviewView stylePreview;
    private SeekBar sbBoxSize;
    private TextView tvBoxSizeVal;
    private SeekBar sbTextSize;
    private TextView tvTextSizeVal;
    private Spinner spFontFamily;
    private Spinner spTextStyle;
    private Spinner spCornerStyle;
    private Spinner spTextAlign;
    private Spinner spLineSpacing;
    private CheckBox cbMatchOrigSize;
    private CheckBox cbAllCaps;
    private CheckBox cbTextOutline;
    private int customTextColor = 0;
    private int customBoxColor = 0;
    private TextView tvTextColorHex;
    private TextView tvBoxColorHex;
    private LinearLayout textSwatchRow;
    private LinearLayout boxSwatchRow;

    // Language transparency strip (Main → Languages)
    private LinearLayout langTrustWrap;
    private TextView tvLangTrustBadge;
    private TextView tvLangTrustTitle;
    private TextView tvLangTrustDetail;

    // Shared fields
    private String selectedTargetLang = "English";
    private TextView tvTargetValue;
    private Spinner spQuality;
    private Spinner spSettle;
    private Spinner spSens;
    private final Map<String, Boolean> selectedSourceLangs = new LinkedHashMap<>();
    private TextView tvSelectedLangsSummary;
    private CheckBox cbDark;
    private CheckBox cbAutoScroll;
    private TextView tvPermOverlayBadge;
    private TextView tvPermNotifBadge;
    private Button btnStart;
    private Button btnStop;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new AppPrefs(this);
        pal = ThemePalette.of(prefs.isNightMode());
        applySystemBars();
        buildUi();
        if (showingSettings) {
            loadSettingsValues();
        } else {
            loadValues();
            updateModeUi();
            refreshOfflineStatus();
            updateStateUi();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        isVisible = true;
        boolean prefNight = prefs.isNightMode();
        if (prefNight != pal.isNight) {
            if (showingSettings) saveSettingsValues();
            else saveValues();
            pal = ThemePalette.of(prefNight);
            applySystemBars();
            buildUi();
            if (showingSettings) {
                loadSettingsValues();
            } else {
                loadValues();
                updateModeUi();
                restoreDownloadUiIfActive();
            }
        }
        if (!showingSettings) {
            refreshOfflineStatus();
            updateStateUi();
        }
    }

    @Override
    protected void onPause() {
        isVisible = false;
        if (showingSettings) saveSettingsValues();
        else saveValues();
        super.onPause();
    }

    /** Lazy API 33+ wrapper prevents OnBackInvokedCallback verification errors on Android 8-12. */
    private static final class BackInvokedHelper {
        static Object register(Activity act, Runnable action) {
            android.window.OnBackInvokedCallback cb = action::run;
            act.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
            return cb;
        }

        static void unregister(Activity act, Object cb) {
            if (cb instanceof android.window.OnBackInvokedCallback) {
                act.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                        (android.window.OnBackInvokedCallback) cb);
            }
        }
    }

    private void syncBackCallback() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (showingSettings && backCallback == null) {
                backCallback = BackInvokedHelper.register(this, this::closeSettings);
            } else if (!showingSettings && backCallback != null) {
                BackInvokedHelper.unregister(this, backCallback);
                backCallback = null;
            }
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (showingSettings) {
            closeSettings();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            try { BackInvokedHelper.unregister(this, backCallback); } catch (Exception ignored) {}
            backCallback = null;
        }
        downloadCancel.set(true);
        bgExec.shutdownNow();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    private void applySystemBars() {
        Window w = getWindow();
        if (w == null) return;
        w.setStatusBarColor(pal.bg);
        w.setNavigationBarColor(pal.bg);
        View decor = w.getDecorView();
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController ctrl = w.getInsetsController();
            if (ctrl != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                ctrl.setSystemBarsAppearance(pal.isNight ? 0 : mask, mask);
            }
        } else {
            int flags = decor.getSystemUiVisibility();
            if (!pal.isNight) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            } else {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            decor.setSystemUiVisibility(flags);
        }
    }

    private void openSettings() {
        openSettingsTab(settingsTab);
    }

    private void openSettingsTab(int tab) {
        if (!showingSettings) {
            saveValues();
        } else if (settingsTab == TAB_APPEARANCE) {
            saveSettingsValues();
        }
        settingsTab = tab;
        showingSettings = true;
        syncBackCallback();
        buildUi();
        loadSettingsValues();
    }

    private void closeSettings() {
        if (showingSettings && settingsTab == TAB_APPEARANCE) {
            saveSettingsValues();
        }
        showingSettings = false;
        syncBackCallback();
        buildUi();
        loadValues();
        updateModeUi();
        restoreDownloadUiIfActive();
        refreshOfflineStatus();
        updateStateUi();
    }

    private void applyThemeLive(boolean nextNight) {
        if (nextNight == pal.isNight) return;
        if (showingSettings) saveSettingsValues();
        else saveValues();
        prefs.setNightMode(nextNight);
        pal = ThemePalette.of(nextNight);
        applySystemBars();
        buildUi();
        if (showingSettings) {
            loadSettingsValues();
        } else {
            loadValues();
            updateModeUi();
            restoreDownloadUiIfActive();
            refreshOfflineStatus();
            updateStateUi();
        }
    }

    private void restoreDownloadUiIfActive() {
        if (isDownloadingModel && pbOffline != null && tvOfflineStatus != null) {
            spOfflineModel.setEnabled(false);
            pbOffline.setVisibility(View.VISIBLE);
            pbOffline.setProgress(lastProgressPermille);
            btnDownloadModel.setText("Pause / Cancel Download");
            btnDownloadModel.setEnabled(true);
            btnDeleteModel.setVisibility(View.GONE);
            if (!lastProgressText.isEmpty()) tvOfflineStatus.setText(lastProgressText);
        }
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable roundBox(int fill, int stroke, float radDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(dp(radDp));
        if (stroke != 0) gd.setStroke(Math.max(1, dp(1)), stroke);
        return gd;
    }

    private LinearLayout card(LinearLayout root) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(roundBox(pal.cardBg, pal.cardBorder, 18));
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        if (!pal.isNight) {
            c.setElevation(dp(2));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        root.addView(c, lp);
        return c;
    }

    private TextView sectionEyebrow(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text.toUpperCase(Locale.US));
        tv.setTextColor(pal.textSecondary);
        tv.setTextSize(10.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(2);
        parent.addView(tv, lp);
        return tv;
    }

    private TextView heading(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(pal.textPrimary);
        tv.setTextSize(16f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        parent.addView(tv, lp);
        return tv;
    }

    private TextView label(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(pal.textSecondary);
        tv.setTextSize(12f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(4);
        parent.addView(tv, lp);
        return tv;
    }

    private EditText input(LinearLayout parent, String hint, int inputType) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(pal.hint);
        et.setTextColor(pal.textPrimary);
        et.setTextSize(14f);
        et.setInputType(inputType);
        et.setSingleLine(true);
        et.setBackground(roundBox(pal.inputBg, pal.inputBorder, 12));
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        parent.addView(et, lp);
        return et;
    }

    /** Wraps Spinner inside a crisp bordered container with a trailing chevron visible in both Light and Night Mode. */
    private Spinner styledSpinner(LinearLayout parent, String[] items) {
        FrameLayout wrap = new FrameLayout(this);
        wrap.setBackground(roundBox(pal.inputBg, pal.inputBorder, 12));

        Spinner sp = new Spinner(this);
        sp.setBackgroundColor(Color.TRANSPARENT);
        sp.setAdapter(makeAdapter(items));
        sp.setPadding(dp(4), 0, dp(28), 0);
        wrap.addView(sp, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView chevron = new TextView(this);
        chevron.setText("▾");
        chevron.setTextColor(pal.textSecondary);
        chevron.setTextSize(14f);
        chevron.setClickable(false);
        chevron.setFocusable(false);
        FrameLayout.LayoutParams chLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.END | Gravity.CENTER_VERTICAL);
        chLp.rightMargin = dp(12);
        wrap.addView(chevron, chLp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        parent.addView(wrap, lp);
        return sp;
    }

    private Button button(LinearLayout parent, String text, int fill, int textColor) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(textColor);
        b.setTextSize(14f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(roundBox(fill, 0, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        lp.topMargin = dp(10);
        parent.addView(b, lp);
        return b;
    }

    private Button modeTab(LinearLayout row, String title, boolean last) {
        Button b = new Button(this);
        b.setText(title);
        b.setAllCaps(false);
        b.setTextSize(12.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setPadding(dp(4), 0, dp(4), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        if (!last) lp.rightMargin = dp(6);
        row.addView(b, lp);
        return b;
    }

    private View permissionRow(LinearLayout parent, String titleText, String descText, TextView badgeOut, Runnable onTap) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(roundBox(pal.inputBg, pal.inputBorder, 12));
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        row.setOnClickListener(v -> onTap.run());

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(titleText);
        t.setTextColor(pal.textPrimary);
        t.setTextSize(13f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        textCol.addView(t);

        TextView d = new TextView(this);
        d.setText(descText);
        d.setTextColor(pal.textSecondary);
        d.setTextSize(11f);
        textCol.addView(d);

        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        badgeOut.setTextSize(10.5f);
        badgeOut.setTypeface(Typeface.DEFAULT_BOLD);
        badgeOut.setPadding(dp(8), dp(4), dp(8), dp(4));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.leftMargin = dp(8);
        row.addView(badgeOut, bLp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        parent.addView(row, lp);
        return row;
    }

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(pal.bg);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(32));
        sv.addView(root);

        // Edge-to-edge safe inset handling for Android 14 / 15 (API 35 target)
        sv.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = dp(14);
            int bot = dp(24);
            int left = dp(16);
            int right = dp(16);
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                top += sys.top;
                bot += sys.bottom;
                left += sys.left;
                right += sys.right;
            }
            root.setPadding(left, top, right, bot);
            return insets;
        });

        if (showingSettings) {
            buildSettingsScreen(root);
            setContentView(sv);
            return;
        }

        // Modern Material-style Top App Bar with Brand Badge + Settings Pill (contains Theme, Appearance & Privacy)
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hdrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdrLp.bottomMargin = dp(14);

        TextView logo = new TextView(this);
        logo.setText("文A");
        logo.setTextColor(Color.WHITE);
        logo.setTextSize(15f);
        logo.setTypeface(Typeface.DEFAULT_BOLD);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(roundBox(ACCENT_VISION, 0, 12));
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        logoLp.rightMargin = dp(12);
        header.addView(logo, logoLp);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout titleLine = new LinearLayout(this);
        titleLine.setOrientation(LinearLayout.HORIZONTAL);
        titleLine.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("Manga Translate");
        title.setTextColor(pal.textPrimary);
        title.setTextSize(20f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleLine.addView(title);

        TextView verChip = new TextView(this);
        verChip.setText("v2.7.1");
        verChip.setTextColor(pal.textSecondary);
        verChip.setTextSize(10f);
        verChip.setTypeface(Typeface.DEFAULT_BOLD);
        verChip.setBackground(roundBox(pal.buttonMutedBg, 0, 8));
        verChip.setPadding(dp(6), dp(2), dp(6), dp(2));
        LinearLayout.LayoutParams vcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vcLp.leftMargin = dp(8);
        titleLine.addView(verChip, vcLp);
        titleCol.addView(titleLine);

        TextView sub = new TextView(this);
        sub.setText("Floating comic & manga translator");
        sub.setTextColor(pal.textSecondary);
        sub.setTextSize(12f);
        titleCol.addView(sub);

        header.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        btnSettings = new Button(this);
        btnSettings.setText("⚙ Settings");
        btnSettings.setAllCaps(false);
        btnSettings.setTextSize(12f);
        btnSettings.setTypeface(Typeface.DEFAULT_BOLD);
        btnSettings.setTextColor(pal.buttonMutedText);
        btnSettings.setBackground(roundBox(pal.cardBg, pal.cardBorder, 18));
        btnSettings.setPadding(dp(12), 0, dp(12), 0);
        btnSettings.setOnClickListener(v -> openSettings());
        header.addView(btnSettings, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
        root.addView(header, hdrLp);

        // Card 0: 3-Way Translation Mode Selector
        LinearLayout modeCard = card(root);
        sectionEyebrow(modeCard, "Engine");
        heading(modeCard, "Translation Mode");
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        btnModeVision = modeTab(modeRow, "Vision AI", false);
        btnModeNoKey = modeTab(modeRow, "Online Free", false);
        btnModeOffline = modeTab(modeRow, "Offline AI", true);
        modeCard.addView(modeRow);

        btnModeVision.setOnClickListener(v -> { selectedMode = AppPrefs.MODE_VISION; updateModeUi(); saveValues(); });
        btnModeNoKey.setOnClickListener(v -> { selectedMode = AppPrefs.MODE_NOKEY; updateModeUi(); saveValues(); });
        btnModeOffline.setOnClickListener(v -> { selectedMode = AppPrefs.MODE_OFFLINE; updateModeUi(); refreshOfflineStatus(); saveValues(); });

        // Card 1A: Vision AI
        LinearLayout aiCard = card(root);
        visionCard = aiCard;
        sectionEyebrow(aiCard, "Cloud Vision (BYO Key)");
        heading(aiCard, "Vision AI Engine");
        label(aiCard, "Provider");
        spProvider = styledSpinner(aiCard, new String[]{
                "Gemini Native (Recommended)",
                "OpenAI-Compatible (GPT-4o / OpenRouter / Groq)"
        });

        label(aiCard, "API Key (stored privately on device)");
        etApiKey = input(aiCard, "Paste your API key", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        label(aiCard, "Model ID");
        etModel = input(aiCard, AppPrefs.DEFAULT_GEMINI_MODEL, InputType.TYPE_CLASS_TEXT);

        LinearLayout baseWrap = new LinearLayout(this);
        baseWrap.setOrientation(LinearLayout.VERTICAL);
        label(baseWrap, "Base URL (HTTPS, without /chat/completions)");
        etBaseUrl = input(baseWrap, AppPrefs.DEFAULT_OPENAI_BASE, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        aiCard.addView(baseWrap);
        baseUrlWrap = baseWrap;

        Button btnTest = button(aiCard, "Test API Connection", pal.buttonMutedBg, pal.buttonMutedText);
        btnTest.setOnClickListener(v -> {
            saveValues();
            tvStatus.setText("Testing API key...");
            tvStatus.setTextColor(pal.infoAccent);
            Executors.newSingleThreadExecutor().execute(() -> {
                try {
                    String msg = VisionClient.testConnection(prefs);
                    runOnUiThread(() -> {
                        tvStatus.setText("OK: " + msg);
                        tvStatus.setTextColor(pal.okText);
                    });
                } catch (Throwable t) {
                    runOnUiThread(() -> {
                        tvStatus.setText("Error: " + t.getMessage());
                        tvStatus.setTextColor(pal.statusAccent);
                    });
                }
            });
        });

        tvStatus = new TextView(this);
        tvStatus.setText("Best accuracy for stylized vertical manga, furigana, SFX, Thai, Bengali, Tamil, Telugu, Russian/Ukrainian, and Arabic/Persian/Urdu.");
        tvStatus.setTextColor(pal.statusAccent);
        tvStatus.setTextSize(12f);
        justify(tvStatus);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(8);
        aiCard.addView(tvStatus, stLp);

        spProvider.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                boolean openai = pos == 1;
                baseUrlWrap.setVisibility(openai ? View.VISIBLE : View.GONE);
                String cur = etModel.getText().toString().trim();
                if (openai && (cur.isEmpty() || cur.startsWith("gemini-"))) {
                    etModel.setText(AppPrefs.DEFAULT_OPENAI_MODEL);
                } else if (!openai && (cur.isEmpty() || cur.startsWith("gpt-"))) {
                    etModel.setText(AppPrefs.DEFAULT_GEMINI_MODEL);
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        // Card 1B: Online Free (No Key)
        LinearLayout nkCard = card(root);
        nokeyCard = nkCard;
        sectionEyebrow(nkCard, "Zero Setup");
        heading(nkCard, "Online Free Mode (No API Key)");
        TextView nkDesc = new TextView(this);
        nkDesc.setText("• Runs bundled on-device ML Kit OCR (Japanese, Korean, Chinese Simplified/Traditional, Devanagari Hindi/Marathi, and 15 Latin languages).\n"
                + "• Sends ONLY extracted text (~1 KB per page) over HTTPS — no images uploaded, no API key required.\n"
                + "• Note: Public translation endpoints may rate-limit under fast scrolling. Thai, Bengali, Tamil, Telugu, Russian/Ukrainian, and Arabic/Persian/Urdu OCR require Vision AI mode.");
        nkDesc.setTextColor(pal.textBody);
        nkDesc.setTextSize(12.5f);
        nkDesc.setLineSpacing(dp(2), 1.1f);
        justify(nkDesc);
        nkCard.addView(nkDesc);

        // Card 1C: 100% Offline AI
        LinearLayout offCard = card(root);
        offlineCard = offCard;
        sectionEyebrow(offCard, "On-Device Privacy");
        heading(offCard, "100% Offline Natural AI");

        TextView offIntro = new TextView(this);
        offIntro.setText("Zero API keys and zero internet after download. Uses LiteRT-LM 0.21.0 (built-in OpenCL sampler + YNNPACK CPU), live bubble-by-bubble streaming, greedy decoding, and 4 big-core CPU fallback tuned for 8 GB physical RAM. Recommended: Hy-MT3 1.8B (1.74 GB, 102 langs including Hindi & Indic). Compiled caches auto-build after download and delete cleanly with the model.");
        offIntro.setTextColor(pal.textBody);
        offIntro.setTextSize(12f);
        offIntro.setLineSpacing(dp(2), 1.08f);
        justify(offIntro);
        offCard.addView(offIntro);

        label(offCard, "Offline translation model");
        spOfflineModel = styledSpinner(offCard, OFFLINE_MODEL_LABELS);

        LinearLayout backWrap = new LinearLayout(this);
        backWrap.setOrientation(LinearLayout.VERTICAL);
        label(backWrap, "Inference hardware");
        spOfflineBackend = styledSpinner(backWrap, OFFLINE_BACKEND_LABELS);
        cbInstantPreview = makeCheck("Instant preview (ML Kit ~100ms → AI upgrade)");
        LinearLayout.LayoutParams ipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ipLp.topMargin = dp(6);
        backWrap.addView(cbInstantPreview, ipLp);
        offCard.addView(backWrap);
        backendWrap = backWrap;

        tvOfflineStatus = new TextView(this);
        tvOfflineStatus.setText("Checking local models...");
        tvOfflineStatus.setTextColor(pal.infoAccent);
        tvOfflineStatus.setTextSize(12f);
        justify(tvOfflineStatus);
        LinearLayout.LayoutParams osLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        osLp.topMargin = dp(8);
        offCard.addView(tvOfflineStatus, osLp);

        pbOffline = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pbOffline.setMax(1000);
        pbOffline.setVisibility(View.GONE);
        pbOffline.setProgressTintList(ColorStateList.valueOf(ACCENT_OFFLINE));
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        pbLp.topMargin = dp(6);
        offCard.addView(pbOffline, pbLp);

        btnDownloadModel = button(offCard, "Download Offline Model", ACCENT_OFFLINE, Color.WHITE);
        btnDownloadModel.setOnClickListener(v -> onDownloadOrCancelModel());

        btnDeleteModel = button(offCard, "Delete Downloaded Model", pal.dangerBg, pal.dangerText);
        btnDeleteModel.setVisibility(View.GONE);
        btnDeleteModel.setOnClickListener(v -> {
            String modelId = currentSelectedOfflineModelId();
            OfflineModelManager.deleteModel(this, modelId);
            refreshOfflineStatus();
            Toast.makeText(this, "Model deleted", Toast.LENGTH_SHORT).show();
        });

        label(offCard, "Fast offline fallback / instant preview packs (~30 MB/lang)");
        tvMlKitPacks = new TextView(this);
        tvMlKitPacks.setText("Installed packs: checking...");
        tvMlKitPacks.setTextColor(pal.textSecondary);
        tvMlKitPacks.setTextSize(11.5f);
        offCard.addView(tvMlKitPacks);

        btnDownloadMlKit = button(offCard, "Download ML Kit Fallback Packs", pal.buttonMutedBg, pal.buttonMutedText);
        btnDownloadMlKit.setOnClickListener(v -> downloadMlKitFallbackPacks());

        Button btnTestOffline = button(offCard, "Test Offline Translation", pal.buttonMutedBg, pal.buttonMutedText);
        btnTestOffline.setOnClickListener(v -> runOfflineSelfTest());

        spOfflineModel.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                refreshOfflineStatus();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        // Card 2: Languages (compact preset chips + multi-select dialog + side-by-side spinners)
        LinearLayout langCard = card(root);
        sectionEyebrow(langCard, "Languages");
        heading(langCard, "Source & Target Languages");

        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams presetRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        presetRowLp.bottomMargin = dp(8);

        Button btnJpOnly = makeMiniChip("JP Only");
        btnJpOnly.setPadding(dp(4), 0, dp(4), 0);
        btnJpOnly.setOnClickListener(v -> {
            for (AppPrefs.SourceLang sl : AppPrefs.SOURCE_LANGS) {
                selectedSourceLangs.put(sl.code, "ja".equals(sl.code));
            }
            updateSelectedLangsSummary();
            saveValues();
        });
        Button btnEastAsian = makeMiniChip("East Asian");
        btnEastAsian.setPadding(dp(4), 0, dp(4), 0);
        btnEastAsian.setOnClickListener(v -> {
            for (AppPrefs.SourceLang sl : AppPrefs.SOURCE_LANGS) {
                selectedSourceLangs.put(sl.code, sl.defaultEnabled);
            }
            updateSelectedLangsSummary();
            saveValues();
        });
        Button btnAllLangs = makeMiniChip("Select All");
        btnAllLangs.setPadding(dp(4), 0, dp(4), 0);
        btnAllLangs.setOnClickListener(v -> {
            for (AppPrefs.SourceLang sl : AppPrefs.SOURCE_LANGS) {
                selectedSourceLangs.put(sl.code, true);
            }
            updateSelectedLangsSummary();
            saveValues();
        });
        Button btnPickLangs = makeMiniChip("Search…");
        btnPickLangs.setPadding(dp(4), 0, dp(4), 0);
        btnPickLangs.setTextColor(ACCENT_VISION);
        btnPickLangs.setOnClickListener(v -> showSourceLangPickerDialog());

        LinearLayout.LayoutParams chipLp0 = new LinearLayout.LayoutParams(0, dp(34), 0.85f);
        chipLp0.rightMargin = dp(5);
        LinearLayout.LayoutParams chipLp1 = new LinearLayout.LayoutParams(0, dp(34), 1.05f);
        chipLp1.rightMargin = dp(5);
        LinearLayout.LayoutParams chipLp2 = new LinearLayout.LayoutParams(0, dp(34), 1.0f);
        chipLp2.rightMargin = dp(5);
        presets.addView(btnJpOnly, chipLp0);
        presets.addView(btnEastAsian, chipLp1);
        presets.addView(btnAllLangs, chipLp2);
        presets.addView(btnPickLangs, new LinearLayout.LayoutParams(0, dp(34), 0.95f));
        langCard.addView(presets, presetRowLp);

        LinearLayout summaryRow = new LinearLayout(this);
        summaryRow.setOrientation(LinearLayout.HORIZONTAL);
        summaryRow.setGravity(Gravity.CENTER_VERTICAL);
        summaryRow.setBackground(roundBox(pal.inputBg, pal.inputBorder, 12));
        summaryRow.setPadding(dp(12), dp(9), dp(12), dp(9));
        summaryRow.setOnClickListener(v -> showSourceLangPickerDialog());

        tvSelectedLangsSummary = new TextView(this);
        tvSelectedLangsSummary.setText("Active: Japanese, Korean, ZH-Simpl., ZH-Trad.");
        tvSelectedLangsSummary.setTextColor(pal.textPrimary);
        tvSelectedLangsSummary.setTextSize(12f);
        tvSelectedLangsSummary.setMaxLines(2);
        summaryRow.addView(tvSelectedLangsSummary, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView editChevron = new TextView(this);
        editChevron.setText("▾");
        editChevron.setTextColor(pal.textSecondary);
        editChevron.setTextSize(14f);
        LinearLayout.LayoutParams ecLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ecLp.leftMargin = dp(8);
        summaryRow.addView(editChevron, ecLp);
        langCard.addView(summaryRow);

        LinearLayout tgtQualRow = new LinearLayout(this);
        tgtQualRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout tgtCol = new LinearLayout(this);
        tgtCol.setOrientation(LinearLayout.VERTICAL);
        label(tgtCol, "Translate into (search 52)");

        LinearLayout tgtBox = new LinearLayout(this);
        tgtBox.setOrientation(LinearLayout.HORIZONTAL);
        tgtBox.setGravity(Gravity.CENTER_VERTICAL);
        tgtBox.setBackground(roundBox(pal.inputBg, pal.inputBorder, 12));
        tgtBox.setPadding(dp(12), 0, dp(10), 0);
        tgtBox.setOnClickListener(v -> showTargetLangPickerDialog());
        tvTargetValue = new TextView(this);
        tvTargetValue.setText(selectedTargetLang);
        tvTargetValue.setTextColor(pal.textPrimary);
        tvTargetValue.setTextSize(13.5f);
        tvTargetValue.setSingleLine(true);
        tgtBox.addView(tvTargetValue, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView tgtChev = new TextView(this);
        tgtChev.setText("▾");
        tgtChev.setTextColor(pal.textSecondary);
        tgtChev.setTextSize(14f);
        tgtBox.addView(tgtChev);
        tgtCol.addView(tgtBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));

        LinearLayout qualCol = new LinearLayout(this);
        qualCol.setOrientation(LinearLayout.VERTICAL);
        label(qualCol, "Sharpness");
        spQuality = styledSpinner(qualCol, QUALITIES);
        LinearLayout.LayoutParams tqLeft = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f);
        tqLeft.rightMargin = dp(6);
        tgtQualRow.addView(tgtCol, tqLeft);
        tgtQualRow.addView(qualCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f));
        langCard.addView(tgtQualRow);

        spQuality.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                if (!bindingMain) saveValues();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        // Live plain-language Trust & Compatibility strip (tap to open full Trust & Privacy tab)
        langTrustWrap = new LinearLayout(this);
        langTrustWrap.setOrientation(LinearLayout.VERTICAL);
        langTrustWrap.setBackground(roundBox(pal.inputBg, pal.inputBorder, 12));
        langTrustWrap.setPadding(dp(11), dp(9), dp(11), dp(9));
        langTrustWrap.setOnClickListener(v -> openSettingsTab(TAB_TRUST));
        LinearLayout.LayoutParams ltLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ltLp.topMargin = dp(10);

        LinearLayout ltHdr = new LinearLayout(this);
        ltHdr.setOrientation(LinearLayout.HORIZONTAL);
        ltHdr.setGravity(Gravity.CENTER_VERTICAL);

        tvLangTrustBadge = new TextView(this);
        tvLangTrustBadge.setText("TRUST");
        tvLangTrustBadge.setTextSize(9.5f);
        tvLangTrustBadge.setTypeface(Typeface.DEFAULT_BOLD);
        tvLangTrustBadge.setPadding(dp(6), dp(2), dp(6), dp(2));
        LinearLayout.LayoutParams ltbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ltbLp.rightMargin = dp(7);
        ltHdr.addView(tvLangTrustBadge, ltbLp);

        tvLangTrustTitle = new TextView(this);
        tvLangTrustTitle.setText("Checking language privacy & support...");
        tvLangTrustTitle.setTextColor(pal.textPrimary);
        tvLangTrustTitle.setTextSize(11.5f);
        tvLangTrustTitle.setTypeface(Typeface.DEFAULT_BOLD);
        ltHdr.addView(tvLangTrustTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView ltLink = new TextView(this);
        ltLink.setText("Trust ▸");
        ltLink.setTextColor(ACCENT_VISION);
        ltLink.setTextSize(11f);
        ltLink.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams ltlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ltlLp.leftMargin = dp(6);
        ltHdr.addView(ltLink, ltlLp);
        langTrustWrap.addView(ltHdr);

        tvLangTrustDetail = new TextView(this);
        tvLangTrustDetail.setText("Tap to open the Trust & Privacy tab.");
        tvLangTrustDetail.setTextColor(pal.textSecondary);
        tvLangTrustDetail.setTextSize(11f);
        tvLangTrustDetail.setLineSpacing(dp(1.2f), 1.05f);
        justify(tvLangTrustDetail);
        LinearLayout.LayoutParams ltdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ltdLp.topMargin = dp(4);
        langTrustWrap.addView(tvLangTrustDetail, ltdLp);
        langCard.addView(langTrustWrap, ltLp);

        // Card 3: Auto-Translate & Scroll
        LinearLayout autoCard = card(root);
        sectionEyebrow(autoCard, "Reader Controls");
        heading(autoCard, "Auto-Translate While Scrolling");
        cbAutoScroll = makeCheck("Enable auto-scroll (touches pass through bubbles)");
        autoCard.addView(cbAutoScroll);

        label(autoCard, "Wait after you stop scrolling before translating");
        spSettle = styledSpinner(autoCard, SETTLE_LABELS);

        label(autoCard, "Scroll detection sensitivity");
        spSens = styledSpinner(autoCard, SENS_LABELS);

        TextView autoHint = new TextView(this);
        autoHint.setText("Only translates once scrolling stops. Caches 60 pages + remembers the last 100 offline bubbles in RAM so scrolling back up is instant even on webtoons.");
        autoHint.setTextColor(pal.textSecondary);
        autoHint.setTextSize(11.5f);
        autoHint.setLineSpacing(dp(1.5f), 1.05f);
        justify(autoHint);
        LinearLayout.LayoutParams ahLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ahLp.topMargin = dp(8);
        autoCard.addView(autoHint, ahLp);

        // Card 4: Permissions & Prominent Disclosure (Google Play compliant)
        LinearLayout runCard = card(root);
        sectionEyebrow(runCard, "Setup & Launch");
        heading(runCard, "Permissions & Start");

        tvPermOverlayBadge = new TextView(this);
        permissionRow(runCard,
                "Display over other apps",
                "Draws translated bubbles above your reader",
                tvPermOverlayBadge,
                () -> {
                    if (!Settings.canDrawOverlays(this)) {
                        startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName())), REQ_OVERLAY);
                    }
                });

        tvPermNotifBadge = new TextView(this);
        permissionRow(runCard,
                "Notifications (Android 13+)",
                "Shows ongoing overlay status & Stop button",
                tvPermNotifBadge,
                () -> {
                    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
                    }
                });

        Button btnSave = button(runCard, "Save Settings", pal.buttonMutedBg, pal.buttonMutedText);
        btnSave.setOnClickListener(v -> {
            saveValues();
            Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show();
        });

        btnStart = button(runCard, "Start Floating Overlay", ACCENT_VISION, Color.WHITE);
        btnStart.setOnClickListener(v -> startFlowWithDisclosure());

        btnStop = button(runCard, "Stop Overlay", pal.dangerBg, pal.dangerText);
        btnStop.setOnClickListener(v -> {
            stopService(new Intent(this, OverlayService.class));
            updateStateUi();
        });

        TextView tip = new TextView(this);
        tip.setText("Green 文A = Always translating (swipe through bubbles freely; tap = translate now; long-press = Quick Menu with Light/Dark toggle & Stop). Open ⚙ Settings above for Theme, Box & Text Style, and Privacy.");
        tip.setTextColor(pal.textSecondary);
        tip.setTextSize(11.5f);
        tip.setLineSpacing(dp(1.5f), 1.06f);
        justify(tip);
        LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tipLp.topMargin = dp(10);
        runCard.addView(tip, tipLp);

        setContentView(sv);
    }

    /** Dedicated 3-tab Settings screen: Display Theme, Style (Box & Text), and Trust & Privacy. */
    private void buildSettingsScreen(LinearLayout root) {
        stylePreview = null;

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hdrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdrLp.bottomMargin = dp(12);

        Button btnBack = new Button(this);
        btnBack.setText("← Back");
        btnBack.setAllCaps(false);
        btnBack.setTextSize(12.5f);
        btnBack.setTypeface(Typeface.DEFAULT_BOLD);
        btnBack.setTextColor(pal.buttonMutedText);
        btnBack.setBackground(roundBox(pal.cardBg, pal.cardBorder, 18));
        btnBack.setPadding(dp(12), 0, dp(12), 0);
        btnBack.setOnClickListener(v -> closeSettings());
        LinearLayout.LayoutParams bkLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
        bkLp.rightMargin = dp(12);
        header.addView(btnBack, bkLp);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("Settings");
        title.setTextColor(pal.textPrimary);
        title.setTextSize(20f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleCol.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Theme, bubble style & plain-language privacy");
        sub.setTextColor(pal.textSecondary);
        sub.setTextSize(12f);
        titleCol.addView(sub);

        header.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(header, hdrLp);

        // Segmented 3-Tab Switcher
        LinearLayout tabWrap = new LinearLayout(this);
        tabWrap.setOrientation(LinearLayout.HORIZONTAL);
        tabWrap.setBackground(roundBox(pal.cardBg, pal.cardBorder, 14));
        tabWrap.setPadding(dp(4), dp(4), dp(4), dp(4));
        LinearLayout.LayoutParams twLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        twLp.bottomMargin = dp(12);
        btnTabTheme = modeTab(tabWrap, "Theme", false);
        btnTabStyle = modeTab(tabWrap, "Style", false);
        btnTabTrust = modeTab(tabWrap, "Trust & Privacy", true);
        btnTabTheme.setOnClickListener(v -> openSettingsTab(TAB_THEME));
        btnTabStyle.setOnClickListener(v -> openSettingsTab(TAB_APPEARANCE));
        btnTabTrust.setOnClickListener(v -> openSettingsTab(TAB_TRUST));
        root.addView(tabWrap, twLp);
        updateSettingsTabBar();

        if (settingsTab == TAB_THEME) {
            LinearLayout themeCard = card(root);
            sectionEyebrow(themeCard, "Display Theme");
            heading(themeCard, "Light Mode & Dark Mode");
            LinearLayout themeRow = new LinearLayout(this);
            themeRow.setOrientation(LinearLayout.HORIZONTAL);
            btnLightMode = modeTab(themeRow, "☀ Light Mode", false);
            btnDarkMode = modeTab(themeRow, "🌙 Dark Mode", true);
            themeCard.addView(themeRow);
            btnLightMode.setOnClickListener(v -> applyThemeLive(false));
            btnDarkMode.setOnClickListener(v -> applyThemeLive(true));
            updateThemeTabsUi();

            TextView themeHint = new TextView(this);
            themeHint.setText("You can also switch Light/Dark Mode live while reading from the floating bubble Quick Menu (long-press 文A).");
            themeHint.setTextColor(pal.textSecondary);
            themeHint.setTextSize(12f);
            themeHint.setLineSpacing(dp(1.5f), 1.08f);
            justify(themeHint);
            LinearLayout.LayoutParams thLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            thLp.topMargin = dp(10);
            themeCard.addView(themeHint, thLp);
            return;
        }

        if (settingsTab == TAB_TRUST) {
            buildTrustTab(root);
            return;
        }

        // TAB_APPEARANCE: Box & Text Style with Live Interactive Example Preview
        LinearLayout styleCard = card(root);
        sectionEyebrow(styleCard, "Appearance");
        LinearLayout styleHdr = new LinearLayout(this);
        styleHdr.setOrientation(LinearLayout.HORIZONTAL);
        styleHdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView styleTitle = new TextView(this);
        styleTitle.setText("Box & Text Style");
        styleTitle.setTextColor(pal.textPrimary);
        styleTitle.setTextSize(16f);
        styleTitle.setTypeface(Typeface.DEFAULT_BOLD);
        styleHdr.addView(styleTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button btnResetStyle = makeMiniChip("Reset");
        btnResetStyle.setOnClickListener(v -> {
            sbBoxSize.setProgress(25);
            sbTextSize.setProgress(30);
            spFontFamily.setSelection(BubbleStyle.FONT_SANS);
            spTextStyle.setSelection(BubbleStyle.STYLE_BOLD);
            spCornerStyle.setSelection(BubbleStyle.CORNER_AUTO);
            spTextAlign.setSelection(BubbleStyle.ALIGN_CENTER);
            spLineSpacing.setSelection(BubbleStyle.SPACING_NORMAL);
            cbMatchOrigSize.setChecked(true);
            cbAllCaps.setChecked(false);
            cbTextOutline.setChecked(false);
            customTextColor = 0;
            customBoxColor = 0;
            rebuildColorSwatches();
            refreshStylePreview();
            saveSettingsValues();
        });
        styleHdr.addView(btnResetStyle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        shLp.bottomMargin = dp(10);
        styleCard.addView(styleHdr, shLp);

        stylePreview = new StylePreviewView(this);
        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(146));
        prevLp.bottomMargin = dp(8);
        styleCard.addView(stylePreview, prevLp);

        tvBoxSizeVal = new TextView(this);
        sbBoxSize = sliderRow(styleCard, "Box Size", tvBoxSizeVal, 60, 25); // 75%..135%

        tvTextSizeVal = new TextView(this);
        sbTextSize = sliderRow(styleCard, "Text Size", tvTextSizeVal, 75, 30); // 70%..145%

        LinearLayout fontRow = new LinearLayout(this);
        fontRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout famCol = new LinearLayout(this);
        famCol.setOrientation(LinearLayout.VERTICAL);
        label(famCol, "Font (8 built-in)");
        spFontFamily = styledSpinner(famCol, FONT_FAMILY_LABELS);
        LinearLayout wtCol = new LinearLayout(this);
        wtCol.setOrientation(LinearLayout.VERTICAL);
        label(wtCol, "Style");
        spTextStyle = styledSpinner(wtCol, TEXT_STYLE_LABELS);
        LinearLayout.LayoutParams halfL = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        halfL.rightMargin = dp(6);
        fontRow.addView(famCol, halfL);
        fontRow.addView(wtCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        styleCard.addView(fontRow);

        label(styleCard, "Box corners");
        spCornerStyle = styledSpinner(styleCard, CORNER_STYLE_LABELS);

        LinearLayout fmtRow = new LinearLayout(this);
        fmtRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout alignCol = new LinearLayout(this);
        alignCol.setOrientation(LinearLayout.VERTICAL);
        label(alignCol, "Text align");
        spTextAlign = styledSpinner(alignCol, TEXT_ALIGN_LABELS);
        LinearLayout spCol = new LinearLayout(this);
        spCol.setOrientation(LinearLayout.VERTICAL);
        label(spCol, "Line spacing");
        spLineSpacing = styledSpinner(spCol, LINE_SPACING_LABELS);
        LinearLayout.LayoutParams fmtLeft = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        fmtLeft.rightMargin = dp(6);
        fmtRow.addView(alignCol, fmtLeft);
        fmtRow.addView(spCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        styleCard.addView(fmtRow);

        cbAllCaps = makeCheck("ALL CAPS (classic comic lettering)");
        LinearLayout.LayoutParams acLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        acLp.topMargin = dp(8);
        styleCard.addView(cbAllCaps, acLp);

        cbTextOutline = makeCheck("Text outline (crisp contrasting border)");
        LinearLayout.LayoutParams toLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        toLp.topMargin = dp(2);
        styleCard.addView(cbTextOutline, toLp);

        cbMatchOrigSize = makeCheck("Match original text size (keeps bubbles consistent)");
        LinearLayout.LayoutParams moLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        moLp.topMargin = dp(2);
        styleCard.addView(cbMatchOrigSize, moLp);

        cbDark = makeCheck("Dark speech bubbles (AMOLED / night reading)");
        LinearLayout.LayoutParams darkLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        darkLp.topMargin = dp(2);
        styleCard.addView(cbDark, darkLp);

        // Custom Text Color swatch picker
        tvTextColorHex = new TextView(this);
        textSwatchRow = addColorPickerSection(styleCard, "Text color", tvTextColorHex, true);

        // Custom Box Color swatch picker
        tvBoxColorHex = new TextView(this);
        boxSwatchRow = addColorPickerSection(styleCard, "Box color", tvBoxColorHex, false);
        rebuildColorSwatches();

        SeekBar.OnSeekBarChangeListener previewSeek = new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                refreshStylePreview();
                if (!bindingSettings) saveSettingsValues();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        };
        sbBoxSize.setOnSeekBarChangeListener(previewSeek);
        sbTextSize.setOnSeekBarChangeListener(previewSeek);

        AdapterView.OnItemSelectedListener previewSpin = new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                refreshStylePreview();
                if (!bindingSettings) saveSettingsValues();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        };
        spFontFamily.setOnItemSelectedListener(previewSpin);
        spTextStyle.setOnItemSelectedListener(previewSpin);
        spCornerStyle.setOnItemSelectedListener(previewSpin);
        spTextAlign.setOnItemSelectedListener(previewSpin);
        spLineSpacing.setOnItemSelectedListener(previewSpin);
        cbAllCaps.setOnCheckedChangeListener((b, c) -> {
            refreshStylePreview();
            if (!bindingSettings) saveSettingsValues();
        });
        cbTextOutline.setOnCheckedChangeListener((b, c) -> {
            refreshStylePreview();
            if (!bindingSettings) saveSettingsValues();
        });
        cbMatchOrigSize.setOnCheckedChangeListener((b, c) -> {
            refreshStylePreview();
            if (!bindingSettings) saveSettingsValues();
        });
        cbDark.setOnCheckedChangeListener((b, c) -> {
            refreshStylePreview();
            if (!bindingSettings) saveSettingsValues();
        });
    }

    private void updateSettingsTabBar() {
        if (btnTabTheme == null || btnTabStyle == null || btnTabTrust == null) return;
        styleSettingsTab(btnTabTheme, settingsTab == TAB_THEME, ACCENT_VISION);
        styleSettingsTab(btnTabStyle, settingsTab == TAB_APPEARANCE, ACCENT_VISION);
        styleSettingsTab(btnTabTrust, settingsTab == TAB_TRUST, ACCENT_NOKEY);
    }

    private void styleSettingsTab(Button b, boolean active, int accent) {
        b.setBackground(roundBox(active ? accent : Color.TRANSPARENT, 0, 10));
        b.setTextColor(active ? Color.WHITE : pal.buttonMutedText);
        b.setTextSize(12f);
    }

    private void buildTrustTab(LinearLayout root) {
        String activeMode = prefs.getEngineMode();
        List<String> enabledSources = prefs.getEnabledSourceLangs();
        String targetLang = prefs.getTargetLang();
        LanguageSupportMatrix.TrustReport report =
                LanguageSupportMatrix.buildReport(activeMode, enabledSources, targetLang);

        // Card A: Plain-Language Privacy Promises
        LinearLayout promisesCard = card(root);
        sectionEyebrow(promisesCard, "Plain-Language Privacy");
        heading(promisesCard, "Our Privacy Promises");
        trustPromiseRow(promisesCard, "Screen Capture", "Read temporarily in memory only. Never saved, recorded, or sent to any developer server.", "RAM ONLY", ACCENT_NOKEY);
        trustPromiseRow(promisesCard, "Local Scroll Memory", "60-page cache + 100-bubble offline text memory live in RAM and wipe when you tap Stop.", "AUTO-CLEAR", ACCENT_OFFLINE);
        trustPromiseRow(promisesCard, "Ads, Trackers & Accounts", "Zero ads, zero analytics SDKs, zero sign-in, and zero developer backend servers.", "NONE", ACCENT_NOKEY);
        trustPromiseRow(promisesCard, "Protected Apps", "Black frames from banking/DRM apps (FLAG_SECURE) are skipped automatically.", "AUTO-SKIP", ACCENT_VISION);

        // Card B: Exact Data Flow Per Mode
        LinearLayout flowCard = card(root);
        sectionEyebrow(flowCard, "Transparency");
        heading(flowCard, "What Leaves Your Device");
        dataFlowRow(flowCard, "Offline AI", LanguageSupportMatrix.dataFlowForMode(AppPrefs.MODE_OFFLINE),
                AppPrefs.MODE_OFFLINE.equals(activeMode), ACCENT_OFFLINE);
        dataFlowRow(flowCard, "Online Free", LanguageSupportMatrix.dataFlowForMode(AppPrefs.MODE_NOKEY),
                AppPrefs.MODE_NOKEY.equals(activeMode), ACCENT_NOKEY);
        dataFlowRow(flowCard, "Vision AI (BYO Key)", LanguageSupportMatrix.dataFlowForMode(AppPrefs.MODE_VISION),
                AppPrefs.MODE_VISION.equals(activeMode), ACCENT_VISION);

        // Card C: Language Coverage & Honest Limits
        LinearLayout langTrustCard = card(root);
        sectionEyebrow(langTrustCard, "Language Transparency");
        heading(langTrustCard, "Your Selected Languages");

        LinearLayout currentBox = new LinearLayout(this);
        currentBox.setOrientation(LinearLayout.VERTICAL);
        int statusColor = report.status == LanguageSupportMatrix.STATUS_WARN
                ? pal.dangerText
                : (report.status == LanguageSupportMatrix.STATUS_PARTIAL ? pal.statusAccent : pal.okText);
        int statusBg = report.status == LanguageSupportMatrix.STATUS_WARN
                ? pal.dangerBg
                : (pal.isNight ? 0x1F10B981 : 0x14059669);
        if (report.status == LanguageSupportMatrix.STATUS_PARTIAL) {
            statusBg = pal.isNight ? 0x26FB542B : 0x14FB542B;
        }
        currentBox.setBackground(roundBox(statusBg, pal.cardBorder, 12));
        currentBox.setPadding(dp(12), dp(10), dp(12), dp(10));

        TextView ct = new TextView(this);
        ct.setText(report.headline);
        ct.setTextColor(statusColor);
        ct.setTextSize(12.5f);
        ct.setTypeface(Typeface.DEFAULT_BOLD);
        currentBox.addView(ct);

        TextView cd = new TextView(this);
        cd.setText(report.detail);
        cd.setTextColor(pal.textBody);
        cd.setTextSize(11.5f);
        cd.setLineSpacing(dp(1.4f), 1.06f);
        justify(cd);
        LinearLayout.LayoutParams cdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cdLp.topMargin = dp(4);
        currentBox.addView(cd, cdLp);

        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.bottomMargin = dp(10);
        langTrustCard.addView(currentBox, cbLp);

        trustPromiseRow(langTrustCard, "Offline OCR (21 / 30)",
                "Japanese, Korean, Chinese (Hans/Hant), Hindi, Marathi, and 15 Latin scripts run 100% offline.",
                "ON-DEVICE", ACCENT_NOKEY);
        trustPromiseRow(langTrustCard, "Vision AI OCR Only (9 / 30)",
                "Thai, Bengali, Tamil, Telugu, Urdu, Russian, Ukrainian, Arabic, and Persian need Vision AI.",
                "CLOUD OCR", ACCENT_VISION);
        trustPromiseRow(langTrustCard, "ML Kit Translate (48 / 52)",
                "Malayalam, Punjabi, Odia, and Nepali are excluded by ML Kit — use Qwen3/Hy-MT2 or cloud instead.",
                "LIMITATION", ACCENT_OFFLINE);

        // Card D: Your Data & One-Tap Controls (Play Store User Control Compliance)
        LinearLayout ctrlCard = card(root);
        sectionEyebrow(ctrlCard, "Your Data & Controls");
        heading(ctrlCard, "Storage, Safety & Policies");

        long modelBytes = OfflineModelManager.totalDownloadedBytes(this);
        String storageSummary = modelBytes > 0
                ? String.format(Locale.US, "Offline models using %.0f MB (no-backup private storage)", modelBytes / (1024.0 * 1024.0))
                : "No offline .litertlm models stored on device";
        TextView storageTv = new TextView(this);
        storageTv.setText(storageSummary);
        storageTv.setTextColor(pal.textSecondary);
        storageTv.setTextSize(12f);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.bottomMargin = dp(8);
        ctrlCard.addView(storageTv, stLp);

        actionListRow(ctrlCard, "Delete All Offline Models",
                modelBytes > 0 ? "Frees local storage immediately" : "Nothing downloaded yet",
                pal.dangerText, () -> {
                    if (OfflineModelManager.totalDownloadedBytes(this) == 0) {
                        Toast.makeText(this, "No offline models to delete.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    new AlertDialog.Builder(this, pal.isNight ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                            : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                            .setTitle("Delete All Offline Models?")
                            .setMessage("Removes every downloaded .litertlm model and partial download from app-private storage.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Delete", (d, w) -> {
                                int n = OfflineModelManager.deleteAllModels(this);
                                Toast.makeText(this, "Deleted " + n + " model file(s).", Toast.LENGTH_SHORT).show();
                                buildUi();
                                loadSettingsValues();
                            })
                            .show();
                });

        boolean hasKey = !prefs.getApiKey().isEmpty();
        actionListRow(ctrlCard, "Clear Saved API Key",
                hasKey ? "Removes your key from device-private storage" : "No API key saved",
                hasKey ? pal.dangerText : pal.textSecondary, () -> {
                    if (prefs.getApiKey().isEmpty()) {
                        Toast.makeText(this, "No API key is currently saved.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    new AlertDialog.Builder(this, pal.isNight ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                            : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                            .setTitle("Clear Saved API Key?")
                            .setMessage("Removes your Vision AI API key from local app storage immediately.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Clear", (d, w) -> {
                                prefs.clearApiKey();
                                Toast.makeText(this, "API key cleared.", Toast.LENGTH_SHORT).show();
                                buildUi();
                                loadSettingsValues();
                            })
                            .show();
                });

        actionListRow(ctrlCard, "Privacy Policy", "Summary of RAM-only processing & per-mode rules", pal.textPrimary,
                () -> showInfoDialog("Privacy Policy",
                        "• Screen frames are captured ONLY after you start the overlay and approve Android's prompt.\n\n"
                                + "• Frames live temporarily in RAM and are NEVER recorded, saved, or sent to any developer server.\n\n"
                                + "• Offline AI runs 100% on-device after downloading public Apache 2.0 models (verified via SHA-256).\n\n"
                                + "• Online Free sends only extracted text strings (never images) over HTTPS to translate.googleapis.com.\n\n"
                                + "• Vision AI sends downscaled images directly to your chosen provider over HTTPS. Gemini keys use the x-goog-api-key header (never URL query strings), stored locally with allowBackup=false and excluded from Android 12+ cloud backups.\n\n"
                                + "• 60-page cache + 100-bubble text memory clear when the overlay stops.\n\n"
                                + "Full policy:\n" + getString(R.string.privacy_policy_url)));

        actionListRow(ctrlCard, "Permissions & Data Safety", "Why each permission is requested", pal.textPrimary,
                () -> showInfoDialog("Permissions & Data Safety",
                        "• SYSTEM_ALERT_WINDOW — draws the floating 文A button and translated speech bubbles.\n"
                                + "• FOREGROUND_SERVICE_MEDIA_PROJECTION — reads visible screen frames in RAM while reading.\n"
                                + "• INTERNET / ACCESS_NETWORK_STATE — HTTPS-only translation calls & one-time model downloads.\n"
                                + "• POST_NOTIFICATIONS — ongoing status notification with a one-tap Stop button.\n\n"
                                + "Cleartext HTTP traffic is blocked app-wide via network_security_config.xml. Protected (FLAG_SECURE) screens are skipped automatically."));

        actionListRow(ctrlCard, "Open-Source & SDK Licenses", "LiteRT-LM, Qwen3, Hy-MT2, ML Kit", pal.textPrimary,
                () -> showInfoDialog("Open-Source & SDK Attribution",
                        "• Google AI Edge LiteRT-LM (Apache 2.0)\n"
                                + "• Qwen3 1.7B / Qwen3 0.6B quantized models by Alibaba Qwen & litert-community (Apache 2.0)\n"
                                + "• Hy-MT3 1.8B & Hy-MT2 1.8B translation models by Tencent & litert-community (Apache 2.0)\n"
                                + "• Google ML Kit Text Recognition v2 (Latin, Japanese, Korean, Chinese, Devanagari) & On-Device Translation (Google ML Kit Terms of Service)\n\n"
                                + "Manga Translate Overlay v2.7.1 (targetSdk 35)\n"
                                + "Zero ad or tracking SDKs bundled."));

        actionListRow(ctrlCard, "Open Hosted Privacy Policy ↗", "View full document on GitHub in your browser", ACCENT_VISION, () -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.privacy_policy_url))));
            } catch (Throwable t) {
                Toast.makeText(this, "No browser app found to open link.", Toast.LENGTH_SHORT).show();
            }
        });

        TextView footer = new TextView(this);
        footer.setText("Manga Translate Overlay v2.7.1 • HTTPS-only • No backup • Zero tracking");
        footer.setTextColor(pal.textSecondary);
        footer.setTextSize(11f);
        footer.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = dp(8);
        ctrlCard.addView(footer, fLp);
    }

    private void trustPromiseRow(LinearLayout parent, String titleText, String descText, String chipText, int chipAccent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(roundBox(pal.inputBg, pal.inputBorder, 12));
        row.setPadding(dp(11), dp(9), dp(11), dp(9));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(titleText);
        t.setTextColor(pal.textPrimary);
        t.setTextSize(12.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        textCol.addView(t);

        TextView d = new TextView(this);
        d.setText(descText);
        d.setTextColor(pal.textSecondary);
        d.setTextSize(11f);
        d.setLineSpacing(dp(1.2f), 1.05f);
        justify(d);
        textCol.addView(d);
        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView chip = new TextView(this);
        chip.setText(chipText);
        chip.setTextColor(Color.WHITE);
        chip.setTextSize(9.5f);
        chip.setTypeface(Typeface.DEFAULT_BOLD);
        chip.setBackground(roundBox(chipAccent, 0, 8));
        chip.setPadding(dp(7), dp(3), dp(7), dp(3));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.leftMargin = dp(8);
        row.addView(chip, cLp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(7);
        parent.addView(row, lp);
    }

    private void dataFlowRow(LinearLayout parent, String modeTitle, String flowDesc, boolean active, int accent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(roundBox(pal.inputBg, active ? accent : pal.inputBorder, 12));
        row.setPadding(dp(11), dp(9), dp(11), dp(9));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = new TextView(this);
        t.setText(modeTitle);
        t.setTextColor(pal.textPrimary);
        t.setTextSize(12.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        hdr.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (active) {
            TextView b = new TextView(this);
            b.setText("ACTIVE");
            b.setTextColor(Color.WHITE);
            b.setTextSize(9.5f);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setBackground(roundBox(accent, 0, 8));
            b.setPadding(dp(7), dp(2), dp(7), dp(2));
            hdr.addView(b);
        }
        row.addView(hdr);

        TextView d = new TextView(this);
        d.setText(flowDesc);
        d.setTextColor(pal.textSecondary);
        d.setTextSize(11f);
        d.setLineSpacing(dp(1.2f), 1.05f);
        justify(d);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.topMargin = dp(3);
        row.addView(d, dLp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(7);
        parent.addView(row, lp);
    }

    private void actionListRow(LinearLayout parent, String titleText, String descText, int titleColor, Runnable onTap) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(roundBox(pal.inputBg, pal.inputBorder, 12));
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        row.setOnClickListener(v -> onTap.run());

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(titleText);
        t.setTextColor(titleColor);
        t.setTextSize(13f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        textCol.addView(t);

        TextView d = new TextView(this);
        d.setText(descText);
        d.setTextColor(pal.textSecondary);
        d.setTextSize(11f);
        justify(d);
        textCol.addView(d);
        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView chev = new TextView(this);
        chev.setText("▸");
        chev.setTextColor(pal.textSecondary);
        chev.setTextSize(14f);
        LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chLp.leftMargin = dp(8);
        row.addView(chev, chLp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(7);
        parent.addView(row, lp);
    }

    private void refreshLanguageTrustStrip() {
        if (langTrustWrap == null || tvLangTrustBadge == null || tvLangTrustTitle == null || tvLangTrustDetail == null) {
            return;
        }
        List<String> enabled = new ArrayList<>();
        for (AppPrefs.SourceLang sl : AppPrefs.SOURCE_LANGS) {
            if (Boolean.TRUE.equals(selectedSourceLangs.get(sl.code))) {
                enabled.add(sl.code);
            }
        }
        if (enabled.isEmpty()) enabled.add("ja");
        String tgt = (selectedTargetLang != null && !selectedTargetLang.isEmpty())
                ? selectedTargetLang
                : prefs.getTargetLang();

        LanguageSupportMatrix.TrustReport report =
                LanguageSupportMatrix.buildReport(selectedMode, enabled, tgt);
        int badgeColor;
        String badgeLabel;
        if (report.status == LanguageSupportMatrix.STATUS_WARN) {
            badgeColor = 0xFFDC2626;
            badgeLabel = "ACTION";
        } else if (report.status == LanguageSupportMatrix.STATUS_PARTIAL) {
            badgeColor = 0xFFD97706;
            badgeLabel = "NOTICE";
        } else {
            badgeColor = AppPrefs.MODE_OFFLINE.equals(selectedMode)
                    ? ACCENT_OFFLINE
                    : (AppPrefs.MODE_NOKEY.equals(selectedMode) ? ACCENT_NOKEY : ACCENT_VISION);
            badgeLabel = AppPrefs.MODE_OFFLINE.equals(selectedMode) ? "OFFLINE" : "PRIVACY";
        }
        langTrustWrap.setBackground(roundBox(pal.inputBg, badgeColor, 12));
        tvLangTrustBadge.setText(badgeLabel);
        tvLangTrustBadge.setTextColor(Color.WHITE);
        tvLangTrustBadge.setBackground(roundBox(badgeColor, 0, 6));
        tvLangTrustTitle.setText(report.headline);
        tvLangTrustDetail.setText(report.detail);
    }

    private void updateThemeTabsUi() {
        if (btnLightMode == null || btnDarkMode == null) return;
        boolean dark = pal.isNight;
        btnLightMode.setBackground(roundBox(!dark ? ACCENT_VISION : pal.buttonMutedBg, 0, 12));
        btnLightMode.setTextColor(!dark ? Color.WHITE : pal.buttonMutedText);
        btnDarkMode.setBackground(roundBox(dark ? ACCENT_OFFLINE : pal.buttonMutedBg, 0, 12));
        btnDarkMode.setTextColor(dark ? Color.WHITE : pal.buttonMutedText);
    }

    /** Applies clean inter-word paragraph justification (API 26+, matches minSdk 26). */
    private static void justify(TextView tv) {
        if (tv != null && Build.VERSION.SDK_INT >= 26) {
            tv.setJustificationMode(android.text.Layout.JUSTIFICATION_MODE_INTER_WORD);
            tv.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
        }
    }

    private void showInfoDialog(String title, String body) {
        AlertDialog dlg = new AlertDialog.Builder(this, pal.isNight ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle(title)
                .setMessage(body)
                .setPositiveButton("Close", null)
                .show();
        View msg = dlg.findViewById(android.R.id.message);
        if (msg instanceof TextView) justify((TextView) msg);
    }

    private String currentSelectedOfflineModelId() {
        int pos = spOfflineModel != null ? spOfflineModel.getSelectedItemPosition() : 0;
        if (pos < 0 || pos >= OFFLINE_MODEL_IDS.length) return AppPrefs.OFFLINE_HY_MT3_1_8B;
        return OFFLINE_MODEL_IDS[pos];
    }

    private void updateModeUi() {
        if (showingSettings || btnModeVision == null) return;
        boolean isVision = AppPrefs.MODE_VISION.equals(selectedMode);
        boolean isNoKey = AppPrefs.MODE_NOKEY.equals(selectedMode);
        boolean isOffline = AppPrefs.MODE_OFFLINE.equals(selectedMode);

        btnModeVision.setBackground(roundBox(isVision ? ACCENT_VISION : pal.buttonMutedBg, 0, 12));
        btnModeVision.setTextColor(isVision ? Color.WHITE : pal.buttonMutedText);

        btnModeNoKey.setBackground(roundBox(isNoKey ? ACCENT_NOKEY : pal.buttonMutedBg, 0, 12));
        btnModeNoKey.setTextColor(isNoKey ? Color.WHITE : pal.buttonMutedText);

        btnModeOffline.setBackground(roundBox(isOffline ? ACCENT_OFFLINE : pal.buttonMutedBg, 0, 12));
        btnModeOffline.setTextColor(isOffline ? Color.WHITE : pal.buttonMutedText);

        visionCard.setVisibility(isVision ? View.VISIBLE : View.GONE);
        nokeyCard.setVisibility(isNoKey ? View.VISIBLE : View.GONE);
        offlineCard.setVisibility(isOffline ? View.VISIBLE : View.GONE);
        refreshLanguageTrustStrip();
    }

    private void refreshOfflineStatus() {
        if (showingSettings || spOfflineModel == null || tvOfflineStatus == null) return;
        String modelId = currentSelectedOfflineModelId();
        boolean isMlKitOnly = AppPrefs.OFFLINE_MLKIT_FAST.equals(modelId);
        backendWrap.setVisibility(isMlKitOnly ? View.GONE : View.VISIBLE);

        if (isMlKitOnly) {
            tvOfflineStatus.setText("Uses lightweight ML Kit Translate packs (~30 MB each). Fast & offline, more literal than Qwen3.");
            tvOfflineStatus.setTextColor(pal.infoAccent);
            btnDownloadModel.setVisibility(View.GONE);
            btnDeleteModel.setVisibility(View.GONE);
            pbOffline.setVisibility(View.GONE);
        } else {
            OfflineModelManager.ModelSpec spec = OfflineModelManager.getSpec(modelId);
            boolean ready = OfflineModelManager.isDownloaded(this, modelId);
            if (!isDownloadingModel) {
                btnDownloadModel.setVisibility(View.VISIBLE);
                pbOffline.setVisibility(View.GONE);
                if (ready) {
                    tvOfflineStatus.setText("Ready offline ✓ — " + spec.displayName + " (" + spec.sizeLabel() + ", SHA-256 verified)");
                    tvOfflineStatus.setTextColor(pal.okText);
                    btnDownloadModel.setText("Downloaded (" + spec.sizeLabel() + ")");
                    btnDownloadModel.setEnabled(false);
                    btnDeleteModel.setVisibility(View.VISIBLE);
                } else {
                    File part = OfflineModelManager.getPartFile(this, spec);
                    long partialMb = part.exists() ? Math.round(part.length() / (1024.0 * 1024.0)) : 0;
                    tvOfflineStatus.setText(partialMb > 0
                            ? "Paused at " + partialMb + " MB / " + spec.sizeLabel() + " — tap Resume to finish."
                            : "Not downloaded yet (" + spec.sizeLabel() + " one-time download, resumable, no login).");
                    tvOfflineStatus.setTextColor(pal.infoAccent);
                    btnDownloadModel.setText(partialMb > 0 ? "Resume Download (" + spec.sizeLabel() + ")" : "Download Model (" + spec.sizeLabel() + ")");
                    btnDownloadModel.setEnabled(true);
                    btnDeleteModel.setVisibility(partialMb > 0 ? View.VISIBLE : View.GONE);
                }
            }
        }

        bgExec.execute(() -> {
            Set<String> codes = MlKitTranslator.getDownloadedCodes();
            List<String> sorted = new ArrayList<>(codes);
            Collections.sort(sorted);
            final String text = sorted.isEmpty()
                    ? "Installed ML Kit packs: none (optional ~30 MB/lang)"
                    : "Installed ML Kit packs: " + String.join(", ", sorted).toUpperCase(Locale.US);
            runOnUiThread(() -> {
                if (tvMlKitPacks != null) tvMlKitPacks.setText(text);
            });
        });
    }

    private void onDownloadOrCancelModel() {
        if (isDownloadingModel) {
            downloadCancel.set(true);
            btnDownloadModel.setText("Pausing...");
            btnDownloadModel.setEnabled(false);
            return;
        }
        String modelId = currentSelectedOfflineModelId();
        OfflineModelManager.ModelSpec spec = OfflineModelManager.getSpec(modelId);
        if (spec == null) return;

        isDownloadingModel = true;
        downloadCancel.set(false);
        lastProgressPermille = 0;
        lastProgressText = "Connecting to Hugging Face...";
        spOfflineModel.setEnabled(false);
        pbOffline.setVisibility(View.VISIBLE);
        pbOffline.setProgress(0);
        btnDownloadModel.setText("Pause / Cancel Download");
        btnDownloadModel.setEnabled(true);
        btnDeleteModel.setVisibility(View.GONE);
        tvOfflineStatus.setText(lastProgressText);
        tvOfflineStatus.setTextColor(pal.infoAccent);

        new Thread(() -> OfflineModelManager.download(getApplicationContext(), spec, downloadCancel,
                new OfflineModelManager.DownloadListener() {
                    @Override
                    public void onProgress(long downloadedBytes, long totalBytes, String status) {
                        int permille = totalBytes > 0 ? (int) Math.min(1000L, (downloadedBytes * 1000L) / totalBytes) : 0;
                        String mbDone = String.format(Locale.US, "%.1f", downloadedBytes / (1024.0 * 1024.0));
                        String mbTot = String.format(Locale.US, "%.0f", totalBytes / (1024.0 * 1024.0));
                        String msg = status + " " + mbDone + " / " + mbTot + " MB (" + (permille / 10) + "%)";
                        lastProgressPermille = permille;
                        lastProgressText = msg;
                        runOnUiThread(() -> {
                            pbOffline.setProgress(permille);
                            tvOfflineStatus.setText(msg);
                        });
                    }

                    @Override
                    public void onSuccess(File modelFile) {
                        final String backendPref = prefs.getOfflineBackend();
                        runOnUiThread(() -> {
                            isDownloadingModel = false;
                            spOfflineModel.setEnabled(true);
                            refreshOfflineStatus();
                            tvOfflineStatus.setText("Verified! Pre-compiling cache for faster first page...");
                            Toast.makeText(MainActivity.this, "Offline model verified — building fast cache...", Toast.LENGTH_LONG).show();
                        });
                        LocalLlmTranslator.precompileOnceAsync(getApplicationContext(), modelId, backendPref,
                                msg -> runOnUiThread(() -> {
                                    if (tvOfflineStatus != null) tvOfflineStatus.setText(msg);
                                }));
                    }

                    @Override
                    public void onError(String message) {
                        runOnUiThread(() -> {
                            isDownloadingModel = false;
                            spOfflineModel.setEnabled(true);
                            refreshOfflineStatus();
                            tvOfflineStatus.setText(message);
                            tvOfflineStatus.setTextColor(pal.statusAccent);
                        });
                    }
                }), "ModelDownloader").start();
    }

    private void downloadMlKitFallbackPacks() {
        saveValues();
        String tgtLang = prefs.getTargetLang();
        if (!MlKitTranslator.isSupported(tgtLang)) {
            Toast.makeText(this, "ML Kit offline packs do not support " + tgtLang + " — use Qwen3 Offline AI or Vision AI.", Toast.LENGTH_LONG).show();
            return;
        }
        btnDownloadMlKit.setEnabled(false);
        btnDownloadMlKit.setText("Downloading packs...");
        List<String> srcLangs = prefs.getEnabledSourceLangs();
        new Thread(() -> {
            try {
                MlKitTranslator.downloadPacks(srcLangs, tgtLang, msg ->
                        runOnUiThread(() -> tvMlKitPacks.setText(msg)));
                runOnUiThread(() -> {
                    btnDownloadMlKit.setEnabled(true);
                    btnDownloadMlKit.setText("Download ML Kit Fallback Packs");
                    refreshOfflineStatus();
                    Toast.makeText(MainActivity.this, "ML Kit offline packs ready!", Toast.LENGTH_SHORT).show();
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    btnDownloadMlKit.setEnabled(true);
                    btnDownloadMlKit.setText("Download ML Kit Fallback Packs");
                    tvMlKitPacks.setText("Pack download failed: " + t.getMessage());
                });
            }
        }, "MlKitDownloader").start();
    }

    private void runOfflineSelfTest() {
        saveValues();
        String modelId = currentSelectedOfflineModelId();
        String backendPref = prefs.getOfflineBackend();
        String tgtLang = prefs.getTargetLang();
        boolean llmReady = !AppPrefs.OFFLINE_MLKIT_FAST.equals(modelId)
                && OfflineModelManager.isDownloaded(getApplicationContext(), modelId);
        tvOfflineStatus.setText(llmReady
                ? "Running offline AI self-test (" + modelId + ")..."
                : "Qwen3 not downloaded — testing ML Kit fallback...");
        tvOfflineStatus.setTextColor(pal.infoAccent);

        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            LocalLlmTranslator tester = null;
            MlKitTranslator mlTester = new MlKitTranslator();
            try {
                List<String> enabled = prefs.getEnabledSourceLangs();
                boolean useEnglishSample = (enabled.contains("en") && !enabled.contains("ja") && !"English".equalsIgnoreCase(tgtLang))
                        || ("Japanese".equalsIgnoreCase(tgtLang) && enabled.contains("en"));
                String sampleText = useEnglishSample
                        ? "What are you doing? Let's run right now!"
                        : "大丈夫？今すぐ行こう！";
                String sampleLang = useEnglishSample ? "en" : "ja";
                List<MangaBlock> sample = Collections.singletonList(
                        new MangaBlock(100, 100, 220, 400, sampleText, "", sampleLang, "bubble", 0, 0));
                if (llmReady) {
                    tester = new LocalLlmTranslator(getApplicationContext());
                    LocalLlmTranslator.TranslationResult res = tester.translateBlocks(
                            sample, modelId, backendPref, tgtLang, mlTester,
                            msg -> runOnUiThread(() -> tvOfflineStatus.setText(msg)));
                    long ms = System.currentTimeMillis() - t0;
                    String out = res.blocks.get(0).text;
                    if (OfflineTextParser.isEffectivelyUnchanged(sampleText, out)
                            || OfflineTextParser.isWrongTargetScript(out, tgtLang)) {
                        throw new IllegalStateException("Returned same-language/wrong-script output for "
                                + sampleLang.toUpperCase(Locale.US) + " → " + tgtLang + ": " + out);
                    }
                    runOnUiThread(() -> {
                        tvOfflineStatus.setText("OK [" + res.label + ", " + String.format(Locale.US, "%.1fs", ms / 1000f) + "]: " + out);
                        tvOfflineStatus.setTextColor(pal.okText);
                    });
                } else {
                    List<MangaBlock> res = mlTester.translateBlocks(sample, tgtLang);
                    long ms = System.currentTimeMillis() - t0;
                    String out = res.get(0).text;
                    if (OfflineTextParser.isEffectivelyUnchanged(sampleText, out)
                            || OfflineTextParser.isWrongTargetScript(out, tgtLang)) {
                        throw new IllegalStateException("ML Kit returned same-language/wrong-script output for "
                                + sampleLang.toUpperCase(Locale.US) + " → " + tgtLang + ": " + out);
                    }
                    runOnUiThread(() -> {
                        tvOfflineStatus.setText("OK [ML Kit fallback, " + ms + "ms]: " + out);
                        tvOfflineStatus.setTextColor(pal.okText);
                    });
                }
            } catch (Throwable t) {
                String msg = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                String details = "Model: " + modelId
                        + "\nQwen3 downloaded: " + (llmReady ? "Yes" : "No")
                        + "\nBackend setting: " + backendPref
                        + "\nTarget language: " + tgtLang
                        + "\nAndroid API: " + Build.VERSION.SDK_INT
                        + "\n\nError:\n" + msg;
                runOnUiThread(() -> {
                    tvOfflineStatus.setText("Test failed: " + msg);
                    tvOfflineStatus.setTextColor(pal.statusAccent);
                    showInfoDialog("Offline Self-Test Failed", details);
                });
            } finally {
                if (tester != null) tester.shutdown();
                mlTester.close();
            }
        }, "OfflineSelfTest").start();
    }

    private Button makeMiniChip(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(pal.buttonMutedText);
        b.setTextSize(11.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(roundBox(pal.buttonMutedBg, pal.cardBorder, 10));
        b.setPadding(dp(8), 0, dp(8), 0);
        return b;
    }

    private CheckBox makeCheck(String text) {
        CheckBox cb = new CheckBox(this);
        cb.setText(text);
        cb.setTextColor(pal.textPrimary);
        cb.setTextSize(12.5f);
        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{}
        };
        int[] colors = new int[]{ACCENT_VISION, pal.checkboxTint};
        cb.setButtonTintList(new ColorStateList(states, colors));
        return cb;
    }

    private ArrayAdapter<String> makeAdapter(String[] items) {
        ArrayAdapter<String> ad = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
            @Override
            public View getView(int pos, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(pos, convertView, parent);
                tv.setTextColor(pal.textPrimary);
                tv.setPadding(dp(10), 0, dp(10), 0);
                return tv;
            }
            @Override
            public View getDropDownView(int pos, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getDropDownView(pos, convertView, parent);
                tv.setBackgroundColor(pal.dropdownBg);
                tv.setTextColor(pal.textPrimary);
                tv.setPadding(dp(14), dp(12), dp(14), dp(12));
                return tv;
            }
        };
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return ad;
    }

    private SeekBar sliderRow(LinearLayout parent, String titleText, TextView valOut, int max, int initial) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.topMargin = dp(6);

        TextView t = new TextView(this);
        t.setText(titleText);
        t.setTextColor(pal.textSecondary);
        t.setTextSize(12f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        valOut.setTextColor(pal.textPrimary);
        valOut.setTextSize(12f);
        valOut.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(valOut);
        parent.addView(row, rLp);

        SeekBar sb = new SeekBar(this);
        sb.setMax(max);
        sb.setProgress(initial);
        sb.setProgressTintList(ColorStateList.valueOf(ACCENT_VISION));
        sb.setThumbTintList(ColorStateList.valueOf(ACCENT_VISION));
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.bottomMargin = dp(2);
        parent.addView(sb, sbLp);
        return sb;
    }

    private void updateSelectedLangsSummary() {
        if (tvSelectedLangsSummary == null) return;
        List<String> labels = new ArrayList<>();
        for (AppPrefs.SourceLang sl : AppPrefs.SOURCE_LANGS) {
            if (Boolean.TRUE.equals(selectedSourceLangs.get(sl.code))) {
                labels.add(sl.label);
            }
        }
        if (labels.isEmpty()) {
            tvSelectedLangsSummary.setText("Active (1): Japanese");
            refreshLanguageTrustStrip();
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Active (").append(labels.size()).append("): ");
        int shown = Math.min(5, labels.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) sb.append(", ");
            sb.append(labels.get(i));
        }
        if (labels.size() > shown) {
            sb.append(" +").append(labels.size() - shown).append(" more");
        }
        tvSelectedLangsSummary.setText(sb.toString());
        refreshLanguageTrustStrip();
    }

    private LinearLayout addColorPickerSection(LinearLayout parent, String titleText, TextView hexOut, boolean isTextColor) {
        LinearLayout hdr = new LinearLayout(this);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        TextView lbl = new TextView(this);
        lbl.setText(titleText);
        lbl.setTextColor(pal.textSecondary);
        lbl.setTextSize(12.5f);
        lbl.setTypeface(Typeface.DEFAULT_BOLD);
        hdr.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        hexOut.setText("Auto");
        hexOut.setTextColor(pal.textSecondary);
        hexOut.setTextSize(11.5f);
        hexOut.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        hexOut.setPadding(dp(8), dp(3), dp(8), dp(3));
        hexOut.setBackground(roundBox(pal.inputBg, pal.inputBorder, 8));
        hexOut.setOnClickListener(v -> showHexColorDialog(isTextColor));
        hdr.addView(hexOut);

        LinearLayout.LayoutParams hdrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdrLp.topMargin = dp(10);
        hdrLp.bottomMargin = dp(6);
        parent.addView(hdr, hdrLp);

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), dp(2), dp(2), dp(2));
        hsv.addView(row, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams hsvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hsvLp.bottomMargin = dp(4);
        parent.addView(hsv, hsvLp);
        return row;
    }

    private void rebuildColorSwatches() {
        if (textSwatchRow != null && tvTextColorHex != null) {
            populateSwatchRow(textSwatchRow, TEXT_COLOR_SWATCHES, customTextColor, tvTextColorHex, true);
        }
        if (boxSwatchRow != null && tvBoxColorHex != null) {
            populateSwatchRow(boxSwatchRow, BOX_COLOR_SWATCHES, customBoxColor, tvBoxColorHex, false);
        }
    }

    private void populateSwatchRow(LinearLayout row, int[] swatches, int selected, TextView hexOut, boolean isTextColor) {
        row.removeAllViews();
        boolean isCustomHex = selected != 0;
        if (isCustomHex) {
            hexOut.setText(BubbleStyle.formatColorHex(selected));
            hexOut.setTextColor(ACCENT_VISION);
            hexOut.setBackground(roundBox(pal.inputBg, ACCENT_VISION, 8));
        } else {
            hexOut.setText("Auto");
            hexOut.setTextColor(pal.textSecondary);
            hexOut.setBackground(roundBox(pal.inputBg, pal.inputBorder, 8));
        }

        Button autoBtn = makeMiniChip("Auto");
        autoBtn.setBackground(roundBox(selected == 0 ? pal.inputBg : pal.buttonMutedBg,
                selected == 0 ? ACCENT_VISION : pal.cardBorder, 10));
        autoBtn.setTextColor(selected == 0 ? ACCENT_VISION : pal.buttonMutedText);
        LinearLayout.LayoutParams autoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        autoLp.rightMargin = dp(8);
        autoBtn.setOnClickListener(v -> {
            if (isTextColor) customTextColor = 0;
            else customBoxColor = 0;
            rebuildColorSwatches();
            refreshStylePreview();
            saveSettingsValues();
        });
        row.addView(autoBtn, autoLp);

        for (int colorVal : swatches) {
            boolean active = selected != 0 && ((selected & 0x00FFFFFF) == (colorVal & 0x00FFFFFF));
            View dot = new View(this);
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(colorVal);
            gd.setStroke(active ? dp(3) : Math.max(1, dp(1)), active ? ACCENT_VISION : pal.cardBorder);
            dot.setBackground(gd);
            dot.setContentDescription((isTextColor ? "Text color " : "Box color ")
                    + BubbleStyle.formatColorHex(colorVal));
            dot.setOnClickListener(v -> {
                if (isTextColor) customTextColor = colorVal;
                else customBoxColor = colorVal;
                rebuildColorSwatches();
                refreshStylePreview();
                saveSettingsValues();
            });
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(30), dp(30));
            dotLp.rightMargin = dp(8);
            row.addView(dot, dotLp);
        }

        Button hexBtn = makeMiniChip("Hex…");
        hexBtn.setTextColor(ACCENT_VISION);
        hexBtn.setOnClickListener(v -> showHexColorDialog(isTextColor));
        row.addView(hexBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));
    }

    private void showHexColorDialog(boolean isTextColor) {
        int current = isTextColor ? customTextColor : customBoxColor;
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(20), dp(12), dp(20), dp(4));

        TextView note = new TextView(this);
        note.setText("Enter a 3- or 6-digit hex color (for example #FFE066 or #111319). Leave blank to use Auto contrast.");
        note.setTextColor(pal.textSecondary);
        note.setTextSize(12.5f);
        justify(note);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nLp.bottomMargin = dp(10);
        wrap.addView(note, nLp);

        EditText etHex = new EditText(this);
        etHex.setText(current == 0 ? "" : BubbleStyle.formatColorHex(current));
        etHex.setHint("#RRGGBB");
        etHex.setHintTextColor(pal.textSecondary);
        etHex.setTextColor(pal.textPrimary);
        etHex.setSingleLine(true);
        etHex.setTypeface(Typeface.MONOSPACE);
        etHex.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        etHex.setBackground(roundBox(pal.inputBg, pal.inputBorder, 10));
        etHex.setPadding(dp(12), dp(10), dp(12), dp(10));
        wrap.addView(etHex, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = new AlertDialog.Builder(this, pal.isNight
                ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle(isTextColor ? "Custom Text Color" : "Custom Box Color")
                .setView(wrap)
                .setNeutralButton("Auto", (d, w) -> {
                    if (isTextColor) customTextColor = 0;
                    else customBoxColor = 0;
                    rebuildColorSwatches();
                    refreshStylePreview();
                    saveSettingsValues();
                })
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String raw = etHex.getText().toString().trim();
            Integer parsed = BubbleStyle.parseColorHex(raw);
            if (parsed == null) {
                etHex.setError("Use #RGB, #RRGGBB, or blank for Auto");
                return;
            }
            if (isTextColor) customTextColor = parsed;
            else customBoxColor = parsed;
            rebuildColorSwatches();
            refreshStylePreview();
            saveSettingsValues();
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void showSourceLangPickerDialog() {
        AppPrefs.SourceLang[] all = AppPrefs.SOURCE_LANGS;
        Map<String, Boolean> tempChecked = new LinkedHashMap<>();
        for (AppPrefs.SourceLang sl : all) {
            tempChecked.put(sl.code, Boolean.TRUE.equals(selectedSourceLangs.get(sl.code)));
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(4));

        EditText etSearch = new EditText(this);
        etSearch.setHint("Search 30 source languages (e.g. Hindi, ja)…");
        etSearch.setHintTextColor(pal.textSecondary);
        etSearch.setTextColor(pal.textPrimary);
        etSearch.setTextSize(13.5f);
        etSearch.setSingleLine(true);
        etSearch.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        etSearch.setBackground(roundBox(pal.inputBg, pal.inputBorder, 10));
        etSearch.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.bottomMargin = dp(8);
        root.addView(etSearch, sLp);

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.CENTER_VERTICAL);
        Button btnSelectAll = makeMiniChip("Select All (" + all.length + ")");
        btnSelectAll.setTextColor(ACCENT_VISION);
        LinearLayout.LayoutParams saLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        saLp.rightMargin = dp(6);
        actionRow.addView(btnSelectAll, saLp);

        Button btnResetJp = makeMiniChip("Reset → JP");
        LinearLayout.LayoutParams rjLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        rjLp.rightMargin = dp(6);
        actionRow.addView(btnResetJp, rjLp);

        TextView tvCount = new TextView(this);
        tvCount.setTextColor(pal.textSecondary);
        tvCount.setTextSize(11.5f);
        tvCount.setGravity(Gravity.END);
        actionRow.addView(tvCount, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arLp.bottomMargin = dp(8);
        root.addView(actionRow, arLp);

        ScrollView scroll = new ScrollView(this);
        int maxListH = Math.max(dp(220), Math.round(getResources().getDisplayMetrics().heightPixels * 0.42f));
        LinearLayout listWrap = new LinearLayout(this);
        listWrap.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listWrap, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxListH));

        final List<AppPrefs.SourceLang> shown = new ArrayList<>();
        final Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            String q = etSearch.getText().toString().trim().toLowerCase(Locale.US);
            shown.clear();
            listWrap.removeAllViews();
            int totalChecked = 0;
            for (AppPrefs.SourceLang sl : all) {
                if (Boolean.TRUE.equals(tempChecked.get(sl.code))) totalChecked++;
                if (q.isEmpty()
                        || sl.label.toLowerCase(Locale.US).contains(q)
                        || sl.code.toLowerCase(Locale.US).contains(q)
                        || LanguageSupportMatrix.shortName(sl.code).toLowerCase(Locale.US).contains(q)) {
                    shown.add(sl);
                }
            }
            btnSelectAll.setText(q.isEmpty()
                    ? "Select All (" + all.length + ")"
                    : "Select Shown (" + shown.size() + ")");
            tvCount.setText(totalChecked + "/" + all.length);

            if (shown.isEmpty()) {
                TextView empty = new TextView(this);
                empty.setText("No source languages match \"" + etSearch.getText().toString().trim() + "\".");
                empty.setTextColor(pal.textSecondary);
                empty.setTextSize(12.5f);
                empty.setPadding(dp(8), dp(16), dp(8), dp(16));
                listWrap.addView(empty);
                return;
            }
            for (AppPrefs.SourceLang sl : shown) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(2), dp(2), dp(6), dp(2));

                CheckBox cb = makeCheck(sl.label + "  (" + sl.code.toUpperCase(Locale.US) + ")");
                cb.setChecked(Boolean.TRUE.equals(tempChecked.get(sl.code)));
                cb.setOnCheckedChangeListener((buttonView, isChecked) -> {
                    tempChecked.put(sl.code, isChecked);
                    int cnt = 0;
                    for (AppPrefs.SourceLang item : all) {
                        if (Boolean.TRUE.equals(tempChecked.get(item.code))) cnt++;
                    }
                    tvCount.setText(cnt + "/" + all.length);
                });
                row.addView(cb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                boolean offlineOk = LanguageSupportMatrix.isOfflineOcrSupported(sl.code);
                TextView badge = new TextView(this);
                badge.setText(offlineOk ? "OFFLINE" : "VISION");
                badge.setTextColor(Color.WHITE);
                badge.setTextSize(9.5f);
                badge.setTypeface(Typeface.DEFAULT_BOLD);
                badge.setPadding(dp(6), dp(2), dp(6), dp(2));
                badge.setBackground(roundBox(offlineOk ? ACCENT_OFFLINE : ACCENT_VISION, 0, 6));
                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                bLp.leftMargin = dp(6);
                row.addView(badge, bLp);
                listWrap.addView(row);
            }
        };

        btnSelectAll.setOnClickListener(v -> {
            for (AppPrefs.SourceLang sl : shown) tempChecked.put(sl.code, true);
            renderRef[0].run();
        });
        btnResetJp.setOnClickListener(v -> {
            for (AppPrefs.SourceLang sl : all) tempChecked.put(sl.code, "ja".equals(sl.code));
            renderRef[0].run();
        });
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { renderRef[0].run(); }
        });
        renderRef[0].run();

        new AlertDialog.Builder(this, pal.isNight ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle("Source Languages (30)")
                .setView(root)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply", (dialog, which) -> {
                    boolean any = false;
                    for (AppPrefs.SourceLang sl : all) {
                        boolean chk = Boolean.TRUE.equals(tempChecked.get(sl.code));
                        selectedSourceLangs.put(sl.code, chk);
                        if (chk) any = true;
                    }
                    if (!any) {
                        selectedSourceLangs.put("ja", true);
                        Toast.makeText(this, "At least one language required — enabled Japanese.", Toast.LENGTH_SHORT).show();
                    }
                    updateSelectedLangsSummary();
                    saveValues();
                })
                .show();
    }

    private void showTargetLangPickerDialog() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(4));

        EditText etSearch = new EditText(this);
        etSearch.setHint("Search 52 target languages (e.g. Hindi, English)…");
        etSearch.setHintTextColor(pal.textSecondary);
        etSearch.setTextColor(pal.textPrimary);
        etSearch.setTextSize(13.5f);
        etSearch.setSingleLine(true);
        etSearch.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        etSearch.setBackground(roundBox(pal.inputBg, pal.inputBorder, 10));
        etSearch.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.bottomMargin = dp(6);
        root.addView(etSearch, sLp);

        TextView hint = new TextView(this);
        hint.setText("Tap a language to save it immediately. Badges show whether on-device ML Kit Translation is built in.");
        hint.setTextColor(pal.textSecondary);
        hint.setTextSize(11.5f);
        justify(hint);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = dp(8);
        root.addView(hint, hLp);

        ScrollView scroll = new ScrollView(this);
        int maxListH = Math.max(dp(240), Math.round(getResources().getDisplayMetrics().heightPixels * 0.46f));
        LinearLayout listWrap = new LinearLayout(this);
        listWrap.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listWrap, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxListH));

        AlertDialog dialog = new AlertDialog.Builder(this, pal.isNight
                ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle("Translate Into (52)")
                .setView(root)
                .setNegativeButton("Close", null)
                .create();

        final Runnable render[] = new Runnable[1];
        render[0] = () -> {
            String q = etSearch.getText().toString().trim().toLowerCase(Locale.US);
            listWrap.removeAllViews();
            int matches = 0;
            for (String lang : TARGET_LANGS) {
                if (!q.isEmpty() && !lang.toLowerCase(Locale.US).contains(q)) continue;
                matches++;
                boolean active = lang.equalsIgnoreCase(selectedTargetLang);
                boolean mlKitOk = LanguageSupportMatrix.isMlKitTranslateSupported(lang);

                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(11), dp(10), dp(11));
                row.setBackground(roundBox(active ? pal.inputBg : Color.TRANSPARENT,
                        active ? ACCENT_VISION : 0, 10));
                row.setOnClickListener(v -> {
                    selectedTargetLang = lang;
                    if (tvTargetValue != null) tvTargetValue.setText(lang);
                    refreshLanguageTrustStrip();
                    saveValues();
                    dialog.dismiss();
                });

                TextView name = new TextView(this);
                name.setText(active ? lang + "  ✓" : lang);
                name.setTextColor(active ? ACCENT_VISION : pal.textPrimary);
                name.setTextSize(13.5f);
                if (active) name.setTypeface(Typeface.DEFAULT_BOLD);
                row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView badge = new TextView(this);
                badge.setText(mlKitOk ? "ML Kit ✓" : "LLM/Cloud");
                badge.setTextColor(Color.WHITE);
                badge.setTextSize(9.5f);
                badge.setTypeface(Typeface.DEFAULT_BOLD);
                badge.setPadding(dp(6), dp(2), dp(6), dp(2));
                badge.setBackground(roundBox(mlKitOk ? ACCENT_OFFLINE : 0xFFD97706, 0, 6));
                row.addView(badge);

                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rLp.bottomMargin = dp(2);
                listWrap.addView(row, rLp);
            }
            if (matches == 0) {
                TextView empty = new TextView(this);
                empty.setText("No target languages match \"" + etSearch.getText().toString().trim() + "\".");
                empty.setTextColor(pal.textSecondary);
                empty.setTextSize(12.5f);
                empty.setPadding(dp(8), dp(16), dp(8), dp(16));
                listWrap.addView(empty);
            }
        };

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { render[0].run(); }
        });
        render[0].run();
        dialog.show();
    }

    private BubbleStyle currentBubbleStyle() {
        int boxPct = 75 + (sbBoxSize != null ? sbBoxSize.getProgress() : 25);
        int textPct = 70 + (sbTextSize != null ? sbTextSize.getProgress() : 30);
        int fam = spFontFamily != null ? Math.max(0, spFontFamily.getSelectedItemPosition()) : BubbleStyle.FONT_SANS;
        int sty = spTextStyle != null ? Math.max(0, spTextStyle.getSelectedItemPosition()) : BubbleStyle.STYLE_BOLD;
        int corner = spCornerStyle != null ? Math.max(0, spCornerStyle.getSelectedItemPosition()) : BubbleStyle.CORNER_AUTO;
        boolean matchOrig = cbMatchOrigSize == null || cbMatchOrigSize.isChecked();
        boolean allCaps = cbAllCaps != null && cbAllCaps.isChecked();
        boolean outline = cbTextOutline != null && cbTextOutline.isChecked();
        int align = spTextAlign != null ? Math.max(0, spTextAlign.getSelectedItemPosition()) : BubbleStyle.ALIGN_CENTER;
        int spacing = spLineSpacing != null ? Math.max(0, spLineSpacing.getSelectedItemPosition()) : BubbleStyle.SPACING_NORMAL;
        return new BubbleStyle(boxPct / 100f, textPct / 100f, fam, sty, corner, matchOrig,
                allCaps, outline, align, spacing, customTextColor, customBoxColor);
    }

    private void refreshStylePreview() {
        if (stylePreview == null || sbBoxSize == null || sbTextSize == null) return;
        int boxPct = 75 + sbBoxSize.getProgress();
        int textPct = 70 + sbTextSize.getProgress();
        if (tvBoxSizeVal != null) tvBoxSizeVal.setText(boxPct + "%");
        if (tvTextSizeVal != null) tvTextSizeVal.setText(textPct + "%");
        stylePreview.update(currentBubbleStyle(), cbDark != null && cbDark.isChecked(), pal);
    }

    private void loadSettingsValues() {
        bindingSettings = true;
        try {
            updateThemeTabsUi();
            BubbleStyle st = prefs.getBubbleStyle();
            customTextColor = st.textColor;
            customBoxColor = st.boxColor;
            if (sbBoxSize != null) sbBoxSize.setProgress(Math.max(0, Math.min(60, Math.round(st.boxScale * 100f) - 75)));
            if (sbTextSize != null) sbTextSize.setProgress(Math.max(0, Math.min(75, Math.round(st.textScale * 100f) - 70)));
            if (spFontFamily != null) spFontFamily.setSelection(st.fontFamily);
            if (spTextStyle != null) spTextStyle.setSelection(st.textStyle);
            if (spCornerStyle != null) spCornerStyle.setSelection(st.cornerStyle);
            if (spTextAlign != null) spTextAlign.setSelection(st.textAlign);
            if (spLineSpacing != null) spLineSpacing.setSelection(st.lineSpacingMode);
            if (cbAllCaps != null) cbAllCaps.setChecked(st.allCaps);
            if (cbTextOutline != null) cbTextOutline.setChecked(st.textOutline);
            if (cbMatchOrigSize != null) cbMatchOrigSize.setChecked(st.matchOrigSize);
            if (cbDark != null) cbDark.setChecked(prefs.isDarkBubbles());
            rebuildColorSwatches();
            refreshStylePreview();
        } finally {
            bindingSettings = false;
        }
    }

    private void saveSettingsValues() {
        if (stylePreview == null) return;
        prefs.saveBubbleStyle(currentBubbleStyle());
        if (cbDark != null) {
            prefs.setDarkBubbles(cbDark.isChecked());
        }
    }

    private void loadValues() {
        if (spProvider == null) return;
        bindingMain = true;
        try {
            selectedMode = prefs.getEngineMode();

            boolean openai = "openai".equals(prefs.getProvider());
            spProvider.setSelection(openai ? 1 : 0);
            baseUrlWrap.setVisibility(openai ? View.VISIBLE : View.GONE);
            etApiKey.setText(prefs.getApiKey());
            etModel.setText(prefs.getModel());
            etBaseUrl.setText(prefs.getBaseUrl());

            String offModel = prefs.getOfflineModel();
            int omIdx = 0;
            for (int i = 0; i < OFFLINE_MODEL_IDS.length; i++) {
                if (OFFLINE_MODEL_IDS[i].equals(offModel)) omIdx = i;
            }
            spOfflineModel.setSelection(omIdx);
            spOfflineBackend.setSelection(AppPrefs.BACKEND_CPU.equals(prefs.getOfflineBackend()) ? 1 : 0);
            if (cbInstantPreview != null) cbInstantPreview.setChecked(prefs.isInstantPreviewEnabled());

            String tgt = prefs.getTargetLang();
            selectedTargetLang = TARGET_LANGS[0];
            for (String candidate : TARGET_LANGS) {
                if (candidate.equalsIgnoreCase(tgt)) {
                    selectedTargetLang = candidate;
                    break;
                }
            }
            if (tvTargetValue != null) tvTargetValue.setText(selectedTargetLang);

            selectedSourceLangs.clear();
            selectedSourceLangs.putAll(prefs.getSourceLangStates());
            updateSelectedLangsSummary();
            cbAutoScroll.setChecked(prefs.isAutoScrollEnabled());

            int dim = prefs.getMaxDim();
            int qi = 1;
            for (int i = 0; i < QUALITY_VALS.length; i++) {
                if (QUALITY_VALS[i] == dim) qi = i;
            }
            spQuality.setSelection(qi);

            int settle = (int) prefs.getSettleDelayMs();
            int sti = 2; // Balanced (0.9s)
            for (int i = 0; i < SETTLE_VALS.length; i++) {
                if (SETTLE_VALS[i] == settle) sti = i;
            }
            spSettle.setSelection(sti);

            int sens = (int) Math.round(prefs.getScrollSensitivity());
            int sni = 1;
            for (int i = 0; i < SENS_VALS.length; i++) {
                if (SENS_VALS[i] == sens) sni = i;
            }
            spSens.setSelection(sni);
        } finally {
            bindingMain = false;
        }
    }

    private void saveValues() {
        if (showingSettings || spProvider == null) return;
        String provider = spProvider.getSelectedItemPosition() == 1 ? "openai" : "gemini";
        String offlineModel = currentSelectedOfflineModelId();
        String offlineBackend = spOfflineBackend.getSelectedItemPosition() == 1
                ? AppPrefs.BACKEND_CPU : AppPrefs.BACKEND_GPU_AUTO;
        String key = etApiKey.getText().toString().trim();
        String model = etModel.getText().toString().trim();
        String base = etBaseUrl.getText().toString().trim();
        String tgt = (selectedTargetLang != null && !selectedTargetLang.isEmpty())
                ? selectedTargetLang : TARGET_LANGS[0];
        int dim = QUALITY_VALS[Math.max(0, spQuality.getSelectedItemPosition())];
        int settle = SETTLE_VALS[Math.max(0, spSettle.getSelectedItemPosition())];
        int sens = SENS_VALS[Math.max(0, spSens.getSelectedItemPosition())];
        Map<String, Boolean> selected = new LinkedHashMap<>();
        boolean anyChecked = false;
        for (AppPrefs.SourceLang sl : AppPrefs.SOURCE_LANGS) {
            boolean checked = Boolean.TRUE.equals(selectedSourceLangs.get(sl.code));
            if (checked) anyChecked = true;
            selected.put(sl.code, checked);
        }
        if (!anyChecked) {
            selected.put("ja", true);
            selectedSourceLangs.put("ja", true);
            updateSelectedLangsSummary();
            Toast.makeText(this, "At least one language required — enabled Japanese.", Toast.LENGTH_SHORT).show();
        }
        prefs.saveConfig(selectedMode, offlineModel, offlineBackend,
                provider, key, model, base, tgt, selected, dim, prefs.isDarkBubbles(),
                cbAutoScroll.isChecked(), settle, sens);
        if (cbInstantPreview != null) {
            prefs.setInstantPreviewEnabled(cbInstantPreview.isChecked());
        }
    }

    private void updateStateUi() {
        if (showingSettings || tvPermOverlayBadge == null || tvPermNotifBadge == null) return;
        boolean hasOverlay = Settings.canDrawOverlays(this);
        tvPermOverlayBadge.setText(hasOverlay ? "GRANTED ✓" : "GRANT");
        tvPermOverlayBadge.setTextColor(hasOverlay ? pal.okText : pal.dangerText);
        tvPermOverlayBadge.setBackground(roundBox(hasOverlay ? (pal.isNight ? 0x2610B981 : 0x1E059669) : pal.dangerBg, 0, 8));

        boolean hasNotif = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        tvPermNotifBadge.setText(hasNotif ? "GRANTED ✓" : "ALLOW");
        tvPermNotifBadge.setTextColor(hasNotif ? pal.okText : pal.infoAccent);
        tvPermNotifBadge.setBackground(roundBox(hasNotif ? (pal.isNight ? 0x2610B981 : 0x1E059669) : pal.buttonMutedBg, 0, 8));

        boolean active = OverlayService.isRunning();
        btnStart.setText(active ? "Restart Overlay Capture" : "Start Floating Overlay");
        btnStop.setVisibility(active ? View.VISIBLE : View.GONE);
    }

    /** Google Play Prominent Disclosure before requesting MediaProjection screen capture. */
    private void startFlowWithDisclosure() {
        saveValues();
        if (AppPrefs.MODE_VISION.equals(selectedMode) && prefs.getApiKey().isEmpty()) {
            Toast.makeText(this, "Enter your Vision AI API key — or switch to Online Free / Offline AI.", Toast.LENGTH_LONG).show();
            return;
        }
        if (AppPrefs.MODE_OFFLINE.equals(selectedMode)) {
            String mid = prefs.getOfflineModel();
            boolean llmReady = !AppPrefs.OFFLINE_MLKIT_FAST.equals(mid) && OfflineModelManager.isDownloaded(this, mid);
            if (!llmReady) {
                Toast.makeText(this, "Tip: Download an Offline AI model or ML Kit fallback packs above for 100% offline use.", Toast.LENGTH_LONG).show();
            }
        }
        if (!Settings.canDrawOverlays(this)) {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
            startActivityForResult(i, REQ_OVERLAY);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
            return;
        }
        showCaptureDisclosure();
    }

    private void showCaptureDisclosure() {
        AlertDialog dlg = new AlertDialog.Builder(this, pal.isNight ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle("Screen Capture Disclosure")
                .setMessage("Manga Translate reads the visible screen temporarily in memory (RAM) only to detect comic text and overlay translations.\n\n"
                        + "• No screenshots or recordings are saved or sent to any developer server.\n"
                        + "• Protected (FLAG_SECURE) screens are skipped automatically.\n"
                        + "• Stop anytime from the notification bar or floating menu.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Continue", (d, w) -> requestScreenCapture())
                .show();
        View msg = dlg.findViewById(android.R.id.message);
        if (msg instanceof TextView) justify((TextView) msg);
    }

    private void requestScreenCapture() {
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        if (mpm != null) {
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        updateStateUi();
        if (requestCode == REQ_NOTIF) {
            // Proceed even if notification permission was declined (service still runs on Android 14/15).
            showCaptureDisclosure();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OVERLAY) {
            updateStateUi();
            if (Settings.canDrawOverlays(this)) startFlowWithDisclosure();
            return;
        }
        if (requestCode == REQ_CAPTURE) {
            if (resultCode == RESULT_OK && data != null) {
                Intent svc = new Intent(this, OverlayService.class)
                        .setAction(OverlayService.ACTION_START)
                        .putExtra(OverlayService.EXTRA_RESULT_CODE, resultCode)
                        .putExtra(OverlayService.EXTRA_RESULT_DATA, data);
                startForegroundService(svc);
                moveTaskToBack(true);
            } else {
                Toast.makeText(this, "Screen capture permission canceled.", Toast.LENGTH_SHORT).show();
            }
            updateStateUi();
        }
    }
}
