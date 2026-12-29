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
 * Single-thread-owned wrapper around Google AI Edge LiteRT-LM 0.19.1 for natural,
 * context-aware offline manga localization using Qwen3-1.7B (~932 MB) or Qwen3-0.6B (~328 MB).
 *
 * Batches every bubble on the page into one prompt so the local LLM sees surrounding dialogue
 * context, disables chain-of-thought thinking for low latency, tries GPU with automatic CPU
 * fallback on BOTH initialize() AND first inference (LiteRT-LM #1860), and closes
 * Engine/Conversation strictly once on the owning executor thread.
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
    private Conversation templateConv;
    private String templateTargetLang;
    private String loadedModelId;
    private String loadedBackendPref;
    private String activeBackendName = "CPU";
    private boolean gpuDisabledForSession = false;

    public LocalLlmTranslator(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
    }

    private static int optimalCpuThreads() {
        int cores = Runtime.getRuntime().availableProcessors();
        return Math.max(4, Math.min(8, cores > 2 ? cores - 2 : cores));
    }

    private static boolean isHyMt2(String modelId) {
        return AppPrefs.OFFLINE_HY_MT2_1_8B.equals(modelId);
    }

    private static String shortModelName(String modelId) {
        if (AppPrefs.OFFLINE_HY_MT2_1_8B.equals(modelId)) return "Hy-MT2 1.8B";
        if (AppPrefs.OFFLINE_QWEN3_1_7B_INT8.equals(modelId)) return "Qwen3 1.7B INT8";
        if (AppPrefs.OFFLINE_QWEN3_0_6B_INT8.equals(modelId)) return "Qwen3 0.6B INT8";
        if (AppPrefs.OFFLINE_QWEN35_0_8B.equals(modelId)) return "Qwen3 0.6B GPU";
        return "Qwen3 1.7B GPU";
    }

    /** Preloads the engine and prefills the Qwen3 system prompt in the background so page 1 has zero cold start. */
    public void prewarmAsync(final String modelId, final String backendPref, final String targetLang, final StatusListener statusListener) {
        if (modelId == null || AppPrefs.OFFLINE_MLKIT_FAST.equals(modelId)) return;
        owner.execute(() -> {
            try {
                Engine eng = ensureEngineLocked(modelId, backendPref, statusListener);
                if (!isHyMt2(modelId)) {
                    ensureTemplateLocked(eng, targetLang);
                }
                if (statusListener != null) {
                    statusListener.onStatus(shortModelName(modelId) + " warm on " + activeBackendName + " — ready!");
                }
            } catch (Throwable t) {
                android.util.Log.w("MangaTranslate", "Prewarm skipped/failed for " + modelId, t);
            }
        });
    }

    private Engine ensureEngineLocked(String modelId, String backendPref, StatusListener statusListener) {
        String effectivePref = (AppPrefs.BACKEND_GPU_AUTO.equals(backendPref) && !gpuDisabledForSession)
                ? AppPrefs.BACKEND_GPU_AUTO
                : AppPrefs.BACKEND_CPU;
        if (engine != null && modelId.equals(loadedModelId) && effectivePref.equals(loadedBackendPref)) {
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
            String targetName = AppPrefs.BACKEND_GPU_AUTO.equals(effectivePref) ? "GPU" : "CPU";
            statusListener.onStatus("Loading " + spec.displayName + " on " + targetName + "...");
        }

        File cacheDirFile = new File(appCtx.getCacheDir(), "litertlm_cache");
        if (!cacheDirFile.exists()) cacheDirFile.mkdirs();
        String cacheDir = cacheDirFile.getAbsolutePath();

        Engine created = null;
        Throwable gpuErr = null;
        if (AppPrefs.BACKEND_GPU_AUTO.equals(effectivePref)) {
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
                gpuDisabledForSession = true;
                android.util.Log.w("MangaTranslate", "LiteRT-LM GPU init failed, falling back to CPU", t);
                created = null;
            }
        }

        if (created == null) {
            try {
                EngineConfig cpuCfg = new EngineConfig(
                        modelFile.getAbsolutePath(),
                        new Backend.CPU(optimalCpuThreads(), null),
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
        loadedBackendPref = "GPU".equals(activeBackendName) ? AppPrefs.BACKEND_GPU_AUTO : AppPrefs.BACKEND_CPU;
        return engine;
    }

    private void closeTemplateLocked() {
        if (templateConv != null) {
            Conversation toClose = templateConv;
            templateConv = null;
            templateTargetLang = null;
            try { toClose.close(); } catch (Throwable ignored) {}
        }
    }

    private void closeEngineLocked() {
        closeTemplateLocked();
        if (engine != null) {
            Engine toClose = engine;
            engine = null;
            loadedModelId = null;
            loadedBackendPref = null;
            try { toClose.close(); } catch (Throwable ignored) {}
        }
    }

    /** Prefills the Qwen3 system prompt ONCE into a template Conversation; pages clone it for near-0ms prefix reuse. */
    private Conversation ensureTemplateLocked(Engine eng, String targetLang) {
        String lang = targetLang != null ? targetLang.trim() : "English";
        if (templateConv != null && lang.equals(templateTargetLang)) {
            return templateConv;
        }
        closeTemplateLocked();
        try {
            String sysPrompt = OfflineTextParser.buildSystemInstruction(lang);
            Map<String, Object> extraCtx = Collections.singletonMap("enable_thinking", Boolean.FALSE);
            ConversationConfig tplCfg = new ConversationConfig(
                    Contents.Companion.of(sysPrompt),
                    Collections.emptyList(),
                    Collections.emptyList(),
                    new SamplerConfig(20, 0.95, 0.35, 0),
                    false,
                    Collections.emptyList(),
                    extraCtx,
                    null,
                    true,
                    1024,
                    new ThinkingConfig(false, 0)
            );
            templateConv = eng.createConversation(tplCfg);
            templateTargetLang = lang;
            return templateConv;
        } catch (Throwable t) {
            android.util.Log.w("MangaTranslate", "Template prefill unavailable, using direct conversation", t);
            templateConv = null;
            templateTargetLang = null;
            return null;
        }
    }

    private Message runSingleInference(
            Engine eng,
            String modelId,
            String targetLang,
            List<String> origLines
    ) {
        if (isHyMt2(modelId)) {
            // Tencent Hy-MT2-1.8B expects one single user message with no system role and a fresh conversation every turn.
            String prompt = OfflineTextParser.buildHyMt2Prompt(origLines, targetLang);
            ConversationConfig hyCfg = new ConversationConfig(
                    null,
                    Collections.emptyList(),
                    Collections.emptyList(),
                    new SamplerConfig(20, 0.95, 0.25, 0),
                    false,
                    Collections.emptyList(),
                    Collections.emptyMap(),
                    null,
                    false,
                    1024,
                    null
            );
            try (Conversation conv = eng.createConversation(hyCfg)) {
                return conv.sendMessage(prompt);
            }
        }

        String sysPrompt = OfflineTextParser.buildSystemInstruction(targetLang);
        String userPrompt = OfflineTextParser.buildBatchPrompt(origLines, targetLang);
        Map<String, Object> extraCtx = Collections.singletonMap("enable_thinking", Boolean.FALSE);

        // Fast path: clone prefilled system-prompt KV cache to skip re-prefilling on every page.
        Conversation tpl = ensureTemplateLocked(eng, targetLang);
        if (tpl != null) {
            try (Conversation cloned = tpl.clone()) {
                return cloned.sendMessage(userPrompt, extraCtx);
            } catch (Throwable cloneErr) {
                android.util.Log.w("MangaTranslate", "Conversation.clone() failed; falling back to fresh conversation", cloneErr);
                closeTemplateLocked();
            }
        }

        ConversationConfig convCfg = new ConversationConfig(
                Contents.Companion.of(sysPrompt),
                Collections.emptyList(),
                Collections.emptyList(),
                new SamplerConfig(20, 0.95, 0.35, 0),
                false,
                Collections.emptyList(),
                extraCtx,
                null,
                false,
                1024,
                new ThinkingConfig(false, 0)
        );
        try (Conversation conv = eng.createConversation(convCfg)) {
            return conv.sendMessage(userPrompt, extraCtx);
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

                Message msg;
                try {
                    msg = runSingleInference(eng, modelId, targetLang, origLines);
                } catch (Throwable t) {
                    // LiteRT-LM Issue #1860: Engine.initialize() can succeed on GPU even when OpenCL is unavailable,
                    // failing only on the first sendMessage(). Automatically switch to CPU once and retry!
                    if ("GPU".equals(activeBackendName)) {
                        android.util.Log.w("MangaTranslate", "LiteRT-LM GPU inference failed — retrying on CPU", t);
                        String gpuMsg = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                        closeEngineLocked();
                        gpuDisabledForSession = true;
                        if (statusListener != null) {
                            statusListener.onStatus("GPU failed — switching to CPU...");
                        }
                        eng = ensureEngineLocked(modelId, AppPrefs.BACKEND_CPU, statusListener);
                        try {
                            msg = runSingleInference(eng, modelId, targetLang, origLines);
                        } catch (Throwable cpuErr) {
                            android.util.Log.e("MangaTranslate", "LiteRT-LM CPU retry inference failed", cpuErr);
                            String cpuMsg = cpuErr.getMessage() != null ? cpuErr.getMessage() : cpuErr.getClass().getSimpleName();
                            throw new IllegalStateException("Offline LLM inference failed (GPU: " + gpuMsg + " | CPU: " + cpuMsg + ")");
                        }
                    } else {
                        android.util.Log.e("MangaTranslate", "LiteRT-LM inference failed", t);
                        throw new IllegalStateException("Offline LLM inference failed (" + activeBackendName + "): "
                                + (t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName()));
                    }
                }

                String rawReply = extractText(msg);
                String[] parsed = OfflineTextParser.parseNumberedTranslations(rawReply, ocrBlocks.size());
                List<MangaBlock> out = new ArrayList<>(ocrBlocks.size());
                int llmHits = 0;
                int fallbackCount = 0;
                String targetCode = FreeTranslateBatcher.targetLangCode(targetLang);
                for (int i = 0; i < ocrBlocks.size(); i++) {
                    MangaBlock b = ocrBlocks.get(i);
                    String normOrig = OfflineTextParser.normalizeOcrText(b.orig);
                    String translated = parsed[i];
                    String srcCode = (b.lang != null && !b.lang.isEmpty() && !"auto".equals(b.lang))
                            ? b.lang : "";
                    boolean sameLang = !srcCode.isEmpty() && srcCode.equalsIgnoreCase(targetCode);
                    boolean echoedSource = translated != null && !sameLang
                            && normOrig.length() >= 3 && translated.trim().equalsIgnoreCase(normOrig);
                    if (translated != null && !translated.trim().isEmpty() && !echoedSource) {
                        llmHits++;
                    } else {
                        String bestFallback = null;
                        if (fallback != null) {
                            try {
                                String ml = fallback.translateSingle(b.orig, b.lang, targetLang, false);
                                if (ml != null && !ml.trim().isEmpty() && !ml.trim().equalsIgnoreCase(normOrig)) {
                                    bestFallback = ml;
                                    fallbackCount++;
                                }
                            } catch (Exception ignored) {}
                        }
                        if (bestFallback != null) {
                            translated = bestFallback;
                        } else if (translated != null && !translated.trim().isEmpty() && sameLang) {
                            llmHits++;
                        } else if (translated == null || translated.trim().isEmpty()) {
                            translated = b.orig;
                        }
                    }
                    out.add(new MangaBlock(b.yMin, b.xMin, b.yMax, b.xMax, b.orig, translated.trim(), b.lang, b.shape, b.bgColor, b.textColor));
                }

                if (llmHits == 0 && fallbackCount == 0) {
                    String preview = OfflineTextParser.stripThinking(rawReply).replaceAll("\\s+", " ").trim();
                    if (preview.length() > 90) preview = preview.substring(0, 90) + "...";
                    String channelInfo = describeChannels(msg);
                    throw new IllegalStateException("Offline LLM (" + activeBackendName + ") returned untranslated/unparseable reply for "
                            + targetLang + (preview.isEmpty() ? " (empty output" + channelInfo + ")" : ": " + preview));
                }

                String label = "Offline " + shortModelName(modelId) + " (" + activeBackendName + ")"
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

    private static String describeChannels(Message msg) {
        if (msg == null || msg.getChannels() == null || msg.getChannels().isEmpty()) return "";
        StringBuilder sb = new StringBuilder(", channels=");
        boolean first = true;
        for (Map.Entry<String, String> e : msg.getChannels().entrySet()) {
            if (!first) sb.append(",");
            first = false;
            sb.append(e.getKey()).append(":").append(e.getValue() != null ? e.getValue().length() : 0);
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
