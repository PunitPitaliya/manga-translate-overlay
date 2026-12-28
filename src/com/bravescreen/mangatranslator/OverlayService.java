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
import android.os.IBinder;
import android.os.Looper;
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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Android 14 (API 34) compliant foreground service owning:
 * - Single MediaProjection + VirtualDisplay + ImageReader reused across pages
 * - Draggable, edge-snapping floating bubble (tap = translate, long-press = quick menu)
 * - Row-stride-safe screenshot capture + downscale + JPEG 82% compression
 * - SHA-256 12-page RAM LRU cache (zero API cost when re-tapping unchanged page)
 */
public final class OverlayService extends Service {
    public static final String ACTION_START = "com.bravescreen.mangatranslator.START";
    public static final String ACTION_STOP = "com.bravescreen.mangatranslator.STOP";
    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_RESULT_DATA = "result_data";

    private static final String CHANNEL_ID = "manga_translate_overlay";
    private static final int NOTIF_ID = 4201;
    private static volatile boolean running = false;

    public static boolean isRunning() { return running; }

    private AppPrefs prefs;
    private WindowManager wm;
    private Handler mainHandler;
    private ExecutorService executor;

    private MediaProjection mediaProjection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private int screenW;
    private int screenH;
    private int screenDpi;

    private FabView fabView;
    private WindowManager.LayoutParams fabParams;
    private BubbleOverlayView overlayView;
    private LinearLayout quickMenu;

    private boolean capturing = false;
    private final AtomicInteger captureGen = new AtomicInteger(0);

    // Bounded 12-page SHA-256 LRU cache (key = sha256 + "|" + targetLang + "|" + model)
    private final Map<String, VisionClient.Result> pageCache = new LinkedHashMap<String, VisionClient.Result>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, VisionClient.Result> eldest) {
            return size() > 12;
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
        mainHandler = new Handler(Looper.getMainLooper());
        executor = Executors.newSingleThreadExecutor();
        createNotifChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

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
            mediaProjection.registerCallback(projectionCallback, mainHandler);
            setupVirtualDisplay();
            mountFab();
            running = true;
            Toast.makeText(this, "Tap floating bubble on any manga page", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Toast.makeText(this, "Overlay error: " + t.getMessage(), Toast.LENGTH_LONG).show();
            stopSelf();
        }

        return START_NOT_STICKY;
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
        imageReader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 2);
        virtualDisplay = mediaProjection.createVirtualDisplay(
                "MangaTranslateCapture",
                screenW,
                screenH,
                screenDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.getSurface(),
                null,
                mainHandler
        );
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (mediaProjection != null) {
            dismissOverlay();
            setupVirtualDisplay();
            positionFab();
        }
    }

    private void mountFab() {
        if (fabView != null) return;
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
        positionFab();
        bindFabGestures(d);
        wm.addView(fabView, fabParams);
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
                            if (overlayView != null) {
                                dismissOverlay();
                            } else {
                                triggerCaptureAndTranslate();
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
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setPadding(Math.round(8 * d), Math.round(8 * d), Math.round(8 * d), Math.round(8 * d));
        menu.setBackgroundColor(0xF0171A24);

        addMenuBtn(menu, "Translate Screen", () -> { dismissQuickMenu(); triggerCaptureAndTranslate(); });
        addMenuBtn(menu, "Clear Overlay", () -> { dismissQuickMenu(); dismissOverlay(); });
        addMenuBtn(menu, "Open Settings", () -> {
            dismissQuickMenu();
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        });
        addMenuBtn(menu, "Stop Service", () -> { dismissQuickMenu(); stopSelf(); });

        WindowManager.LayoutParams mp = new WindowManager.LayoutParams(
                Math.round(180 * d),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
        );
        mp.gravity = Gravity.TOP | Gravity.START;
        boolean left = "left".equals(prefs.getFabSide());
        mp.x = left ? Math.round(16 * d) : Math.max(16, screenW - Math.round(196 * d));
        mp.y = Math.max(80, Math.min(screenH - Math.round(240 * d), fabParams.y - Math.round(120 * d)));

        quickMenu = menu;
        wm.addView(quickMenu, mp);
    }

    private void addMenuBtn(LinearLayout parent, String label, Runnable action) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(14f);
        int ph = Math.round(12 * getResources().getDisplayMetrics().density);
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

    private void triggerCaptureAndTranslate() {
        if (capturing) return;
        capturing = true;
        final int gen = captureGen.incrementAndGet();

        // Hide our own UI cleanly before reading the frame so it never occludes manga text.
        if (fabView != null) {
            fabView.setVisibility(View.INVISIBLE);
        }
        dismissOverlay();

        mainHandler.postDelayed(() -> {
            Bitmap shot = null;
            try {
                shot = grabLatestFrame();
            } finally {
                if (fabView != null) {
                    fabView.setVisibility(View.VISIBLE);
                    fabView.setBusy(true);
                }
            }

            if (shot == null) {
                capturing = false;
                if (fabView != null) fabView.setBusy(false);
                Toast.makeText(this, "Could not capture frame. Try tapping again.", Toast.LENGTH_SHORT).show();
                return;
            }

            final Bitmap finalShot = shot;
            executor.execute(() -> processBitmap(finalShot, gen));
        }, 160);
    }

    private Bitmap grabLatestFrame() {
        if (imageReader == null) return null;
        Image img = null;
        try {
            // Try up to 4 quick attempts in case compositor hasn't pushed a fresh frame yet.
            for (int attempt = 0; attempt < 4; attempt++) {
                img = imageReader.acquireLatestImage();
                if (img != null) break;
                try { Thread.sleep(35); } catch (InterruptedException ignored) { break; }
            }
            if (img == null) return null;

            Image.Plane plane = img.getPlanes()[0];
            ByteBuffer buf = plane.getBuffer();
            buf.rewind();
            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();
            int imgW = img.getWidth();
            int imgH = img.getHeight();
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

            // Downscale to maxDim (huge bandwidth + latency win while preserving CJK sharpness).
            int maxDim = prefs.getMaxDim();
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
        } catch (Throwable t) {
            return null;
        } finally {
            if (img != null) img.close();
        }
    }

    private void processBitmap(Bitmap bmp, int gen) {
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream(192 * 1024);
            bmp.compress(Bitmap.CompressFormat.JPEG, 82, baos);
            byte[] jpegBytes = baos.toByteArray();
            bmp.recycle();

            String srcKey = String.join(",", prefs.getEnabledSourceLangs());
            String key = sha256Hex(jpegBytes) + "|" + srcKey + "|" + prefs.getTargetLang() + "|" + prefs.getProvider() + "|" + prefs.getModel();
            VisionClient.Result cached;
            synchronized (pageCache) {
                cached = pageCache.get(key);
            }
            if (cached != null) {
                final VisionClient.Result hit = cached;
                mainHandler.post(() -> {
                    if (gen != captureGen.get()) return;
                    capturing = false;
                    if (fabView != null) fabView.setBusy(false);
                    showOverlayResults(hit, "Cached • " + hit.blocks.size() + " bubbles");
                });
                return;
            }

            VisionClient.Result res = VisionClient.translateImage(jpegBytes, prefs);
            synchronized (pageCache) {
                pageCache.put(key, res);
            }
            mainHandler.post(() -> {
                if (gen != captureGen.get()) return;
                capturing = false;
                if (fabView != null) fabView.setBusy(false);
                String meta = res.blocks.size() + " bubbles • " + res.payloadKb + " KB • " + String.format(java.util.Locale.US, "%.1fs", res.latencyMs / 1000f);
                showOverlayResults(res, meta);
            });
        } catch (Throwable t) {
            mainHandler.post(() -> {
                if (gen != captureGen.get()) return;
                capturing = false;
                if (fabView != null) fabView.setBusy(false);
                showOverlayError(t.getMessage() != null ? t.getMessage() : "Translation failed.");
            });
        }
    }

    private void ensureOverlayView() {
        if (overlayView != null) return;
        overlayView = new BubbleOverlayView(this, new BubbleOverlayView.Listener() {
            @Override public void onDismiss() { dismissOverlay(); }
            @Override public void onRescan() { triggerCaptureAndTranslate(); }
            @Override public void onToggleTheme() {
                boolean next = !prefs.isDarkBubbles();
                prefs.setDarkBubbles(next);
            }
        });
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
        );
        lp.gravity = Gravity.TOP | Gravity.START;
        wm.addView(overlayView, lp);
        // Keep FAB floating above overlay so user can always tap to hide/re-scan.
        if (fabView != null) {
            try {
                wm.removeView(fabView);
                wm.addView(fabView, fabParams);
            } catch (Exception ignored) {}
        }
    }

    private void showOverlayResults(VisionClient.Result res, String meta) {
        ensureOverlayView();
        overlayView.setResults(res.blocks, meta, prefs.isDarkBubbles());
    }

    private void showOverlayError(String msg) {
        ensureOverlayView();
        overlayView.setError(msg);
    }

    private void dismissOverlay() {
        if (overlayView != null) {
            try { wm.removeView(overlayView); } catch (Exception ignored) {}
            overlayView = null;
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

        return new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.notif_title))
                .setContentText(getString(R.string.notif_text))
                .setSmallIcon(android.R.drawable.ic_menu_search)
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(null, getString(R.string.notif_stop), stopPi).build())
                .setOngoing(true)
                .build();
    }

    private void releaseProjection() {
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
        dismissQuickMenu();
        dismissOverlay();
        if (fabView != null) {
            try { wm.removeView(fabView); } catch (Exception ignored) {}
            fabView = null;
        }
        releaseProjection();
        if (executor != null) executor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    /**
     * Crisp custom-drawn circular floating pill ('文/A') with animated spinner arc when busy.
     */
    private static final class FabView extends View {
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arcRect = new RectF();
        private boolean busy = false;
        private float angle = 0f;

        FabView(Context ctx) {
            super(ctx);
            float d = ctx.getResources().getDisplayMetrics().density;
            bg.setColor(0xE8FB542B);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(3f * d);
            ring.setColor(Color.WHITE);
            text.setColor(Color.WHITE);
            text.setTextSize(15f * d);
            text.setTextAlign(Paint.Align.CENTER);
            text.setFakeBoldText(true);
        }

        void setBusy(boolean b) {
            this.busy = b;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float r = Math.min(cx, cy) - 3f * d;
            bg.setColor(busy ? 0xF0171A24 : 0xDEFB542B);
            c.drawCircle(cx, cy, r, bg);
            if (busy) {
                arcRect.set(cx - r, cy - r, cx + r, cy + r);
                ring.setColor(0xFFFB542B);
                c.drawArc(arcRect, angle, 110f, false, ring);
                angle = (angle + 18f) % 360f;
                postInvalidateDelayed(33);
            }
            float ty = cy - (text.descent() + text.ascent()) / 2f;
            c.drawText("文A", cx, ty, text);
        }
    }
}
