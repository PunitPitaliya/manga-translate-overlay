package com.bravescreen.mangatranslator;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Android 14 (API 34) non-blocking foreground service:
 * - ALL ImageReader polling, Bitmap decoding, scaling, JPEG encoding, color sampling, and caching run
 *   off the UI thread on a dedicated HandlerThread("CaptureWorker") -> ZERO screen pausing or scroll jank!
 * - Uses ONE persistent full-bleed BubbleOverlayView (cutout=ALWAYS, fitInsets=0) toggled via GONE/VISIBLE
 * - No FAB hide/flash pause in Auto-Scroll mode -> silky continuous reading
 * - 20-page two-tier PageCache (exact SHA-256 + 24x40 vertical-shift-tolerant thumbnail match for instant scroll-back)
 * - Always translating until explicitly paused/stopped (retries automatically after 429/transient errors,
 *   never drops movement while an API request is in flight)
 */
public final class OverlayService extends Service {
    public static final String ACTION_START = "com.bravescreen.mangatranslator.START";
    public static final String ACTION_STOP = "com.bravescreen.mangatranslator.STOP";
    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_RESULT_DATA = "result_data";

    private static final String CHANNEL_ID = "manga_translate_overlay";
    private static final int NOTIF_ID = 4201;
    private static final int PAGE_CACHE_CAPACITY = 60;
    private static final long POLL_INTERVAL_MS = 380L;
    private static final long FAST_POLL_INTERVAL_MS = 200L;
    private static final long MIN_API_COOLDOWN_MS = 1400L;
    private static final long OFFLINE_COOLDOWN_MS = 300L;
    private static final long RATE_LIMIT_BACKOFF_MS = 6000L;
    private static final long TRANSIENT_BACKOFF_MS = 2500L;

    private static volatile boolean running = false;
    public static boolean isRunning() { return running; }

    private AppPrefs prefs;
    private WindowManager wm;
    private PowerManager powerManager;
    private Handler mainHandler;

    // Dedicated background thread for all ImageReader / Bitmap / JPEG / Cache work.
    private HandlerThread captureThread;
    private Handler captureHandler;
    // Dedicated HTTP thread so slow network calls never delay scroll detection.
    private ExecutorService apiExecutor;

    private MediaProjection mediaProjection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private int screenW;
    private int screenH;
    private int screenDpi;

    private FabView fabView;
    private WindowManager.LayoutParams fabParams;
    private BubbleOverlayView overlayView;
    private WindowManager.LayoutParams overlayParams;
    private LinearLayout quickMenu;

    // Cross-thread state flags
    private volatile boolean overlayVisible = false;
    private volatile boolean capturing = false;
    private volatile boolean offlineLlmBusy = false;
    private volatile boolean currentJobManual = false;
    private volatile boolean autoScrollActive = true;
    private volatile boolean awaitingPostOverlayRef = false;
    private volatile boolean pollingScheduled = false;
    private final AtomicInteger captureGen = new AtomicInteger(0);

    private ScrollDetector scrollDetector;
    private final PageCache<VisionClient.Result> pageCache = new PageCache<>(PAGE_CACHE_CAPACITY);
    private final TextTranslationCache textCache = new TextTranslationCache(TextTranslationCache.DEFAULT_CAPACITY);
    private OcrEngine ocrEngine;
    private MlKitTranslator mlKitTranslator;
    private LocalLlmTranslator localLlmTranslator;

    // Accessed only on captureHandler
    private byte[] lastCleanThumb = null;
    private byte[] prevPollThumb = null;
    private byte[] lastCleanScaledThumb = null;
    private Bitmap lastCleanScaled = null;
    private boolean awaitingCacheCheck = false;
    private volatile String lastErrorMsg = "";
    private volatile long lastErrorToastMs = 0L;

    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            pollingScheduled = false;
            if (!running || !autoScrollActive || imageReader == null) return;

            if (MainActivity.isVisible || (powerManager != null && !powerManager.isInteractive())) {
                // Re-queue current view once user returns from Settings or unlocks screen.
                awaitingCacheCheck = true;
                scrollDetector.forcePending(SystemClock.elapsedRealtime());
                scheduleNextPoll(900L);
                return;
            }
            if (awaitingPostOverlayRef) {
                scheduleNextPoll(activePollMs());
                return;
            }

            long now = SystemClock.elapsedRealtime();
            boolean isOverlayShowing = overlayVisible;
            boolean isBusy = capturing;
            double moveThresh = Math.max(4.0, prefs.getScrollSensitivity() * 0.45);

            // Fast 960-byte luminance sample only; caches one scaled Bitmap only when settled & overlay hidden
            // so dead-static screens never return null from acquireLatestImage() on capture.
            boolean allowStaticBitmapCache = !isOverlayShowing && !isBusy;
            byte[] thumb = sampleThumbFromLatestImage(allowStaticBitmapCache, moveThresh);

            double deltaFromPrev = (thumb != null && prevPollThumb != null)
                    ? ScrollDetector.meanAbsDiff(thumb, prevPollThumb)
                    : 0.0;
            boolean movedSignificantly = thumb != null && prevPollThumb != null && deltaFromPrev >= moveThresh;
            if (thumb != null && !ScrollDetector.isAllBlack(thumb)) {
                prevPollThumb = thumb;
            }

            // If user scrolled while an API request is in flight: cancel stale response & hide old bubbles immediately!
            // Never cancel manual taps or let bottom-screen loading toasts abort slow offline LLM initialization.
            if (isBusy) {
                if (!currentJobManual && thumb != null && lastCleanThumb != null) {
                    double cancelDiff = offlineLlmBusy
                            ? upperMeanAbsDiff(thumb, lastCleanThumb)
                            : ScrollDetector.meanAbsDiff(thumb, lastCleanThumb);
                    double cancelThresh = offlineLlmBusy ? Math.max(moveThresh * 1.5, 10.0) : moveThresh;
                    if (cancelDiff >= cancelThresh) {
                        captureGen.incrementAndGet();
                        capturing = false;
                        awaitingCacheCheck = true;
                        recycleCleanFrame();
                        scrollDetector.markMovedWhileBusy(thumb, now);
                        lastCleanThumb = thumb;
                        mainHandler.post(() -> {
                            if (fabView != null) fabView.setBusy(false);
                            hideOverlayFast();
                        });
                    }
                }
                scheduleNextPoll(activePollMs());
                return;
            }

            if (movedSignificantly) {
                awaitingCacheCheck = true;
                if (deltaFromPrev >= moveThresh * 2.0) {
                    recycleCleanFrame();
                }
            }

            // Fast scroll-back path: when user stops/settles on one of the last 20 cached pages,
            // restore translated bubbles immediately without waiting out the full settle delay or calling the API.
            byte[] candidateThumb = thumb != null ? thumb : lastCleanThumb;
            boolean steadyOrStatic = (thumb == null)
                    || (deltaFromPrev < moveThresh * 1.5);
            if (!isOverlayShowing && awaitingCacheCheck && steadyOrStatic
                    && candidateThumb != null && !ScrollDetector.isAllBlack(candidateThumb)) {
                String scopeKey = currentScopeKey();
                PageCache.Match<VisionClient.Result> instantHit =
                        pageCache.findByThumbShift(scopeKey, candidateThumb, PageCache.DEFAULT_SCROLLBACK_MAD);
                if (instantHit != null) {
                    awaitingCacheCheck = false;
                    recycleCleanFrame();
                    final int gen = captureGen.incrementAndGet();
                    final VisionClient.Result displayRes = shiftResult(instantHit.value, instantHit.yShiftNormalized());
                    final byte[] refThumb = candidateThumb;
                    final String meta = "Instant cache • " + displayRes.blocks.size() + " bubbles";
                    scrollDetector.markTranslatedReference(refThumb);
                    if (!displayRes.blocks.isEmpty()) {
                        mainHandler.post(() -> {
                            if (gen != captureGen.get()) return;
                            showOverlayResults(displayRes, meta, refThumb, true);
                        });
                    }
                    scheduleNextPoll(activePollMs());
                    return;
                }
            }

            ScrollDetector.Action action = scrollDetector.onFrame(thumb, now, isOverlayShowing, false);

            switch (action) {
                case HIDE_OVERLAY:
                    awaitingCacheCheck = true;
                    mainHandler.post(OverlayService.this::hideOverlayFast);
                    break;
                case TRIGGER_CAPTURE:
                    awaitingCacheCheck = false;
                    byte[] triggerThumb = thumb != null ? thumb : lastCleanThumb;
                    startAutoCaptureOnWorker(triggerThumb);
                    break;
                case SKIP_BLACK_FRAME:
                    awaitingCacheCheck = false;
                    recycleCleanFrame();
                    mainHandler.post(() -> {
                        hideOverlayFast();
                        Toast.makeText(OverlayService.this,
                                "Protected screen (black frame) — skipped API call.",
                                Toast.LENGTH_SHORT).show();
                    });
                    break;
                case NONE:
                default:
                    break;
            }

            scheduleNextPoll(activePollMs());
        }
    };

    private final Runnable capturePostOverlayRefRunnable = new Runnable() {
        @Override
        public void run() {
            awaitingPostOverlayRef = false;
            if (!running || !autoScrollActive || !overlayVisible) return;
            byte[] ref = sampleThumbFromLatestImage(false, 0.0);
            if (ref != null) {
                prevPollThumb = ref;
                scrollDetector.markTranslatedReference(ref);
            }
        }
    };

    private final MediaProjection.Callback projectionCallback = new MediaProjection.Callback() {
        @Override
        public void onStop() {
            mainHandler.post(() -> {
                Toast.makeText(OverlayService.this, "Screen capture stopped.", Toast.LENGTH_SHORT).show();
                stopSelf();
            });
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = new AppPrefs(this);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        mainHandler = new Handler(Looper.getMainLooper());

        captureThread = new HandlerThread("CaptureWorker", android.os.Process.THREAD_PRIORITY_BACKGROUND);
        captureThread.start();
        captureHandler = new Handler(captureThread.getLooper());
        apiExecutor = Executors.newSingleThreadExecutor();

        ocrEngine = new OcrEngine();
        mlKitTranslator = new MlKitTranslator();
        localLlmTranslator = new LocalLlmTranslator(this);

        initScrollDetector();
        createNotifChannel();
    }

    private long activePollMs() {
        return AppPrefs.MODE_VISION.equals(prefs.getEngineMode()) ? POLL_INTERVAL_MS : FAST_POLL_INTERVAL_MS;
    }

    private void initScrollDetector() {
        double changeThresh = prefs.getScrollSensitivity();
        double moveThresh = Math.max(4.0, changeThresh * 0.45);
        long cooldown = AppPrefs.MODE_OFFLINE.equals(prefs.getEngineMode()) ? OFFLINE_COOLDOWN_MS : MIN_API_COOLDOWN_MS;
        scrollDetector = new ScrollDetector(moveThresh, changeThresh, prefs.getSettleDelayMs(), cooldown);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        autoScrollActive = prefs.isAutoScrollEnabled();
        initScrollDetector();

        // CRITICAL Android 14 (API 34) order: call startForeground(mediaProjection) FIRST.
        Notification notif = buildNotification();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(NOTIF_ID, notif);
        }

        int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
        Intent resultData;
        if (Build.VERSION.SDK_INT >= 33) {
            resultData = intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent.class);
        } else {
            @SuppressWarnings("deprecation")
            Intent legacy = intent.getParcelableExtra(EXTRA_RESULT_DATA);
            resultData = legacy;
        }
        if (resultData == null) {
            stopSelf();
            return START_NOT_STICKY;
        }

        try {
            releaseProjection();
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            mediaProjection = mpm.getMediaProjection(resultCode, resultData);
            if (mediaProjection == null) {
                Toast.makeText(this, "Could not start screen capture.", Toast.LENGTH_LONG).show();
                stopSelf();
                return START_NOT_STICKY;
            }
            mediaProjection.registerCallback(projectionCallback, captureHandler);
            setupVirtualDisplay();
            mountPersistentViews();
            running = true;
            updateFabVisual();

            // Pre-warm offline LLM + Qwen3 system prompt KV cache in the background while user opens reader.
            if (AppPrefs.MODE_OFFLINE.equals(prefs.getEngineMode())) {
                String modelId = prefs.getOfflineModel();
                if (!AppPrefs.OFFLINE_MLKIT_FAST.equals(modelId) && OfflineModelManager.isDownloaded(this, modelId)) {
                    localLlmTranslator.prewarmAsync(modelId, prefs.getOfflineBackend(), prefs.getTargetLang(),
                            status -> mainHandler.post(() -> Toast.makeText(OverlayService.this, status, Toast.LENGTH_SHORT).show()));
                }
            }

            if (autoScrollActive) {
                scheduleNextPoll(250L);
                Toast.makeText(this, "Always translating ON — scroll smoothly!", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Manual mode — tap 文A bubble to translate", Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable t) {
            Toast.makeText(this, "Overlay error: " + t.getMessage(), Toast.LENGTH_LONG).show();
            stopSelf();
        }

        return START_NOT_STICKY;
    }

    private void scheduleNextPoll(long delayMs) {
        if (!running || !autoScrollActive || pollingScheduled || captureHandler == null) return;
        pollingScheduled = true;
        captureHandler.postDelayed(pollRunnable, delayMs);
    }

    private void stopPolling() {
        pollingScheduled = false;
        if (captureHandler != null) {
            captureHandler.removeCallbacks(pollRunnable);
            captureHandler.removeCallbacks(capturePostOverlayRefRunnable);
        }
        awaitingPostOverlayRef = false;
        awaitingCacheCheck = false;
        prevPollThumb = null;
        recycleCleanFrame();
    }

    private void setAutoScrollActive(boolean enabled, boolean announce) {
        autoScrollActive = enabled;
        prefs.setAutoScrollEnabled(enabled);
        captureHandler.post(() -> {
            prevPollThumb = null;
            awaitingCacheCheck = enabled;
            scrollDetector.reset();
        });
        updateOverlayTouchability();
        updateFabVisual();
        updateNotification();

        if (enabled) {
            scheduleNextPoll(250L);
            if (announce) Toast.makeText(this, "Auto-translate resumed", Toast.LENGTH_SHORT).show();
        } else {
            stopPolling();
            if (announce) Toast.makeText(this, "Auto-translate paused (manual tap mode)", Toast.LENGTH_SHORT).show();
        }
    }

    private void updateFabVisual() {
        if (fabView != null) {
            fabView.setAutoMode(autoScrollActive);
        }
    }

    private void updateNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && running) {
            nm.notify(NOTIF_ID, buildNotification());
        }
    }

    private void updateDisplayMetrics() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Rect bounds = wm.getMaximumWindowMetrics().getBounds();
            screenW = Math.max(1, bounds.width());
            screenH = Math.max(1, bounds.height());
        } else {
            @SuppressWarnings("deprecation")
            android.view.Display disp = wm.getDefaultDisplay();
            if (disp != null) {
                DisplayMetrics real = new DisplayMetrics();
                @SuppressWarnings("deprecation")
                Runnable r = () -> disp.getRealMetrics(real);
                r.run();
                screenW = Math.max(1, real.widthPixels);
                screenH = Math.max(1, real.heightPixels);
            } else {
                screenW = Math.max(1, dm.widthPixels);
                screenH = Math.max(1, dm.heightPixels);
            }
        }
        screenDpi = Math.max(160, dm.densityDpi);
    }

    private void setupVirtualDisplay() {
        updateDisplayMetrics();
        if (virtualDisplay != null) {
            virtualDisplay.release();
            virtualDisplay = null;
        }
        if (imageReader != null) {
            imageReader.close();
            imageReader = null;
        }
        // maxImages=3 prevents producer stall while worker reads latest frame.
        imageReader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 3);
        virtualDisplay = mediaProjection.createVirtualDisplay(
                "MangaTranslateCapture",
                screenW,
                screenH,
                screenDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.getSurface(),
                null,
                captureHandler
        );
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (mediaProjection != null) {
            hideOverlayFast();
            captureHandler.post(() -> {
                recycleCleanFrame();
                prevPollThumb = null;
                awaitingCacheCheck = true;
                scrollDetector.reset();
                setupVirtualDisplay();
                final int cw = screenW;
                final int ch = screenH;
                mainHandler.post(() -> {
                    if (overlayView != null) overlayView.setCaptureBounds(cw, ch);
                });
            });
            positionFab();
        }
    }

    /**
     * Mounts the persistent BubbleOverlayView FIRST (initially GONE) and FabView SECOND
     * so FabView always stays on top with zero removeView/addView relayout jank!
     */
    private void mountPersistentViews() {
        if (overlayView == null) {
            overlayView = new BubbleOverlayView(this, new BubbleOverlayView.Listener() {
                @Override public void onDismiss() { hideOverlayFast(); }
                @Override public void onRescan() { triggerManualTranslate(); }
                @Override public void onToggleTheme() {
                    prefs.setDarkBubbles(!prefs.isDarkBubbles());
                }
            });
            overlayView.setCaptureBounds(screenW, screenH);
            overlayView.setNightMode(prefs.isNightMode());
            overlayView.setStyle(prefs.getBubbleStyle());
            overlayView.setPassThrough(autoScrollActive);
            overlayView.setVisibility(View.GONE);

            int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            if (autoScrollActive) {
                flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            }
            overlayParams = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    flags,
                    PixelFormat.TRANSLUCENT
            );
            overlayParams.gravity = Gravity.TOP | Gravity.START;
            if (Build.VERSION.SDK_INT >= 30) {
                overlayParams.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
                overlayParams.setFitInsetsTypes(0);
            } else if (Build.VERSION.SDK_INT >= 28) {
                overlayParams.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
            wm.addView(overlayView, overlayParams);
        }

        if (fabView == null) {
            float d = getResources().getDisplayMetrics().density;
            int size = Math.round(52 * d);

            fabParams = new WindowManager.LayoutParams(
                    size,
                    size,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
            );
            fabParams.gravity = Gravity.TOP | Gravity.START;
            fabView = new FabView(this);
            fabView.setAutoMode(autoScrollActive);
            positionFab();
            bindFabGestures(d);
            wm.addView(fabView, fabParams);
        }
    }

    private void positionFab() {
        if (fabView == null || fabParams == null) return;
        updateDisplayMetrics();
        int size = fabParams.width;
        boolean left = "left".equals(prefs.getFabSide());
        fabParams.x = left ? 16 : Math.max(16, screenW - size - 16);
        fabParams.y = Math.max(80, Math.min(screenH - size - 120, Math.round((prefs.getFabYPct() / 100f) * screenH)));
        try {
            if (fabView.getParent() != null) wm.updateViewLayout(fabView, fabParams);
        } catch (Exception ignored) {}
    }

    private void bindFabGestures(float density) {
        final float touchSlop = 10 * density;
        fabView.setOnTouchListener(new View.OnTouchListener() {
            float downRawX, downRawY;
            int startX, startY;
            boolean moved;
            boolean longPressed;
            final Runnable longPressTask = () -> {
                if (!moved) {
                    longPressed = true;
                    showQuickMenu();
                }
            };

            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                switch (ev.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = ev.getRawX();
                        downRawY = ev.getRawY();
                        startX = fabParams.x;
                        startY = fabParams.y;
                        moved = false;
                        longPressed = false;
                        mainHandler.postDelayed(longPressTask, 480);
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        float dx = ev.getRawX() - downRawX;
                        float dy = ev.getRawY() - downRawY;
                        if (!moved && Math.hypot(dx, dy) > touchSlop) {
                            moved = true;
                            mainHandler.removeCallbacks(longPressTask);
                            dismissQuickMenu();
                        }
                        if (moved) {
                            fabParams.x = Math.max(0, Math.min(screenW - fabParams.width, Math.round(startX + dx)));
                            fabParams.y = Math.max(40, Math.min(screenH - fabParams.height - 60, Math.round(startY + dy)));
                            wm.updateViewLayout(fabView, fabParams);
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        mainHandler.removeCallbacks(longPressTask);
                        if (moved) {
                            String side = (fabParams.x + fabParams.width / 2 < screenW / 2) ? "left" : "right";
                            int yPct = Math.round((fabParams.y / (float) Math.max(1, screenH)) * 100f);
                            prefs.saveFabPos(side, yPct);
                            positionFab();
                        } else if (!longPressed && ev.getAction() == MotionEvent.ACTION_UP) {
                            dismissQuickMenu();
                            // Single tap never silently turns off always-on auto-translate — it forces an instant scan!
                            if (!autoScrollActive && overlayVisible) {
                                hideOverlayFast();
                            } else {
                                triggerManualTranslate();
                            }
                        }
                        return true;
                }
                return false;
            }
        });
    }

    private void showQuickMenu() {
        dismissQuickMenu();
        float d = getResources().getDisplayMetrics().density;
        ThemePalette pal = ThemePalette.of(prefs.isNightMode());
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setPadding(Math.round(8 * d), Math.round(8 * d), Math.round(8 * d), Math.round(8 * d));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(pal.quickMenuBg);
        bg.setCornerRadius(14 * d);
        bg.setStroke(Math.max(1, Math.round(d)), pal.quickMenuBorder);
        menu.setBackground(bg);

        addMenuBtn(menu, pal, autoScrollActive ? "Pause Auto-Translate" : "Resume Auto-Translate",
                () -> { dismissQuickMenu(); setAutoScrollActive(!autoScrollActive, true); });
        addMenuBtn(menu, pal, "Translate Now",
                () -> { dismissQuickMenu(); triggerManualTranslate(); });
        if (overlayVisible && overlayView != null) {
            addMenuBtn(menu, pal, overlayView.isShowingAllOriginal() ? "Show Translation" : "Show Original",
                    () -> { dismissQuickMenu(); overlayView.toggleAllOriginal(); });
            addMenuBtn(menu, pal, prefs.isDarkBubbles() ? "Light Bubbles" : "Dark Bubbles", () -> {
                dismissQuickMenu();
                boolean next = !prefs.isDarkBubbles();
                prefs.setDarkBubbles(next);
                if (overlayView != null) overlayView.setDarkBubbles(next);
            });
            addMenuBtn(menu, pal, "Clear Overlay", () -> { dismissQuickMenu(); hideOverlayFast(); });
        }
        addMenuBtn(menu, pal, prefs.isNightMode() ? "Switch to Light Mode" : "Switch to Night Mode", () -> {
            dismissQuickMenu();
            boolean nextNight = !prefs.isNightMode();
            prefs.setNightMode(nextNight);
            if (overlayView != null) overlayView.setNightMode(nextNight);
        });
        addMenuBtn(menu, pal, "Open Settings", () -> {
            dismissQuickMenu();
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        });
        addMenuBtn(menu, pal, "Stop Service", () -> { dismissQuickMenu(); stopSelf(); });
        addMenuBtn(menu, pal, "Close Menu", this::dismissQuickMenu);

        WindowManager.LayoutParams mp = new WindowManager.LayoutParams(
                Math.round(230 * d),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
        );
        mp.gravity = Gravity.TOP | Gravity.START;
        boolean left = "left".equals(prefs.getFabSide());
        mp.x = left ? Math.round(16 * d) : Math.max(16, screenW - Math.round(246 * d));
        mp.y = Math.max(80, Math.min(screenH - Math.round(410 * d), fabParams.y - Math.round(180 * d)));

        quickMenu = menu;
        wm.addView(quickMenu, mp);
    }

    private void addMenuBtn(LinearLayout parent, ThemePalette pal, String label, Runnable action) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(pal.textPrimary);
        tv.setTextSize(13.5f);
        int ph = Math.round(11 * getResources().getDisplayMetrics().density);
        tv.setPadding(ph, ph, ph, ph);
        tv.setOnClickListener(v -> action.run());
        parent.addView(tv);
    }

    private void dismissQuickMenu() {
        if (quickMenu != null) {
            try { wm.removeView(quickMenu); } catch (Exception ignored) {}
            quickMenu = null;
        }
    }

    private String currentScopeKey() {
        String mode = prefs.getEngineMode();
        String base = mode + "|" + String.join(",", prefs.getEnabledSourceLangs())
                + "|" + prefs.getTargetLang();
        if (AppPrefs.MODE_OFFLINE.equals(mode)) {
            return base + "|" + prefs.getOfflineModel() + "|" + prefs.getOfflineBackend();
        }
        if (AppPrefs.MODE_NOKEY.equals(mode)) {
            return base + "|gtx";
        }
        return base + "|" + prefs.getProvider() + "|" + prefs.getModel();
    }

    /**
     * Triggered on CaptureWorker thread when scroll settles.
     * ZERO UI thread blocking and NO FAB flash pause!
     */
    private void startAutoCaptureOnWorker(byte[] settledThumb) {
        if (capturing) return;
        capturing = true;
        currentJobManual = false;
        final int gen = captureGen.incrementAndGet();
        final String scopeKey = currentScopeKey();

        // 1) L2 instant perceptual scroll-back check (with vertical shift tolerance) BEFORE decoding any Bitmap!
        if (settledThumb != null) {
            PageCache.Match<VisionClient.Result> thumbHit =
                    pageCache.findByThumbShift(scopeKey, settledThumb, PageCache.DEFAULT_SCROLLBACK_MAD);
            if (thumbHit != null) {
                capturing = false;
                recycleCleanFrame();
                final VisionClient.Result displayRes = shiftResult(thumbHit.value, thumbHit.yShiftNormalized());
                final byte[] refThumb = settledThumb;
                mainHandler.post(() -> {
                    if (gen != captureGen.get()) return;
                    showOverlayResults(displayRes, "Instant cache • " + displayRes.blocks.size() + " bubbles", refThumb, true);
                });
                return;
            }
        }

        // 2) Hide overlay cleanly if somehow still visible (no-op usually) without flashing FAB.
        if (overlayVisible) {
            mainHandler.post(this::hideOverlayFast);
            captureHandler.postDelayed(() -> captureAndDispatch(gen, scopeKey, true, settledThumb), 90L);
        } else {
            captureAndDispatch(gen, scopeKey, true, settledThumb);
        }
    }

    private void triggerManualTranslate() {
        if (capturing) return;
        capturing = true;
        currentJobManual = true;
        final int gen = captureGen.incrementAndGet();
        final String scopeKey = currentScopeKey();

        hideOverlayFast();
        if (fabView != null) fabView.setVisibility(View.INVISIBLE);

        captureHandler.postDelayed(() -> {
            byte[] thumb = sampleThumbFromLatestImage(false, 0.0);
            captureAndDispatch(gen, scopeKey, false, thumb);
        }, 120L);
    }

    /**
     * Runs strictly on CaptureWorker background thread.
     * Decodes Bitmap, compresses JPEG off UI thread, checks exact SHA-256 cache, and dispatches Vision AI call.
     */
    private void captureAndDispatch(int gen, String scopeKey, boolean fromAutoScroll, byte[] cleanThumb) {
        if (gen != captureGen.get()) {
            capturing = false;
            mainHandler.post(() -> {
                if (fabView != null) {
                    fabView.setVisibility(View.VISIBLE);
                    fabView.setBusy(false);
                }
            });
            return;
        }

        Bitmap shot = grabAndScaleLatestFrame(fromAutoScroll ? 2 : 4);
        if (shot == null && fromAutoScroll && lastCleanScaled != null && !lastCleanScaled.isRecycled()) {
            shot = lastCleanScaled;
            lastCleanScaled = null;
            lastCleanScaledThumb = null;
        } else {
            recycleCleanFrame();
        }

        if (!fromAutoScroll) {
            mainHandler.post(() -> {
                if (fabView != null) fabView.setVisibility(View.VISIBLE);
            });
        }

        if (shot == null) {
            capturing = false;
            mainHandler.post(() -> {
                if (fabView != null) fabView.setBusy(false);
                if (!fromAutoScroll) {
                    Toast.makeText(this, "Could not capture frame. Try tapping again.", Toast.LENGTH_SHORT).show();
                }
            });
            if (fromAutoScroll) {
                scrollDetector.applyBackoff(SystemClock.elapsedRealtime(), 900L);
            }
            return;
        }

        // Check shifted thumbnail cache again if cleanThumb was freshly sampled.
        final byte[] thumbForCache = cleanThumb != null ? cleanThumb : lastCleanThumb;
        if (thumbForCache != null) {
            PageCache.Match<VisionClient.Result> thumbHit =
                    pageCache.findByThumbShift(scopeKey, thumbForCache, PageCache.DEFAULT_SCROLLBACK_MAD);
            if (thumbHit != null) {
                shot.recycle();
                capturing = false;
                final VisionClient.Result displayRes = shiftResult(thumbHit.value, thumbHit.yShiftNormalized());
                mainHandler.post(() -> {
                    if (gen != captureGen.get()) return;
                    if (fabView != null) fabView.setBusy(false);
                    showOverlayResults(displayRes, "Instant cache • " + displayRes.blocks.size() + " bubbles", thumbForCache, fromAutoScroll);
                });
                return;
            }
        }

        mainHandler.post(() -> {
            if (gen == captureGen.get() && fabView != null) fabView.setBusy(true);
        });

        final Bitmap finalShot = shot;
        apiExecutor.execute(() -> processBitmapOffUi(finalShot, gen, scopeKey, fromAutoScroll, thumbForCache));
    }

    /**
     * Ultra-fast 960-byte luminance sample from ImageReader on CaptureWorker thread.
     * Optionally caches one downscaled Bitmap ONLY when steady & overlay hidden so dead-static
     * screens still have a frame when capture fires.
     */
    private byte[] sampleThumbFromLatestImage(boolean allowStaticBitmapCache, double moveThresh) {
        if (imageReader == null) return null;
        Image img = null;
        try {
            img = imageReader.acquireLatestImage();
            if (img == null) return null;

            Image.Plane plane = img.getPlanes()[0];
            ByteBuffer buf = plane.getBuffer();
            buf.rewind();
            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();
            int imgW = img.getWidth();
            int imgH = img.getHeight();
            int cap = buf.capacity();

            byte[] thumb = new byte[ScrollDetector.THUMB_SIZE];
            int idx = 0;
            for (int ty = 0; ty < ScrollDetector.THUMB_H; ty++) {
                int y = Math.min(imgH - 1, (int) ((ty + 0.5f) * imgH / ScrollDetector.THUMB_H));
                int rowOff = y * rowStride;
                for (int tx = 0; tx < ScrollDetector.THUMB_W; tx++) {
                    int x = Math.min(imgW - 1, (int) ((tx + 0.5f) * imgW / ScrollDetector.THUMB_W));
                    int off = rowOff + x * pixelStride;
                    if (off + 2 >= cap) {
                        thumb[idx++] = 0;
                        continue;
                    }
                    int r = buf.get(off) & 0xFF;
                    int g = buf.get(off + 1) & 0xFF;
                    int b = buf.get(off + 2) & 0xFF;
                    thumb[idx++] = (byte) ((r * 77 + g * 150 + b * 29) >> 8);
                }
            }

            if (!overlayVisible && !ScrollDetector.isAllBlack(thumb)) {
                lastCleanThumb = thumb;
                if (allowStaticBitmapCache) {
                    boolean isSteady = prevPollThumb == null
                            || ScrollDetector.meanAbsDiff(thumb, prevPollThumb) < moveThresh * 1.8;
                    boolean needsRefresh = lastCleanScaled == null
                            || lastCleanScaled.isRecycled()
                            || lastCleanScaledThumb == null
                            || ScrollDetector.meanAbsDiff(thumb, lastCleanScaledThumb) >= 0.8;
                    if (isSteady && needsRefresh) {
                        Bitmap scaled = extractScaledBitmapFromImage(buf, pixelStride, rowStride, imgW, imgH);
                        if (scaled != null) {
                            recycleCleanFrame();
                            lastCleanScaled = scaled;
                            lastCleanScaledThumb = thumb;
                        }
                    }
                }
            }
            return thumb;
        } catch (Throwable t) {
            return null;
        } finally {
            if (img != null) img.close();
        }
    }

    /**
     * Captures and downscales latest frame strictly on CaptureWorker thread.
     * Also captures a fresh clean thumbnail so PageCache stores clean artwork (never polluted with overlay).
     */
    private Bitmap grabAndScaleLatestFrame(int maxAttempts) {
        if (imageReader == null) return null;
        Image img = null;
        try {
            for (int attempt = 0; attempt < maxAttempts; attempt++) {
                img = imageReader.acquireLatestImage();
                if (img != null) break;
                try { Thread.sleep(30); } catch (InterruptedException ignored) { break; }
            }
            if (img == null) return null;

            Image.Plane plane = img.getPlanes()[0];
            ByteBuffer buf = plane.getBuffer();
            buf.rewind();
            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();
            int imgW = img.getWidth();
            int imgH = img.getHeight();

            // Sample clean thumbnail directly from this exact frame before pixel copy.
            byte[] frameThumb = new byte[ScrollDetector.THUMB_SIZE];
            int cap = buf.capacity();
            int idx = 0;
            for (int ty = 0; ty < ScrollDetector.THUMB_H; ty++) {
                int y = Math.min(imgH - 1, (int) ((ty + 0.5f) * imgH / ScrollDetector.THUMB_H));
                int rowOff = y * rowStride;
                for (int tx = 0; tx < ScrollDetector.THUMB_W; tx++) {
                    int x = Math.min(imgW - 1, (int) ((tx + 0.5f) * imgW / ScrollDetector.THUMB_W));
                    int off = rowOff + x * pixelStride;
                    if (off + 2 >= cap) {
                        frameThumb[idx++] = 0;
                        continue;
                    }
                    int r = buf.get(off) & 0xFF;
                    int g = buf.get(off + 1) & 0xFF;
                    int b = buf.get(off + 2) & 0xFF;
                    frameThumb[idx++] = (byte) ((r * 77 + g * 150 + b * 29) >> 8);
                }
            }
            if (!ScrollDetector.isAllBlack(frameThumb)) {
                lastCleanThumb = frameThumb;
            }
            return extractScaledBitmapFromImage(buf, pixelStride, rowStride, imgW, imgH);
        } catch (Throwable t) {
            return null;
        } finally {
            if (img != null) img.close();
        }
    }

    private Bitmap extractScaledBitmapFromImage(ByteBuffer buf, int pixelStride, int rowStride, int imgW, int imgH) {
        buf.rewind();
        int rowPaddingBytes = Math.max(0, rowStride - pixelStride * imgW);
        Bitmap padded = Bitmap.createBitmap(
                imgW + rowPaddingBytes / pixelStride,
                imgH,
                Bitmap.Config.ARGB_8888
        );
        padded.copyPixelsFromBuffer(buf);

        Bitmap cropped;
        if (padded.getWidth() != imgW || padded.getHeight() != imgH) {
            cropped = Bitmap.createBitmap(padded, 0, 0, imgW, imgH);
            padded.recycle();
        } else {
            cropped = padded;
        }

        int maxDim = AppPrefs.MODE_VISION.equals(prefs.getEngineMode())
                ? prefs.getMaxDim()
                : Math.max(prefs.getMaxDim(), 1800);
        int longest = Math.max(cropped.getWidth(), cropped.getHeight());
        if (longest > maxDim) {
            float scale = maxDim / (float) longest;
            int tw = Math.max(1, Math.round(cropped.getWidth() * scale));
            int th = Math.max(1, Math.round(cropped.getHeight() * scale));
            Bitmap scaled = Bitmap.createScaledBitmap(cropped, tw, th, true);
            if (scaled != cropped) cropped.recycle();
            return scaled;
        }
        return cropped;
    }

    private void recycleCleanFrame() {
        if (lastCleanScaled != null) {
            if (!lastCleanScaled.isRecycled()) lastCleanScaled.recycle();
            lastCleanScaled = null;
        }
        lastCleanScaledThumb = null;
    }

    private void processBitmapOffUi(Bitmap bmp, int gen, String scopeKey, boolean fromAutoScroll, byte[] cleanThumb) {
        try {
            final String mode = prefs.getEngineMode();
            final boolean isVision = AppPrefs.MODE_VISION.equals(mode);

            // Only JPEG-encode when uploading to Vision AI; avoids ~100-250ms wasted CPU on every offline/free page!
            byte[] jpegBytes = null;
            String hashKey;
            if (isVision) {
                ByteArrayOutputStream baos = new ByteArrayOutputStream(256 * 1024);
                bmp.compress(Bitmap.CompressFormat.JPEG, 88, baos);
                jpegBytes = baos.toByteArray();
                hashKey = sha256Hex(jpegBytes);
            } else if (cleanThumb != null && cleanThumb.length > 0) {
                hashKey = sha256Hex(cleanThumb) + "_" + bmp.getWidth() + "x" + bmp.getHeight();
            } else {
                ByteArrayOutputStream baos = new ByteArrayOutputStream(128 * 1024);
                bmp.compress(Bitmap.CompressFormat.JPEG, 70, baos);
                hashKey = sha256Hex(baos.toByteArray());
            }

            if (gen != captureGen.get()) return;

            VisionClient.Result exactHit = pageCache.getByHash(scopeKey, hashKey);
            if (exactHit != null) {
                mainHandler.post(() -> {
                    if (gen != captureGen.get()) return;
                    capturing = false;
                    if (fabView != null) fabView.setBusy(false);
                    showOverlayResults(exactHit, "Instant cache • " + exactHit.blocks.size() + " bubbles", cleanThumb, fromAutoScroll);
                });
                return;
            }

            final String targetLang = prefs.getTargetLang();
            final List<String> srcLangs = prefs.getEnabledSourceLangs();
            final long startMs = System.currentTimeMillis();

            VisionClient.Result res;
            String engineLabel;
            boolean alreadyColored = false;

            if (AppPrefs.MODE_NOKEY.equals(mode)) {
                localLlmTranslator.unload();
                List<MangaBlock> ocrBlocks = ocrEngine.recognize(bmp, srcLangs);
                if (gen != captureGen.get()) return;
                List<MangaBlock> translated = FreeTextTranslator.translateBlocks(ocrBlocks, targetLang);
                long elapsed = System.currentTimeMillis() - startMs;
                res = new VisionClient.Result(translated, elapsed, 1, "online-free");
                engineLabel = "Online Free";
            } else if (AppPrefs.MODE_OFFLINE.equals(mode)) {
                String modelId = prefs.getOfflineModel();
                String backendPref = prefs.getOfflineBackend();
                List<MangaBlock> ocrBlocks = ocrEngine.recognize(bmp, srcLangs);
                if (gen != captureGen.get()) return;
                List<MangaBlock> coloredOcr = sampleColorsForBlocks(bmp, ocrBlocks);
                alreadyColored = true;

                boolean useLlm = !AppPrefs.OFFLINE_MLKIT_FAST.equals(modelId)
                        && OfflineModelManager.isDownloaded(this, modelId);
                String textScopeKey = mode + "|" + targetLang + "|" + (useLlm ? modelId : AppPrefs.OFFLINE_MLKIT_FAST);

                int totalOcr = coloredOcr.size();
                MangaBlock[] merged = new MangaBlock[totalOcr];
                List<MangaBlock> misses = new ArrayList<>();
                List<Integer> missIndices = new ArrayList<>();
                int cacheHits = 0;
                for (int i = 0; i < totalOcr; i++) {
                    MangaBlock b = coloredOcr.get(i);
                    String cached = textCache.get(textScopeKey, b.lang, b.orig);
                    if (cached != null && !cached.isEmpty()) {
                        merged[i] = new MangaBlock(
                                b.yMin, b.xMin, b.yMax, b.xMax,
                                b.orig, cached, b.lang, b.shape, b.bgColor, b.textColor);
                        cacheHits++;
                    } else {
                        misses.add(b);
                        missIndices.add(i);
                    }
                }

                if (totalOcr == 0) {
                    long elapsed = System.currentTimeMillis() - startMs;
                    res = new VisionClient.Result(new ArrayList<>(), elapsed, 0, useLlm ? modelId : "mlkit-fast");
                    engineLabel = useLlm ? "Offline AI" : "Offline ML Kit";
                } else if (misses.isEmpty()) {
                    List<MangaBlock> hitBlocks = new ArrayList<>(totalOcr);
                    for (MangaBlock m : merged) if (m != null) hitBlocks.add(m);
                    long elapsed = System.currentTimeMillis() - startMs;
                    res = new VisionClient.Result(hitBlocks, elapsed, 0, useLlm ? modelId : "mlkit-fast");
                    engineLabel = "Instant text cache (" + textCache.size() + " mem)";
                } else if (useLlm) {
                    // Stage 1 (Dual-Pass): preview ONLY uncached misses merged with instant cached hits.
                    // Never write Stage 1 previews or streaming partials into textCache.
                    final List<MangaBlock> previewBase = new ArrayList<>(misses);
                    if (prefs.isInstantPreviewEnabled()) {
                        try {
                            List<MangaBlock> fastMisses = mlKitTranslator.translateBlocks(misses, targetLang);
                            if (gen == captureGen.get() && fastMisses.size() == misses.size()) {
                                previewBase.clear();
                                previewBase.addAll(fastMisses);
                                List<MangaBlock> previewBlocks = new ArrayList<>(totalOcr);
                                for (MangaBlock m : merged) if (m != null) previewBlocks.add(m);
                                for (MangaBlock fb : fastMisses) if (fb != null) previewBlocks.add(fb);
                                long fastMs = System.currentTimeMillis() - startMs;
                                final VisionClient.Result previewRes = new VisionClient.Result(previewBlocks, fastMs, 0, "mlkit-preview");
                                final String previewMeta = "⚡ Instant " + fastMs + "ms"
                                        + (cacheHits > 0 ? " (" + cacheHits + " cached)" : "")
                                        + " • refining...";
                                mainHandler.post(() -> {
                                    if (gen == captureGen.get()) {
                                        showOverlayPreview(previewRes, previewMeta);
                                    }
                                });
                            }
                        } catch (Throwable ignored) {
                            // Missing ML Kit packs simply skips Stage 1 preview cleanly.
                        }
                    }

                    final String targetCode = FreeTranslateBatcher.targetLangCode(targetLang);
                    final int totalMisses = misses.size();
                    offlineLlmBusy = true;
                    LocalLlmTranslator.TranslationResult llmRes;
                    try {
                        llmRes = localLlmTranslator.translateBlocks(
                                misses, modelId, backendPref, targetLang, mlKitTranslator,
                                status -> mainHandler.post(() ->
                                        Toast.makeText(OverlayService.this, status, Toast.LENGTH_SHORT).show()),
                                (completedLines, completedCount, backendName) -> {
                                    if (gen != captureGen.get() || completedCount <= 0) return;
                                    List<MangaBlock> liveBlocks = new ArrayList<>(totalOcr);
                                    for (MangaBlock m : merged) if (m != null) liveBlocks.add(m);
                                    for (int k = 0; k < totalMisses; k++) {
                                        MangaBlock base = previewBase.get(k);
                                        String cand = (completedLines != null && k < completedLines.length) ? completedLines[k] : null;
                                        String normOrig = OfflineTextParser.normalizeOcrText(base.orig);
                                        boolean sameLang = base.lang != null && !base.lang.isEmpty()
                                                && !"auto".equals(base.lang) && base.lang.equalsIgnoreCase(targetCode);
                                        boolean badLive = cand == null || cand.trim().isEmpty()
                                                || (!sameLang && !OfflineTextParser.isShortAcronymOrNumber(normOrig)
                                                && (OfflineTextParser.isEffectivelyUnchanged(normOrig, cand)
                                                || OfflineTextParser.isWrongTargetScript(cand, targetLang)));
                                        if (!badLive) {
                                            liveBlocks.add(new MangaBlock(
                                                    base.yMin, base.xMin, base.yMax, base.xMax,
                                                    base.orig, cand.trim(), base.lang, base.shape, base.bgColor, base.textColor));
                                        } else if (base.text != null && !base.text.isEmpty() && !base.text.equals(base.orig)) {
                                            liveBlocks.add(base);
                                        }
                                    }
                                    if (!liveBlocks.isEmpty()) {
                                        long liveMs = System.currentTimeMillis() - startMs;
                                        final VisionClient.Result liveRes = new VisionClient.Result(liveBlocks, liveMs, 0, modelId);
                                        final String liveMeta = "✨ Streaming " + completedCount + "/" + totalMisses
                                                + " (" + backendName + ")";
                                        mainHandler.post(() -> {
                                            if (gen == captureGen.get()) {
                                                showOverlayPreview(liveRes, liveMeta);
                                            }
                                        });
                                    }
                                }
                        );
                    } finally {
                        offlineLlmBusy = false;
                    }
                    List<MangaBlock> finalBlocks = new ArrayList<>(totalOcr);
                    if (llmRes.blocks.size() == missIndices.size()) {
                        for (int k = 0; k < missIndices.size(); k++) {
                            MangaBlock tb = llmRes.blocks.get(k);
                            merged[missIndices.get(k)] = tb;
                            if (tb != null && isCacheableTranslation(tb, targetLang)) {
                                textCache.put(textScopeKey, tb.lang, tb.orig, tb.text);
                            }
                        }
                        for (MangaBlock m : merged) if (m != null) finalBlocks.add(m);
                    } else {
                        for (MangaBlock m : merged) if (m != null) finalBlocks.add(m);
                        for (MangaBlock tb : llmRes.blocks) {
                            if (tb != null) {
                                if (isCacheableTranslation(tb, targetLang)) {
                                    textCache.put(textScopeKey, tb.lang, tb.orig, tb.text);
                                }
                                finalBlocks.add(tb);
                            }
                        }
                    }
                    long elapsed = System.currentTimeMillis() - startMs;
                    res = new VisionClient.Result(finalBlocks, elapsed, 0, modelId);
                    engineLabel = llmRes.label + (cacheHits > 0 ? " • " + cacheHits + " cached" : "");
                } else {
                    localLlmTranslator.unload();
                    List<MangaBlock> translatedMisses = mlKitTranslator.translateBlocks(misses, targetLang);
                    List<MangaBlock> finalBlocks = new ArrayList<>(totalOcr);
                    if (translatedMisses.size() == missIndices.size()) {
                        for (int k = 0; k < missIndices.size(); k++) {
                            MangaBlock tb = translatedMisses.get(k);
                            merged[missIndices.get(k)] = tb;
                            if (tb != null && isCacheableTranslation(tb, targetLang)) {
                                textCache.put(textScopeKey, tb.lang, tb.orig, tb.text);
                            }
                        }
                        for (MangaBlock m : merged) if (m != null) finalBlocks.add(m);
                    } else {
                        for (MangaBlock m : merged) if (m != null) finalBlocks.add(m);
                        for (MangaBlock tb : translatedMisses) {
                            if (tb != null) {
                                if (isCacheableTranslation(tb, targetLang)) {
                                    textCache.put(textScopeKey, tb.lang, tb.orig, tb.text);
                                }
                                finalBlocks.add(tb);
                            }
                        }
                    }
                    long elapsed = System.currentTimeMillis() - startMs;
                    res = new VisionClient.Result(finalBlocks, elapsed, 0, "mlkit-fast");
                    engineLabel = "Offline ML Kit" + (cacheHits > 0 ? " • " + cacheHits + " cached" : "");
                }
            } else {
                localLlmTranslator.unload();
                res = VisionClient.translateImage(jpegBytes, prefs);
                engineLabel = "Vision AI";
            }

            if (gen != captureGen.get()) return;

            List<MangaBlock> coloredBlocks = alreadyColored ? res.blocks : sampleColorsForBlocks(bmp, res.blocks);
            VisionClient.Result coloredRes = new VisionClient.Result(
                    coloredBlocks, res.latencyMs, res.payloadKb, res.model
            );
            if (shouldCachePage(coloredRes.blocks, targetLang)) {
                pageCache.put(scopeKey, hashKey, cleanThumb, coloredRes);
            }

            final String finalLabel = engineLabel;
            mainHandler.post(() -> {
                if (gen != captureGen.get()) return;
                capturing = false;
                if (fabView != null) fabView.setBusy(false);
                String meta = finalLabel + " • " + coloredRes.blocks.size() + " bubbles • "
                        + pageCache.size() + "/" + PAGE_CACHE_CAPACITY + " cached • "
                        + String.format(java.util.Locale.US, "%.1fs", coloredRes.latencyMs / 1000f);
                showOverlayResults(coloredRes, meta, cleanThumb, fromAutoScroll);
            });
        } catch (Throwable t) {
            android.util.Log.e("MangaTranslate", "Translation failed (" + prefs.getEngineMode() + ")", t);
            final String msg = t.getMessage() != null ? t.getMessage() : "Translation failed.";
            mainHandler.post(() -> {
                if (gen != captureGen.get()) return;
                capturing = false;
                if (fabView != null) fabView.setBusy(false);
                if (fromAutoScroll) {
                    boolean rateLimited = msg.contains("429") || msg.toLowerCase().contains("quota");
                    boolean missingPack = msg.toLowerCase().contains("ml kit offline pack")
                            || msg.toLowerCase().contains("does not support")
                            || msg.toLowerCase().contains("not downloaded");
                    long backoff = rateLimited ? RATE_LIMIT_BACKOFF_MS : (missingPack ? 10000L : TRANSIENT_BACKOFF_MS);
                    captureHandler.post(() -> scrollDetector.applyBackoff(SystemClock.elapsedRealtime(), backoff));
                    long nowMs = SystemClock.elapsedRealtime();
                    if (!msg.equals(lastErrorMsg) || nowMs - lastErrorToastMs > 8000L) {
                        lastErrorMsg = msg;
                        lastErrorToastMs = nowMs;
                        String shortToast = rateLimited
                                ? "Rate limit hit — retrying in 6s..."
                                : (msg.length() > 140 ? msg.substring(0, 140) + "..." : msg);
                        Toast.makeText(this, shortToast, Toast.LENGTH_LONG).show();
                    }
                } else {
                    showOverlayError(msg);
                }
            });
        } finally {
            offlineLlmBusy = false;
            if (bmp != null && !bmp.isRecycled()) {
                bmp.recycle();
            }
        }
    }

    /** Rejects empty, unchanged, or wrong-script translations before writing into RAM textCache. */
    private static boolean isCacheableTranslation(MangaBlock b, String targetLang) {
        if (b == null || b.orig == null || b.text == null) return false;
        String targetCode = FreeTranslateBatcher.targetLangCode(targetLang);
        boolean sameLang = b.lang != null && !b.lang.isEmpty()
                && !"auto".equals(b.lang) && b.lang.equalsIgnoreCase(targetCode);
        if (sameLang || OfflineTextParser.isShortAcronymOrNumber(b.orig)) return false;
        return !OfflineTextParser.isEffectivelyUnchanged(b.orig, b.text)
                && !OfflineTextParser.isWrongTargetScript(b.text, targetLang);
    }

    /** Prevents caching a page in PageCache when every non-acronym bubble came back untranslated or in the wrong script. */
    private static boolean shouldCachePage(List<MangaBlock> blocks, String targetLang) {
        if (blocks == null || blocks.isEmpty()) return true;
        String targetCode = FreeTranslateBatcher.targetLangCode(targetLang);
        int checkable = 0;
        int valid = 0;
        for (MangaBlock b : blocks) {
            if (b == null || b.orig == null) continue;
            boolean sameLang = b.lang != null && !b.lang.isEmpty()
                    && !"auto".equals(b.lang) && b.lang.equalsIgnoreCase(targetCode);
            if (sameLang || OfflineTextParser.isShortAcronymOrNumber(b.orig)) continue;
            checkable++;
            if (!OfflineTextParser.isEffectivelyUnchanged(b.orig, b.text)
                    && !OfflineTextParser.isWrongTargetScript(b.text, targetLang)) {
                valid++;
            }
        }
        return checkable == 0 || valid > 0;
    }

    /** Computes luminance MAD over only the upper 72% of the frame so bottom-screen Toasts do not cancel LLM jobs. */
    private static double upperMeanAbsDiff(byte[] a, byte[] b) {
        int rows = Math.max(1, (ScrollDetector.THUMB_H * 72) / 100);
        int limit = Math.min(Math.min(a.length, b.length), rows * ScrollDetector.THUMB_W);
        if (limit <= 0) return 0.0;
        long sum = 0L;
        for (int i = 0; i < limit; i++) {
            sum += Math.abs((a[i] & 0xFF) - (b[i] & 0xFF));
        }
        return sum / (double) limit;
    }

    private static List<MangaBlock> sampleColorsForBlocks(final Bitmap bmp, List<MangaBlock> blocks) {
        if (blocks == null || blocks.isEmpty() || bmp == null || bmp.isRecycled()) {
            return blocks != null ? blocks : new ArrayList<>();
        }
        ColorSampler.PixelSource src = new ColorSampler.PixelSource() {
            @Override public int getWidth() { return bmp.getWidth(); }
            @Override public int getHeight() { return bmp.getHeight(); }
            @Override public int getPixel(int x, int y) { return bmp.getPixel(x, y); }
        };
        List<MangaBlock> out = new ArrayList<>(blocks.size());
        for (MangaBlock b : blocks) {
            int[] colors = ColorSampler.sampleBubbleColors(src, b);
            out.add(b.withColors(colors[0], colors[1]));
        }
        return out;
    }

    private static VisionClient.Result shiftResult(VisionClient.Result res, int yShift) {
        if (res == null || yShift == 0 || res.blocks.isEmpty()) return res;
        List<MangaBlock> shifted = new ArrayList<>(res.blocks.size());
        for (MangaBlock b : res.blocks) {
            int ny0 = Math.max(0, Math.min(1000, b.yMin + yShift));
            int ny1 = Math.max(0, Math.min(1000, b.yMax + yShift));
            if (ny1 - ny0 < 12) continue;
            shifted.add(new MangaBlock(ny0, b.xMin, ny1, b.xMax, b.orig, b.text, b.lang, b.shape, b.bgColor, b.textColor));
        }
        return new VisionClient.Result(shifted, 0L, res.payloadKb, res.model);
    }

    private void updateOverlayTouchability() {
        if (overlayView == null || overlayParams == null) return;
        overlayView.setPassThrough(autoScrollActive);
        if (autoScrollActive) {
            overlayParams.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        } else {
            overlayParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        }
        try {
            wm.updateViewLayout(overlayView, overlayParams);
        } catch (Exception ignored) {}
    }

    /** Lightweight Stage 1 preview render (does not clear capturing or overwrite post-overlay scroll reference). */
    private void showOverlayPreview(VisionClient.Result res, String meta) {
        if (overlayView == null || res == null || res.blocks.isEmpty()) return;
        overlayView.setCaptureBounds(screenW, screenH);
        overlayView.setNightMode(prefs.isNightMode());
        overlayView.setStyle(prefs.getBubbleStyle());
        overlayView.setPassThrough(autoScrollActive);
        overlayView.setResults(res.blocks, meta, prefs.isDarkBubbles());
        overlayView.setVisibility(View.VISIBLE);
        overlayVisible = true;
    }

    private void showOverlayResults(VisionClient.Result res, String meta, byte[] cleanThumb, boolean fromAutoScroll) {
        if (overlayView == null) return;
        if (fromAutoScroll && res.blocks.isEmpty()) {
            // Textless artwork panel: stay clear and record cleanThumb so we don't keep calling API.
            if (cleanThumb != null) {
                captureHandler.post(() -> scrollDetector.markTranslatedReference(cleanThumb));
            }
            hideOverlayFast();
            return;
        }
        overlayView.setCaptureBounds(screenW, screenH);
        overlayView.setNightMode(prefs.isNightMode());
        overlayView.setStyle(prefs.getBubbleStyle());
        overlayView.setPassThrough(autoScrollActive);
        overlayView.setResults(res.blocks, meta, prefs.isDarkBubbles());
        overlayView.setVisibility(View.VISIBLE);
        overlayVisible = true;

        if (autoScrollActive) {
            awaitingPostOverlayRef = true;
            captureHandler.removeCallbacks(capturePostOverlayRefRunnable);
            captureHandler.postDelayed(capturePostOverlayRefRunnable, 220L);
        }
    }

    private void showOverlayError(String msg) {
        if (overlayView == null) return;
        overlayView.setNightMode(prefs.isNightMode());
        overlayView.setPassThrough(autoScrollActive);
        overlayView.setError(msg);
        overlayView.setVisibility(View.VISIBLE);
        overlayVisible = true;
    }

    /** Zero-IPC hide (no WindowManager removeView/addView!). */
    private void hideOverlayFast() {
        if (captureHandler != null) {
            captureHandler.removeCallbacks(capturePostOverlayRefRunnable);
        }
        awaitingPostOverlayRef = false;
        overlayVisible = false;
        if (overlayView != null && overlayView.getVisibility() != View.GONE) {
            overlayView.setVisibility(View.GONE);
        }
    }

    private static String sha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(data);
            StringBuilder sb = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", d[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(data.length);
        }
    }

    private void createNotifChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notif_channel_name),
                    NotificationManager.IMPORTANCE_LOW
            );
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(this, OverlayService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stopIntent, PendingIntent.FLAG_IMMUTABLE);

        String modeName = AppPrefs.MODE_OFFLINE.equals(prefs.getEngineMode())
                ? "Offline AI"
                : (AppPrefs.MODE_NOKEY.equals(prefs.getEngineMode()) ? "Online Free" : "Vision AI");
        String statusText = autoScrollActive
                ? modeName + " • Always translating (" + PAGE_CACHE_CAPACITY + "-page cache)"
                : modeName + " • Paused — tap 文A to resume";

        return new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.notif_title))
                .setContentText(statusText)
                .setSmallIcon(android.R.drawable.ic_menu_search)
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(null, getString(R.string.notif_stop), stopPi).build())
                .setOngoing(true)
                .build();
    }

    private void releaseProjection() {
        stopPolling();
        if (virtualDisplay != null) {
            virtualDisplay.release();
            virtualDisplay = null;
        }
        if (imageReader != null) {
            imageReader.close();
            imageReader = null;
        }
        if (mediaProjection != null) {
            try { mediaProjection.unregisterCallback(projectionCallback); } catch (Exception ignored) {}
            mediaProjection.stop();
            mediaProjection = null;
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        captureGen.incrementAndGet();
        stopPolling();
        dismissQuickMenu();
        overlayVisible = false;
        if (fabView != null) {
            try { wm.removeView(fabView); } catch (Exception ignored) {}
            fabView = null;
        }
        if (overlayView != null) {
            try { wm.removeView(overlayView); } catch (Exception ignored) {}
            overlayView = null;
            overlayParams = null;
        }
        releaseProjection();
        if (apiExecutor != null) apiExecutor.shutdownNow();
        if (captureThread != null) captureThread.quitSafely();
        if (ocrEngine != null) {
            ocrEngine.close();
            ocrEngine = null;
        }
        if (mlKitTranslator != null) {
            mlKitTranslator.close();
            mlKitTranslator = null;
        }
        if (localLlmTranslator != null) {
            localLlmTranslator.shutdown();
            localLlmTranslator = null;
        }
        textCache.clear();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    /**
     * Crisp circular floating pill ('文A'). Teal/emerald = Always-On Auto-Scroll, Brave orange = Manual mode.
     */
    private static final class FabView extends View {
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arcRect = new RectF();
        private boolean busy = false;
        private boolean autoMode = true;
        private float angle = 0f;

        FabView(Context ctx) {
            super(ctx);
            float d = ctx.getResources().getDisplayMetrics().density;
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(3f * d);
            ring.setColor(Color.WHITE);
            text.setColor(Color.WHITE);
            text.setTextSize(15f * d);
            text.setTextAlign(Paint.Align.CENTER);
            text.setFakeBoldText(true);
            dotPaint.setColor(Color.WHITE);
        }

        void setBusy(boolean b) {
            this.busy = b;
            invalidate();
        }

        void setAutoMode(boolean a) {
            this.autoMode = a;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float r = Math.min(cx, cy) - 3f * d;
            int idleColor = autoMode ? 0xDE0E9F6E : 0xDEFB542B;
            bg.setColor(busy ? 0xF0171A24 : idleColor);
            c.drawCircle(cx, cy, r, bg);
            if (busy) {
                arcRect.set(cx - r, cy - r, cx + r, cy + r);
                ring.setColor(autoMode ? 0xFF31C48D : 0xFFFB542B);
                c.drawArc(arcRect, angle, 110f, false, ring);
                angle = (angle + 18f) % 360f;
                postInvalidateDelayed(33);
            } else if (autoMode) {
                dotPaint.setColor(0xFFFFFFFF);
                c.drawCircle(cx + r * 0.62f, cy - r * 0.58f, 4.2f * d, dotPaint);
            }
            float ty = cy - (text.descent() + text.ascent()) / 2f;
            c.drawText("文A", cx, ty, text);
        }
    }
}
