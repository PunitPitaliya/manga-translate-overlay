package com.bravescreen.mangatranslator;

import android.content.Context;
import android.os.StatFs;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Resumable HTTPS downloader & SHA-256 verifier for public, non-gated LiteRT-LM (.litertlm)
 * models stored inside app-private noBackupFilesDir/models/. Zero Hugging Face login required.
 */
public final class OfflineModelManager {
    public static final class ModelSpec {
        public final String id;
        public final String displayName;
        public final String fileName;
        public final String downloadUrl;
        public final long sizeBytes;
        public final String sha256;

        ModelSpec(String id, String displayName, String fileName, String downloadUrl, long sizeBytes, String sha256) {
            this.id = id;
            this.displayName = displayName;
            this.fileName = fileName;
            this.downloadUrl = downloadUrl;
            this.sizeBytes = sizeBytes;
            this.sha256 = sha256;
        }

        public String sizeLabel() {
            return Math.round(sizeBytes / (1024.0 * 1024.0)) + " MB";
        }
    }

    public interface DownloadListener {
        void onProgress(long downloadedBytes, long totalBytes, String status);
        void onSuccess(File modelFile);
        void onError(String message);
    }

    public static final ModelSpec HY_MT3_1_8B = new ModelSpec(
            AppPrefs.OFFLINE_HY_MT3_1_8B,
            "Hy-MT3 1.8B Translate (102 langs)",
            "Hy-MT3-1.8B_int8.litertlm",
            "https://huggingface.co/litert-community/Hy-MT3-1.8B/resolve/main/Hy-MT3-1.8B_int8.litertlm",
            1827115008L,
            "3f85ee21ad6b1b86991a5510ec4669098cea54763a9c46b6aad4d8936d265963"
    );

    public static final ModelSpec QWEN3_1_7B = new ModelSpec(
            AppPrefs.OFFLINE_QWEN3_1_7B,
            "Qwen3 1.7B GPU (wi4b32)",
            "Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
            "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
            977184032L,
            "2a72330b504a6596d53a2c00923c57173b10f1b83e6a541213ffec08d1fc5de8"
    );

    public static final ModelSpec QWEN3_1_7B_INT8 = new ModelSpec(
            AppPrefs.OFFLINE_QWEN3_1_7B_INT8,
            "Qwen3 1.7B INT8 (Fast CPU+GPU)",
            "Qwen3_1.7B.litertlm",
            "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3_1.7B.litertlm",
            1754890240L,
            "e40599625f3e446d6522674586a40566d6a3a117af608f6e9ea46ac86d326461"
    );

    public static final ModelSpec HY_MT2_1_8B = new ModelSpec(
            AppPrefs.OFFLINE_HY_MT2_1_8B,
            "Hy-MT2 1.8B Translate (33 langs)",
            "Hy-MT2-1.8B_int8.litertlm",
            "https://huggingface.co/litert-community/Hy-MT2-1.8B/resolve/main/Hy-MT2-1.8B_int8.litertlm",
            1827065856L,
            "ed88f17831b0b7e1b20ea2350e931e6aa4208d9a558f07dcc8644eb94ca4ccda"
    );

    public static final ModelSpec QWEN3_0_6B_INT8 = new ModelSpec(
            AppPrefs.OFFLINE_QWEN3_0_6B_INT8,
            "Qwen3 0.6B INT8 (Fast CPU)",
            "Qwen3-0.6B.litertlm",
            "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",
            613722264L,
            "c5f39b4191926786c3e6668b62af4d6eb15248dfc7a5348252a9b406f33f2108"
    );

    public static final ModelSpec QWEN35_0_8B = new ModelSpec(
            AppPrefs.OFFLINE_QWEN35_0_8B,
            "Qwen3 0.6B Turbo GPU (81 tok/s)",
            "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
            "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
            343490560L,
            "bf1aba9ce8d963124407353c6aa4cbf72eba78db21ae133de983eac672ce83e0"
    );

    private OfflineModelManager() {}

    public static ModelSpec getSpec(String modelId) {
        if (AppPrefs.OFFLINE_HY_MT3_1_8B.equals(modelId)) return HY_MT3_1_8B;
        if (AppPrefs.OFFLINE_QWEN35_0_8B.equals(modelId)) return QWEN35_0_8B;
        if (AppPrefs.OFFLINE_QWEN3_0_6B_INT8.equals(modelId)) return QWEN3_0_6B_INT8;
        if (AppPrefs.OFFLINE_HY_MT2_1_8B.equals(modelId)) return HY_MT2_1_8B;
        if (AppPrefs.OFFLINE_QWEN3_1_7B_INT8.equals(modelId)) return QWEN3_1_7B_INT8;
        if (AppPrefs.OFFLINE_QWEN3_1_7B.equals(modelId)) return QWEN3_1_7B;
        return null;
    }

    public static File modelsDir(Context ctx) {
        File dir = new File(ctx.getNoBackupFilesDir(), "models");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    /** Isolates compiled LiteRT-LM caches per model and backend so unused ~750 MB caches can be cleaned cleanly. */
    public static File cacheDirFor(Context ctx, String modelId, String backendKey) {
        String safeModel = (modelId == null || modelId.isEmpty()) ? "default" : modelId.replaceAll("[^a-zA-Z0-9._-]", "_");
        String safeBackend = "GPU".equalsIgnoreCase(backendKey) ? "gpu" : "cpu";
        File dir = new File(new File(ctx.getCacheDir(), "litertlm_cache"), safeModel + "/" + safeBackend);
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File getModelFile(Context ctx, ModelSpec spec) {
        return new File(modelsDir(ctx), spec.fileName);
    }

    public static File getPartFile(Context ctx, ModelSpec spec) {
        return new File(modelsDir(ctx), spec.fileName + ".part");
    }

    public static boolean isDownloaded(Context ctx, String modelId) {
        ModelSpec spec = getSpec(modelId);
        if (spec == null) return false;
        File f = getModelFile(ctx, spec);
        return f.exists() && f.length() == spec.sizeBytes;
    }

    public static boolean deleteModel(Context ctx, String modelId) {
        ModelSpec spec = getSpec(modelId);
        if (spec == null) return false;
        boolean ok = true;
        File f = getModelFile(ctx, spec);
        if (f.exists()) ok &= f.delete();
        File p = getPartFile(ctx, spec);
        if (p.exists()) ok &= p.delete();
        String safeModel = modelId.replaceAll("[^a-zA-Z0-9._-]", "_");
        deleteDirRecursive(new File(new File(ctx.getCacheDir(), "litertlm_cache"), safeModel));
        return ok;
    }

    /** Returns total bytes occupied by downloaded models and partial downloads. */
    public static long totalDownloadedBytes(Context ctx) {
        File dir = modelsDir(ctx);
        File[] files = dir.listFiles();
        if (files == null) return 0L;
        long total = 0L;
        for (File f : files) {
            if (f.isFile()) total += f.length();
        }
        return total;
    }

    /** Deletes all downloaded offline models, partial downloads, and compiled LiteRT-LM caches cleanly. */
    public static int deleteAllModels(Context ctx) {
        File dir = modelsDir(ctx);
        File[] files = dir.listFiles();
        int removed = 0;
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && f.delete()) removed++;
            }
        }
        deleteDirRecursive(new File(ctx.getCacheDir(), "litertlm_cache"));
        return removed;
    }

    private static void deleteDirRecursive(File target) {
        if (target == null || !target.exists()) return;
        File[] children = target.listFiles();
        if (children != null) {
            for (File c : children) deleteDirRecursive(c);
        }
        target.delete();
    }

    /** Downloads with HTTP Range resume and manual HTTPS redirect handling, verifying SHA-256 before committing. */
    public static void download(Context ctx, ModelSpec spec, AtomicBoolean cancelFlag, DownloadListener listener) {
        File finalFile = getModelFile(ctx, spec);
        File partFile = getPartFile(ctx, spec);
        try {
            if (finalFile.exists() && finalFile.length() == spec.sizeBytes) {
                listener.onSuccess(finalFile);
                return;
            }

            long existing = partFile.exists() ? partFile.length() : 0L;
            if (existing > spec.sizeBytes) {
                partFile.delete();
                existing = 0L;
            }

            StatFs sf = new StatFs(modelsDir(ctx).getAbsolutePath());
            long needed = Math.max(0L, spec.sizeBytes - existing) + 128L * 1024L * 1024L;
            if (sf.getAvailableBytes() < needed) {
                listener.onError("Not enough free storage (need ~" + Math.round(needed / (1024.0 * 1024.0)) + " MB free).");
                return;
            }

            HttpURLConnection conn = openWithRedirects(spec.downloadUrl, existing);
            int code = conn.getResponseCode();
            boolean append = false;
            if (code == 206) {
                append = true;
            } else if (code == 200) {
                existing = 0L;
                append = false;
            } else if (code == 416 && existing == spec.sizeBytes) {
                conn.disconnect();
                verifyAndCommit(partFile, finalFile, spec, cancelFlag, listener);
                return;
            } else {
                conn.disconnect();
                listener.onError("Download failed (HTTP " + code + "). Check internet and retry.");
                return;
            }

            long downloaded = existing;
            long lastEmitMs = 0L;
            listener.onProgress(downloaded, spec.sizeBytes, append ? "Resuming download..." : "Downloading model...");

            byte[] buf = new byte[64 * 1024];
            try (InputStream in = new BufferedInputStream(conn.getInputStream());
                 FileOutputStream out = new FileOutputStream(partFile, append)) {
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (cancelFlag.get()) {
                        conn.disconnect();
                        listener.onError("Download paused (progress saved — tap Download to resume).");
                        return;
                    }
                    out.write(buf, 0, n);
                    downloaded += n;
                    long now = System.currentTimeMillis();
                    if (now - lastEmitMs > 250L || downloaded >= spec.sizeBytes) {
                        lastEmitMs = now;
                        listener.onProgress(downloaded, spec.sizeBytes, "Downloading...");
                    }
                }
            } finally {
                conn.disconnect();
            }

            verifyAndCommit(partFile, finalFile, spec, cancelFlag, listener);
        } catch (Throwable t) {
            String msg = t.getMessage() != null ? t.getMessage() : "Download error.";
            listener.onError(cancelFlag.get() ? "Download paused (progress saved)." : msg);
        }
    }

    private static void verifyAndCommit(
            File partFile, File finalFile, ModelSpec spec, AtomicBoolean cancelFlag, DownloadListener listener
    ) throws Exception {
        if (partFile.length() != spec.sizeBytes) {
            throw new IllegalStateException("Incomplete file (" + partFile.length() + "/" + spec.sizeBytes + " bytes). Retry to resume.");
        }
        listener.onProgress(spec.sizeBytes, spec.sizeBytes, "Verifying SHA-256...");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[256 * 1024];
        try (InputStream in = new BufferedInputStream(new FileInputStream(partFile))) {
            int n;
            while ((n = in.read(buf)) != -1) {
                if (cancelFlag.get()) throw new IllegalStateException("Canceled during verification.");
                md.update(buf, 0, n);
            }
        }
        byte[] digest = md.digest();
        StringBuilder hex = new StringBuilder(digest.length * 2);
        for (byte b : digest) hex.append(String.format("%02x", b));
        if (!spec.sha256.equalsIgnoreCase(hex.toString())) {
            partFile.delete();
            throw new IllegalStateException("Checksum mismatch — corrupted download removed. Please retry.");
        }
        if (finalFile.exists()) finalFile.delete();
        if (!partFile.renameTo(finalFile)) {
            throw new IllegalStateException("Could not finalize model file.");
        }
        listener.onSuccess(finalFile);
    }

    private static HttpURLConnection openWithRedirects(String urlStr, long rangeStart) throws Exception {
        String current = urlStr;
        for (int hop = 0; hop < 6; hop++) {
            URL u = new URL(current);
            if (!"https".equalsIgnoreCase(u.getProtocol())) {
                throw new SecurityException("Only HTTPS model downloads are allowed.");
            }
            HttpURLConnection conn = (HttpURLConnection) u.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("User-Agent", "MangaTranslateOverlay/2.7.0");
            if (rangeStart > 0) {
                conn.setRequestProperty("Range", "bytes=" + rangeStart + "-");
            }
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) throw new IllegalStateException("Redirect missing Location header.");
                current = new URL(u, loc).toString();
                continue;
            }
            return conn;
        }
        throw new IllegalStateException("Too many redirects downloading model.");
    }
}
