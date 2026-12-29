package com.bravescreen.mangatranslator;

import android.content.Context;

import com.google.ai.edge.litertlm.Backend;
import com.google.ai.edge.litertlm.Content;
import com.google.ai.edge.litertlm.Contents;
import com.google.ai.edge.litertlm.Conversation;
import com.google.ai.edge.litertlm.ConversationConfig;
import com.google.ai.edge.litertlm.Engine;
import com.google.ai.edge.litertlm.EngineConfig;
import com.google.ai.edge.litertlm.Message;
import com.google.ai.edge.litertlm.SamplerConfig;
import com.google.ai.edge.litertlm.ThinkingConfig;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Single-thread-owned wrapper around Google AI Edge LiteRT-LM 0.21.0 for natural,
 * context-aware offline manga localization using Qwen3-1.7B (~932 MB) or Qwen3.5-0.8B (~464 MB).
 *
 * Batches every bubble on the page into one prompt so the local LLM sees surrounding dialogue
 * context, disables chain-of-thought thinking for low latency, tries GPU with automatic CPU
 * fallback, and closes Engine/Conversation strictly once on the owning executor thread.
 */
public final class LocalLlmTranslator {
    public interface StatusListener {
        void onStatus(String message);
    }

    public static final class TranslationResult {
        public final List<MangaBlock> blocks;
        public final String label;

        TranslationResult(List<MangaBlock> blocks, String label) {
            this.blocks = blocks;
            this.label = label;
        }
    }

    private final Context appCtx;
    private final ExecutorService owner = Executors.newSingleThreadExecutor();

    // Accessed ONLY on owner thread
    private Engine engine;
    private String loadedModelId;
    private String loadedBackendPref;
    private String activeBackendName = "CPU";

    public LocalLlmTranslator(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
    }

    private Engine ensureEngineLocked(String modelId, String backendPref, StatusListener statusListener) {
        if (engine != null && modelId.equals(loadedModelId) && backendPref.equals(loadedBackendPref)) {
            return engine;
        }
        closeEngineLocked();

        OfflineModelManager.ModelSpec spec = OfflineModelManager.getSpec(modelId);
        if (spec == null) {
            throw new IllegalStateException("Unsupported offline LLM: " + modelId);
        }
        File modelFile = OfflineModelManager.getModelFile(appCtx, spec);
        if (!modelFile.exists() || modelFile.length() != spec.sizeBytes) {
            throw new IllegalStateException("Offline model " + spec.displayName + " not downloaded yet.");
        }

        if (statusListener != null) {
            statusListener.onStatus("Loading " + spec.displayName + " (first time takes ~10-20s)...");
        }

        File cacheDirFile = new File(appCtx.getCacheDir(), "litertlm_cache");
        if (!cacheDirFile.exists()) cacheDirFile.mkdirs();
        String cacheDir = cacheDirFile.getAbsolutePath();

        Engine created = null;
        Throwable gpuErr = null;
        if (AppPrefs.BACKEND_GPU_AUTO.equals(backendPref)) {
            try {
                // Leave visionBackend, audioBackend, and maxNumImages unset (null) for text-only .litertlm models.
                EngineConfig gpuCfg = new EngineConfig(
                        modelFile.getAbsolutePath(),
                        new Backend.GPU(),
                        null,
                        null,
                        2048,
                        null,
                        cacheDir
                );
                Engine candidate = new Engine(gpuCfg);
                candidate.initialize();
                created = candidate;
                activeBackendName = "GPU";
            } catch (Throwable t) {
                gpuErr = t;
                android.util.Log.w("MangaTranslate", "LiteRT-LM GPU init failed, falling back to CPU", t);
                created = null;
            }
        }

        if (created == null) {
            try {
                EngineConfig cpuCfg = new EngineConfig(
                        modelFile.getAbsolutePath(),
                        new Backend.CPU(4, null),
                        null,
                        null,
                        2048,
                        null,
                        cacheDir
                );
                Engine candidate = new Engine(cpuCfg);
                candidate.initialize();
                created = candidate;
                activeBackendName = "CPU";
            } catch (Throwable cpuErr) {
                android.util.Log.e("MangaTranslate", "LiteRT-LM CPU init failed", cpuErr);
                String reason = cpuErr.getMessage() != null ? cpuErr.getMessage() : cpuErr.getClass().getSimpleName();
                if (gpuErr != null && gpuErr.getMessage() != null) {
                    reason = "GPU: " + gpuErr.getMessage() + " | CPU: " + reason;
                }
                throw new IllegalStateException("Offline LLM failed to load (" + reason + ")");
            }
        }

        engine = created;
        loadedModelId = modelId;
        loadedBackendPref = backendPref;
        return engine;
    }

    private void closeEngineLocked() {
        if (engine != null) {
            Engine toClose = engine;
            engine = null;
            loadedModelId = null;
            loadedBackendPref = null;
            try { toClose.close(); } catch (Throwable ignored) {}
        }
    }

    public TranslationResult translateBlocks(
            final List<MangaBlock> ocrBlocks,
            final String modelId,
            final String backendPref,
            final String targetLang,
            final MlKitTranslator fallback
    ) throws Exception {
        return translateBlocks(ocrBlocks, modelId, backendPref, targetLang, fallback, null);
    }

    public TranslationResult translateBlocks(
            final List<MangaBlock> ocrBlocks,
            final String modelId,
            final String backendPref,
            final String targetLang,
            final MlKitTranslator fallback,
            final StatusListener statusListener
    ) throws Exception {
        if (ocrBlocks == null || ocrBlocks.isEmpty()) {
            return new TranslationResult(new ArrayList<>(), "Offline LLM");
        }
        return owner.submit(new Callable<TranslationResult>() {
            @Override
            public TranslationResult call() throws Exception {
                Engine eng = ensureEngineLocked(modelId, backendPref, statusListener);
                List<String> origLines = new ArrayList<>(ocrBlocks.size());
                for (MangaBlock b : ocrBlocks) origLines.add(b.orig);

                String sysPrompt = OfflineTextParser.buildSystemInstruction(targetLang);
                String userPrompt = OfflineTextParser.buildBatchPrompt(origLines, targetLang);
                Map<String, Object> extraCtx = Collections.singletonMap("enable_thinking", Boolean.FALSE);

                ConversationConfig convCfg = new ConversationConfig(
                        Contents.Companion.of(sysPrompt),
                        Collections.emptyList(),
                        Collections.emptyList(),
                        new SamplerConfig(40, 0.9, 0.25, 0),
                        false,
                        Collections.emptyList(),
                        extraCtx,
                        null,
                        false,
                        768,
                        new ThinkingConfig(false)
                );

                String rawReply;
                try (Conversation conv = eng.createConversation(convCfg)) {
                    Message msg = conv.sendMessage(userPrompt);
                    rawReply = extractText(msg);
                } catch (Throwable t) {
                    android.util.Log.e("MangaTranslate", "LiteRT-LM inference failed", t);
                    throw new IllegalStateException("Offline LLM inference failed: "
                            + (t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName()));
                }

                String[] parsed = OfflineTextParser.parseNumberedTranslations(rawReply, ocrBlocks.size());
                List<MangaBlock> out = new ArrayList<>(ocrBlocks.size());
                int llmHits = 0;
                int fallbackCount = 0;
                for (int i = 0; i < ocrBlocks.size(); i++) {
                    MangaBlock b = ocrBlocks.get(i);
                    String translated = parsed[i];
                    if (translated != null && !translated.trim().isEmpty()) {
                        llmHits++;
                    } else {
                        if (fallback != null) {
                            try {
                                String ml = fallback.translateSingle(b.orig, b.lang, targetLang, false);
                                if (ml != null && !ml.trim().isEmpty() && !ml.trim().equals(b.orig)) {
                                    translated = ml;
                                    fallbackCount++;
                                } else {
                                    translated = b.orig;
                                }
                            } catch (Exception ignored) {
                                translated = b.orig;
                            }
                        } else {
                            translated = b.orig;
                        }
                    }
                    out.add(new MangaBlock(b.yMin, b.xMin, b.yMax, b.xMax, b.orig, translated.trim(), b.lang, b.shape, b.bgColor, b.textColor));
                }

                if (llmHits == 0 && fallbackCount == 0) {
                    String preview = OfflineTextParser.stripThinking(rawReply).replaceAll("\\s+", " ").trim();
                    if (preview.length() > 90) preview = preview.substring(0, 90) + "...";
                    throw new IllegalStateException("Offline LLM returned unparseable reply"
                            + (preview.isEmpty() ? " (empty output)" : ": " + preview));
                }

                String shortModel = AppPrefs.OFFLINE_QWEN35_0_8B.equals(modelId) ? "Qwen3 0.6B" : "Qwen3 1.7B";
                String label = "Offline " + shortModel + " (" + activeBackendName + ")"
                        + (fallbackCount > 0 ? " +" + fallbackCount + " MLKit" : "");
                return new TranslationResult(out, label);
            }
        }).get();
    }

    private static String extractText(Message msg) {
        if (msg == null || msg.getContents() == null || msg.getContents().getContents() == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Content c : msg.getContents().getContents()) {
            if (c instanceof Content.Text) {
                sb.append(((Content.Text) c).getText());
            }
        }
        return sb.toString();
    }

    public void unload() {
        owner.execute(this::closeEngineLocked);
    }

    public void shutdown() {
        try {
            owner.submit(this::closeEngineLocked).get();
        } catch (Throwable ignored) {}
        owner.shutdownNow();
    }
}
