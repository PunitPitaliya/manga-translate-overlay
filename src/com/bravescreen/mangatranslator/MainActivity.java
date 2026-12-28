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
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * Clean, zero-dependency dark setup UI for configuring Vision AI, manga/comic languages
 * (JP, KR, Chinese Simplified & Traditional, FR, ES, IT, PT, TH, ID, VI, RU),
 * Android 14 permissions, and launching the floating overlay.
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

    public static volatile boolean isVisible = false;

    private AppPrefs prefs;
    private Spinner spProvider;
    private EditText etApiKey;
    private EditText etModel;
    private EditText etBaseUrl;
    private View baseUrlWrap;
    private Spinner spTarget;
    private Spinner spQuality;
    private Spinner spSettle;
    private Spinner spSens;
    private final Map<String, CheckBox> langChecks = new LinkedHashMap<>();
    private CheckBox cbDark;
    private CheckBox cbAutoScroll;
    private TextView tvStatus;
    private TextView tvPermOverlay;
    private Button btnStart;
    private Button btnStop;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new AppPrefs(this);
        buildUi();
        loadValues();
        updateStateUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        isVisible = true;
        updateStateUi();
    }

    @Override
    protected void onPause() {
        isVisible = false;
        super.onPause();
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
        sub.setText("Floating Vision AI translator for Brave, Mihon, Webtoon & any app on Android.");
        sub.setTextColor(0xFF98A0B5);
        sub.setTextSize(13f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(4);
        subLp.bottomMargin = dp(16);
        root.addView(sub, subLp);

        // Card 1: Vision AI
        LinearLayout aiCard = card(root);
        heading(aiCard, "Vision AI Engine");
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
        tvStatus.setText("Ready.");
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

        // 3 columns x 4 rows compact grid (fits cleanly on 360dp phones)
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

        label(langCard, "Capture sharpness (lower = faster & cheaper)");
        spQuality = new Spinner(this);
        spQuality.setBackground(roundBox(0xFF10131B, 0x22FFFFFF, 10));
        spQuality.setAdapter(makeAdapter(QUALITIES));
        langCard.addView(spQuality, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        cbDark = makeCheck("Dark speech bubbles (better for AMOLED / night reading)");
        LinearLayout.LayoutParams darkLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        darkLp.topMargin = dp(8);
        langCard.addView(cbDark, darkLp);

        // Card 2.5: Auto-Translate on Scroll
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
        autoHint.setText("Only translates once scrolling stops so you never waste Vision AI quota mid-scroll. Protected (black) frames are skipped automatically.");
        autoHint.setTextColor(0xFF8C94AA);
        autoHint.setTextSize(11.5f);
        LinearLayout.LayoutParams ahLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ahLp.topMargin = dp(6);
        autoCard.addView(autoHint, ahLp);

        // Card 3: Permissions & Launch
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
        tip.setText("Tip: Green 文A bubble = Auto-Scroll ON (swipe straight through bubbles to scroll Brave; tap bubble to pause/peek). Orange 文A bubble = Manual tap mode. Long-press bubble anytime for menu.");
        tip.setTextColor(0xFF8C94AA);
        tip.setTextSize(12f);
        LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tipLp.topMargin = dp(10);
        runCard.addView(tip, tipLp);

        setContentView(sv);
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
        boolean openai = "openai".equals(prefs.getProvider());
        spProvider.setSelection(openai ? 1 : 0);
        baseUrlWrap.setVisibility(openai ? View.VISIBLE : View.GONE);
        etApiKey.setText(prefs.getApiKey());
        etModel.setText(prefs.getModel());
        etBaseUrl.setText(prefs.getBaseUrl());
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
        prefs.saveConfig(provider, key, model, base, tgt, selected, dim, cbDark.isChecked(),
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
        if (prefs.getApiKey().isEmpty()) {
            Toast.makeText(this, "Enter your Vision AI API key first.", Toast.LENGTH_LONG).show();
            return;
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
            // Proceed to screen capture even if notification permission denied (service still runs on Android 14).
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
