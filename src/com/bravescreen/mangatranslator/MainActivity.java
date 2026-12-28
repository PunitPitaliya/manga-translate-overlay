package com.bravescreen.mangatranslator;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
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
 * Clean dark setup UI supporting all 3 translation modes:
 * 1) Vision AI (API key — Gemini Native / OpenAI-Compatible)
 * 2) Online Free (No key — bundled on-device ML Kit OCR + free text batching)
 * 3) 100% Offline AI (No internet — bundled ML Kit OCR + Qwen3-1.7B / Qwen3.5-0.8B via LiteRT-LM,
 *    plus optional ~30 MB/lang ML Kit Translate packs as instant fallback)
 */
public final class MainActivity extends Activity {
    private static final int REQ_OVERLAY = 1001;
    private static final int REQ_CAPTURE = 1002;
    private static final int REQ_NOTIF = 1003;

    private static final String[] TARGET_LANGS = {
            "English", "Hindi", "Bengali", "Telugu", "Marathi", "Tamil",
            "Gujarati", "Kannada", "Malayalam", "Spanish", "French",
            "German", "Indonesian", "Portuguese", "Russian", "Arabic", "Thai", "Vietnamese"
    };
    private static final String[] QUALITIES = {"1024px (Fast)", "1280px (Balanced)", "1600px (Sharp)"};
    private static final int[] QUALITY_VALS = {1024, 1280, 1600};
    private static final String[] SETTLE_LABELS = {"Fast (0.5s)", "Balanced (0.9s)", "Token-saver (1.5s)"};
    private static final int[] SETTLE_VALS = {500, 900, 1500};
    private static final String[] SENS_LABELS = {"Sensitive (small scroll)", "Balanced (normal)", "Page flip (large change)"};
    private static final int[] SENS_VALS = {8, 12, 22};

    private static final String[] OFFLINE_MODEL_LABELS = {
            "Qwen3 1.7B Natural (932 MB — Recommended)",
            "Qwen3 0.6B Fast (328 MB — Lower RAM)",
            "ML Kit Translate Only (~30 MB/lang — Instant)"
    };
    private static final String[] OFFLINE_MODEL_IDS = {
            AppPrefs.OFFLINE_QWEN3_1_7B,
            AppPrefs.OFFLINE_QWEN35_0_8B,
            AppPrefs.OFFLINE_MLKIT_FAST
    };
    private static final String[] OFFLINE_BACKEND_LABELS = {
            "Auto (GPU if supported → CPU fallback)",
            "CPU Only (4 threads)"
    };

    public static volatile boolean isVisible = false;

    private AppPrefs prefs;
    private String selectedMode = AppPrefs.MODE_VISION;
    private final ExecutorService bgExec = Executors.newSingleThreadExecutor();
    private final AtomicBoolean downloadCancel = new AtomicBoolean(false);
    private volatile boolean isDownloadingModel = false;

    // Mode pills & cards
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
    private TextView tvOfflineStatus;
    private ProgressBar pbOffline;
    private Button btnDownloadModel;
    private Button btnDeleteModel;
    private Button btnDownloadMlKit;
    private TextView tvMlKitPacks;

    // Shared fields
    private Spinner spTarget;
    private Spinner spQuality;
    private Spinner spSettle;
    private Spinner spSens;
    private final Map<String, CheckBox> langChecks = new LinkedHashMap<>();
    private CheckBox cbDark;
    private CheckBox cbAutoScroll;
    private TextView tvPermOverlay;
    private Button btnStart;
    private Button btnStop;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new AppPrefs(this);
        buildUi();
        loadValues();
        updateModeUi();
        refreshOfflineStatus();
        updateStateUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        isVisible = true;
        refreshOfflineStatus();
        updateStateUi();
    }

    @Override
    protected void onPause() {
        isVisible = false;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        downloadCancel.set(true);
        bgExec.shutdownNow();
        super.onDestroy();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable roundBox(int fill, int stroke, float radDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(dp(radDp));
        if (stroke != 0) gd.setStroke(dp(1), stroke);
        return gd;
    }

    private LinearLayout card(LinearLayout root) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(roundBox(0xFF181B25, 0x1AFFFFFF, 14));
        c.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        root.addView(c, lp);
        return c;
    }

    private TextView heading(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(15f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        parent.addView(tv, lp);
        return tv;
    }

    private TextView label(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(0xFF98A0B5);
        tv.setTextSize(12f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        lp.bottomMargin = dp(4);
        parent.addView(tv, lp);
        return tv;
    }

    private EditText input(LinearLayout parent, String hint, int inputType) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(0xFF667085);
        et.setTextColor(Color.WHITE);
        et.setTextSize(14f);
        et.setInputType(inputType);
        et.setSingleLine(true);
        et.setBackground(roundBox(0xFF10131B, 0x22FFFFFF, 10));
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        parent.addView(et, lp);
        return et;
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
        lp.topMargin = dp(8);
        parent.addView(b, lp);
        return b;
    }

    private Button modeTab(LinearLayout row, String title, boolean last) {
        Button b = new Button(this);
        b.setText(title);
        b.setAllCaps(false);
        b.setTextSize(12.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Color.WHITE);
        b.setPadding(dp(4), 0, dp(4), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        if (!last) lp.rightMargin = dp(6);
        row.addView(b, lp);
        return b;
    }

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF0F1117);
        sv.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(22), dp(16), dp(32));
        sv.addView(root);

        // Header
        TextView title = new TextView(this);
        title.setText("Manga Translate Overlay");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("3 modes: Vision AI • Online Free (No Key) • 100% Offline AI for Brave & any Android app.");
        sub.setTextColor(0xFF98A0B5);
        sub.setTextSize(13f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(4);
        subLp.bottomMargin = dp(14);
        root.addView(sub, subLp);

        // Card 0: 3-Way Translation Mode Selector
        LinearLayout modeCard = card(root);
        heading(modeCard, "Translation Mode");
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        btnModeVision = modeTab(modeRow, "Vision AI", false);
        btnModeNoKey = modeTab(modeRow, "Online Free", false);
        btnModeOffline = modeTab(modeRow, "Offline AI", true);
        modeCard.addView(modeRow);

        btnModeVision.setOnClickListener(v -> { selectedMode = AppPrefs.MODE_VISION; updateModeUi(); });
        btnModeNoKey.setOnClickListener(v -> { selectedMode = AppPrefs.MODE_NOKEY; updateModeUi(); });
        btnModeOffline.setOnClickListener(v -> { selectedMode = AppPrefs.MODE_OFFLINE; updateModeUi(); refreshOfflineStatus(); });

        // Card 1A: Vision AI
        LinearLayout aiCard = card(root);
        visionCard = aiCard;
        heading(aiCard, "Vision AI Engine (API Key)");
        label(aiCard, "Provider");
        spProvider = new Spinner(this);
        spProvider.setBackground(roundBox(0xFF10131B, 0x22FFFFFF, 10));
        spProvider.setAdapter(makeAdapter(new String[]{
                "Gemini Native (Recommended)",
                "OpenAI-Compatible (GPT-4o / OpenRouter / Groq)"
        }));
        aiCard.addView(spProvider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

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

        Button btnTest = button(aiCard, "Test API Connection", 0xFF25293A, Color.WHITE);
        btnTest.setOnClickListener(v -> {
            saveValues();
            tvStatus.setText("Testing API key...");
            Executors.newSingleThreadExecutor().execute(() -> {
                try {
                    String msg = VisionClient.testConnection(prefs);
                    runOnUiThread(() -> tvStatus.setText("OK: " + msg));
                } catch (Throwable t) {
                    runOnUiThread(() -> tvStatus.setText("Error: " + t.getMessage()));
                }
            });
        });

        tvStatus = new TextView(this);
        tvStatus.setText("Best accuracy for stylized vertical manga, furigana, SFX, and natural dialogue.");
        tvStatus.setTextColor(0xFFFFB19C);
        tvStatus.setTextSize(12f);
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
        heading(nkCard, "Online Free Mode (No API Key)");
        TextView nkDesc = new TextView(this);
        nkDesc.setText("• Runs bundled on-device ML Kit OCR (Japanese, Korean, Chinese Simplified/Traditional, and Latin comics).\n"
                + "• Sends ONLY extracted text (~1 KB per page) to a free HTTPS translator — zero API key or account needed.\n"
                + "• Note: Public endpoints may occasionally rate-limit. Thai and Russian OCR require Vision AI mode.");
        nkDesc.setTextColor(0xFFBAC2D4);
        nkDesc.setTextSize(12.5f);
        nkDesc.setLineSpacing(dp(2), 1.08f);
        nkCard.addView(nkDesc);

        // Card 1C: 100% Offline AI (LiteRT-LM ~464-932 MB + ML Kit Translate fallback)
        LinearLayout offCard = card(root);
        offlineCard = offCard;
        heading(offCard, "100% Offline Natural AI");

        TextView offIntro = new TextView(this);
        offIntro.setText("Zero API keys, zero internet after download, no Hugging Face login. Batches all bubbles on the page together so the local LLM produces natural, context-aware manga dialogue.");
        offIntro.setTextColor(0xFFBAC2D4);
        offIntro.setTextSize(12f);
        offIntro.setLineSpacing(dp(2), 1.05f);
        offCard.addView(offIntro);

        label(offCard, "Offline translation model");
        spOfflineModel = new Spinner(this);
        spOfflineModel.setBackground(roundBox(0xFF10131B, 0x22FFFFFF, 10));
        spOfflineModel.setAdapter(makeAdapter(OFFLINE_MODEL_LABELS));
        offCard.addView(spOfflineModel, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        LinearLayout backWrap = new LinearLayout(this);
        backWrap.setOrientation(LinearLayout.VERTICAL);
        label(backWrap, "Inference hardware");
        spOfflineBackend = new Spinner(this);
        spOfflineBackend.setBackground(roundBox(0xFF10131B, 0x22FFFFFF, 10));
        spOfflineBackend.setAdapter(makeAdapter(OFFLINE_BACKEND_LABELS));
        backWrap.addView(spOfflineBackend, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));
        offCard.addView(backWrap);
        backendWrap = backWrap;

        tvOfflineStatus = new TextView(this);
        tvOfflineStatus.setText("Checking local models...");
        tvOfflineStatus.setTextColor(0xFFC7D2FE);
        tvOfflineStatus.setTextSize(12f);
        LinearLayout.LayoutParams osLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        osLp.topMargin = dp(8);
        offCard.addView(tvOfflineStatus, osLp);

        pbOffline = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pbOffline.setMax(1000);
        pbOffline.setVisibility(View.GONE);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        pbLp.topMargin = dp(6);
        offCard.addView(pbOffline, pbLp);

        btnDownloadModel = button(offCard, "Download Offline Model", 0xFF6366F1, Color.WHITE);
        btnDownloadModel.setOnClickListener(v -> onDownloadOrCancelModel());

        btnDeleteModel = button(offCard, "Delete Downloaded Model", 0xFF322327, 0xFFFFB19C);
        btnDeleteModel.setVisibility(View.GONE);
        btnDeleteModel.setOnClickListener(v -> {
            String modelId = currentSelectedOfflineModelId();
            OfflineModelManager.deleteModel(this, modelId);
            refreshOfflineStatus();
            Toast.makeText(this, "Model deleted", Toast.LENGTH_SHORT).show();
        });

        label(offCard, "Fast offline fallback packs (~30 MB/language — optional)");
        tvMlKitPacks = new TextView(this);
        tvMlKitPacks.setText("Installed packs: checking...");
        tvMlKitPacks.setTextColor(0xFF98A0B5);
        tvMlKitPacks.setTextSize(11.5f);
        offCard.addView(tvMlKitPacks);

        btnDownloadMlKit = button(offCard, "Download ML Kit Fallback Packs", 0xFF25293A, Color.WHITE);
        btnDownloadMlKit.setOnClickListener(v -> downloadMlKitFallbackPacks());

        spOfflineModel.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                refreshOfflineStatus();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        // Card 2: Languages & Style
        LinearLayout langCard = card(root);
        heading(langCard, "Manga & Comic Source Languages");

        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams presetRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        presetRowLp.bottomMargin = dp(6);

        Button btnEastAsian = makeMiniChip("East Asian (JP/KR/ZH)", 0xFF25293A);
        btnEastAsian.setOnClickListener(v -> {
            for (AppPrefs.SourceLang sl : AppPrefs.SOURCE_LANGS) {
                CheckBox cb = langChecks.get(sl.code);
                if (cb != null) cb.setChecked(sl.defaultEnabled);
            }
        });
        Button btnAllLangs = makeMiniChip("Select All (12)", 0xFF25293A);
        btnAllLangs.setOnClickListener(v -> {
            for (CheckBox cb : langChecks.values()) cb.setChecked(true);
        });
        LinearLayout.LayoutParams chipLp1 = new LinearLayout.LayoutParams(0, dp(34), 1.3f);
        chipLp1.rightMargin = dp(6);
        presets.addView(btnEastAsian, chipLp1);
        presets.addView(btnAllLangs, new LinearLayout.LayoutParams(0, dp(34), 1f));
        langCard.addView(presets, presetRowLp);

        langChecks.clear();
        AppPrefs.SourceLang[] allLangs = AppPrefs.SOURCE_LANGS;
        for (int r = 0; r < allLangs.length; r += 3) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            for (int c = 0; c < 3 && (r + c) < allLangs.length; c++) {
                AppPrefs.SourceLang sl = allLangs[r + c];
                CheckBox cb = makeCheck(sl.label);
                cb.setTextSize(11.5f);
                langChecks.put(sl.code, cb);
                row.addView(cb, new LinearLayout.LayoutParams(0, dp(40), 1f));
            }
            langCard.addView(row);
        }

        label(langCard, "Translate into");
        spTarget = new Spinner(this);
        spTarget.setBackground(roundBox(0xFF10131B, 0x22FFFFFF, 10));
        spTarget.setAdapter(makeAdapter(TARGET_LANGS));
        langCard.addView(spTarget, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        label(langCard, "Capture sharpness (lower = faster)");
        spQuality = new Spinner(this);
        spQuality.setBackground(roundBox(0xFF10131B, 0x22FFFFFF, 10));
        spQuality.setAdapter(makeAdapter(QUALITIES));
        langCard.addView(spQuality, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        cbDark = makeCheck("Dark speech bubbles (better for AMOLED / night reading)");
        LinearLayout.LayoutParams darkLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        darkLp.topMargin = dp(8);
        langCard.addView(cbDark, darkLp);

        // Card 3: Auto-Translate on Scroll
        LinearLayout autoCard = card(root);
        heading(autoCard, "Auto-Translate While Scrolling");
        cbAutoScroll = makeCheck("Enable auto-scroll (touches pass through bubbles)");
        autoCard.addView(cbAutoScroll);

        label(autoCard, "Wait after you stop scrolling before translating");
        spSettle = new Spinner(this);
        spSettle.setBackground(roundBox(0xFF10131B, 0x22FFFFFF, 10));
        spSettle.setAdapter(makeAdapter(SETTLE_LABELS));
        autoCard.addView(spSettle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        label(autoCard, "Scroll detection sensitivity");
        spSens = new Spinner(this);
        spSens.setBackground(roundBox(0xFF10131B, 0x22FFFFFF, 10));
        spSens.setAdapter(makeAdapter(SENS_LABELS));
        autoCard.addView(spSens, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        TextView autoHint = new TextView(this);
        autoHint.setText("Only translates once scrolling stops. Caches the past 20 pages in RAM for instant scroll-back across all 3 modes.");
        autoHint.setTextColor(0xFF8C94AA);
        autoHint.setTextSize(11.5f);
        LinearLayout.LayoutParams ahLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ahLp.topMargin = dp(6);
        autoCard.addView(autoHint, ahLp);

        // Card 4: Permissions & Launch
        LinearLayout runCard = card(root);
        heading(runCard, "Overlay Permissions & Start");
        tvPermOverlay = new TextView(this);
        tvPermOverlay.setTextSize(13f);
        runCard.addView(tvPermOverlay);

        Button btnSave = button(runCard, "Save Settings", 0xFF25293A, Color.WHITE);
        btnSave.setOnClickListener(v -> {
            saveValues();
            Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show();
        });

        btnStart = button(runCard, "Start Floating Overlay", 0xFFFB542B, Color.WHITE);
        btnStart.setOnClickListener(v -> startFlow());

        btnStop = button(runCard, "Stop Overlay", 0xFF322327, 0xFFFFB19C);
        btnStop.setOnClickListener(v -> {
            stopService(new Intent(this, OverlayService.class));
            updateStateUi();
        });

        TextView tip = new TextView(this);
        tip.setText("Tip: Green 文A = Always translating (swipe through bubbles freely; tap bubble = translate now; long-press = Pause / Menu / Stop).");
        tip.setTextColor(0xFF8C94AA);
        tip.setTextSize(12f);
        LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tipLp.topMargin = dp(10);
        runCard.addView(tip, tipLp);

        setContentView(sv);
    }

    private String currentSelectedOfflineModelId() {
        int pos = spOfflineModel != null ? spOfflineModel.getSelectedItemPosition() : 0;
        if (pos < 0 || pos >= OFFLINE_MODEL_IDS.length) return AppPrefs.OFFLINE_QWEN3_1_7B;
        return OFFLINE_MODEL_IDS[pos];
    }

    private void updateModeUi() {
        boolean isVision = AppPrefs.MODE_VISION.equals(selectedMode);
        boolean isNoKey = AppPrefs.MODE_NOKEY.equals(selectedMode);
        boolean isOffline = AppPrefs.MODE_OFFLINE.equals(selectedMode);

        btnModeVision.setBackground(roundBox(isVision ? 0xFFFB542B : 0xFF25293A, 0, 10));
        btnModeNoKey.setBackground(roundBox(isNoKey ? 0xFF0E9F6E : 0xFF25293A, 0, 10));
        btnModeOffline.setBackground(roundBox(isOffline ? 0xFF6366F1 : 0xFF25293A, 0, 10));

        visionCard.setVisibility(isVision ? View.VISIBLE : View.GONE);
        nokeyCard.setVisibility(isNoKey ? View.VISIBLE : View.GONE);
        offlineCard.setVisibility(isOffline ? View.VISIBLE : View.GONE);
    }

    private void refreshOfflineStatus() {
        if (spOfflineModel == null || tvOfflineStatus == null) return;
        String modelId = currentSelectedOfflineModelId();
        boolean isMlKitOnly = AppPrefs.OFFLINE_MLKIT_FAST.equals(modelId);
        backendWrap.setVisibility(isMlKitOnly ? View.GONE : View.VISIBLE);

        if (isMlKitOnly) {
            tvOfflineStatus.setText("Uses lightweight ML Kit Translate packs (~30 MB each). Fast & offline, more literal than Qwen3.");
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
                    tvOfflineStatus.setTextColor(0xFF7EE2B8);
                    btnDownloadModel.setText("Downloaded (" + spec.sizeLabel() + ")");
                    btnDownloadModel.setEnabled(false);
                    btnDeleteModel.setVisibility(View.VISIBLE);
                } else {
                    File part = OfflineModelManager.getPartFile(this, spec);
                    long partialMb = part.exists() ? Math.round(part.length() / (1024.0 * 1024.0)) : 0;
                    tvOfflineStatus.setText(partialMb > 0
                            ? "Paused at " + partialMb + " MB / " + spec.sizeLabel() + " — tap Resume to finish."
                            : "Not downloaded yet (" + spec.sizeLabel() + " one-time download, resumable, no login).");
                    tvOfflineStatus.setTextColor(0xFFC7D2FE);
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
        spOfflineModel.setEnabled(false);
        pbOffline.setVisibility(View.VISIBLE);
        pbOffline.setProgress(0);
        btnDownloadModel.setText("Pause / Cancel Download");
        btnDownloadModel.setEnabled(true);
        btnDeleteModel.setVisibility(View.GONE);
        tvOfflineStatus.setText("Connecting to Hugging Face...");
        tvOfflineStatus.setTextColor(0xFFC7D2FE);

        new Thread(() -> OfflineModelManager.download(getApplicationContext(), spec, downloadCancel,
                new OfflineModelManager.DownloadListener() {
                    @Override
                    public void onProgress(long downloadedBytes, long totalBytes, String status) {
                        int permille = totalBytes > 0 ? (int) Math.min(1000L, (downloadedBytes * 1000L) / totalBytes) : 0;
                        String mbDone = String.format(Locale.US, "%.1f", downloadedBytes / (1024.0 * 1024.0));
                        String mbTot = String.format(Locale.US, "%.0f", totalBytes / (1024.0 * 1024.0));
                        runOnUiThread(() -> {
                            pbOffline.setProgress(permille);
                            tvOfflineStatus.setText(status + " " + mbDone + " / " + mbTot + " MB (" + (permille / 10) + "%)");
                        });
                    }

                    @Override
                    public void onSuccess(File modelFile) {
                        runOnUiThread(() -> {
                            isDownloadingModel = false;
                            spOfflineModel.setEnabled(true);
                            refreshOfflineStatus();
                            Toast.makeText(MainActivity.this, "Offline model verified & ready!", Toast.LENGTH_LONG).show();
                        });
                    }

                    @Override
                    public void onError(String message) {
                        runOnUiThread(() -> {
                            isDownloadingModel = false;
                            spOfflineModel.setEnabled(true);
                            refreshOfflineStatus();
                            tvOfflineStatus.setText(message);
                            tvOfflineStatus.setTextColor(0xFFFFB19C);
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

    private Button makeMiniChip(String text, int fill) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(11.5f);
        b.setBackground(roundBox(fill, 0x22FFFFFF, 8));
        b.setPadding(dp(8), 0, dp(8), 0);
        return b;
    }

    private CheckBox makeCheck(String text) {
        CheckBox cb = new CheckBox(this);
        cb.setText(text);
        cb.setTextColor(Color.WHITE);
        cb.setTextSize(12.5f);
        return cb;
    }

    private ArrayAdapter<String> makeAdapter(String[] items) {
        ArrayAdapter<String> ad = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
            @Override
            public View getView(int pos, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(pos, convertView, parent);
                tv.setTextColor(Color.WHITE);
                tv.setPadding(dp(10), 0, dp(10), 0);
                return tv;
            }
            @Override
            public View getDropDownView(int pos, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getDropDownView(pos, convertView, parent);
                tv.setBackgroundColor(0xFF181B25);
                tv.setTextColor(Color.WHITE);
                tv.setPadding(dp(14), dp(12), dp(14), dp(12));
                return tv;
            }
        };
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return ad;
    }

    private void loadValues() {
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

        Map<String, Boolean> states = prefs.getSourceLangStates();
        for (Map.Entry<String, CheckBox> entry : langChecks.entrySet()) {
            entry.getValue().setChecked(Boolean.TRUE.equals(states.get(entry.getKey())));
        }
        cbDark.setChecked(prefs.isDarkBubbles());
        cbAutoScroll.setChecked(prefs.isAutoScrollEnabled());

        String tgt = prefs.getTargetLang();
        for (int i = 0; i < TARGET_LANGS.length; i++) {
            if (TARGET_LANGS[i].equalsIgnoreCase(tgt)) {
                spTarget.setSelection(i);
                break;
            }
        }
        int dim = prefs.getMaxDim();
        int qi = 1;
        for (int i = 0; i < QUALITY_VALS.length; i++) {
            if (QUALITY_VALS[i] == dim) qi = i;
        }
        spQuality.setSelection(qi);

        int settle = (int) prefs.getSettleDelayMs();
        int sti = 1;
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
    }

    private void saveValues() {
        String provider = spProvider.getSelectedItemPosition() == 1 ? "openai" : "gemini";
        String offlineModel = currentSelectedOfflineModelId();
        String offlineBackend = spOfflineBackend.getSelectedItemPosition() == 1
                ? AppPrefs.BACKEND_CPU : AppPrefs.BACKEND_GPU_AUTO;
        String key = etApiKey.getText().toString().trim();
        String model = etModel.getText().toString().trim();
        String base = etBaseUrl.getText().toString().trim();
        String tgt = TARGET_LANGS[Math.max(0, spTarget.getSelectedItemPosition())];
        int dim = QUALITY_VALS[Math.max(0, spQuality.getSelectedItemPosition())];
        int settle = SETTLE_VALS[Math.max(0, spSettle.getSelectedItemPosition())];
        int sens = SENS_VALS[Math.max(0, spSens.getSelectedItemPosition())];
        Map<String, Boolean> selected = new LinkedHashMap<>();
        boolean anyChecked = false;
        for (Map.Entry<String, CheckBox> entry : langChecks.entrySet()) {
            boolean checked = entry.getValue().isChecked();
            if (checked) anyChecked = true;
            selected.put(entry.getKey(), checked);
        }
        if (!anyChecked) {
            selected.put("ja", true);
            CheckBox jaCb = langChecks.get("ja");
            if (jaCb != null) jaCb.setChecked(true);
            Toast.makeText(this, "At least one language required — enabled Japanese.", Toast.LENGTH_SHORT).show();
        }
        prefs.saveConfig(selectedMode, offlineModel, offlineBackend,
                provider, key, model, base, tgt, selected, dim, cbDark.isChecked(),
                cbAutoScroll.isChecked(), settle, sens);
    }

    private void updateStateUi() {
        boolean hasOverlay = Settings.canDrawOverlays(this);
        tvPermOverlay.setText(hasOverlay
                ? "Display over other apps: GRANTED"
                : "Display over other apps: REQUIRED (tap Start to grant)");
        tvPermOverlay.setTextColor(hasOverlay ? 0xFF7EE2B8 : 0xFFFFB19C);

        boolean active = OverlayService.isRunning();
        btnStart.setText(active ? "Restart Overlay Capture" : "Start Floating Overlay");
        btnStop.setVisibility(active ? View.VISIBLE : View.GONE);
    }

    private void startFlow() {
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
        requestScreenCapture();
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
        if (requestCode == REQ_NOTIF) {
            requestScreenCapture();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OVERLAY) {
            updateStateUi();
            if (Settings.canDrawOverlays(this)) startFlow();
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
