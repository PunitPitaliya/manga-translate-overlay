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
import com.google.ai.edge.litertlm.MessageCallback;
import com.google.ai.edge.litertlm.SamplerConfig;
import com.google.ai.edge.litertlm.ThinkingConfig;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Single-thread-owned wrapper around Google AI Edge LiteRT-LM 0.21.0 for natural,
 * fast offline manga localization using Hy-MT3 1.8B (102 languages, Universal INT8),
 * Hy-MT2 1.8B, or Qwen3 models.
 *
 * Tuned for 8 GB physical RAM / big.LITTLE Snapdragon phones (e.g. Snapdragon 870 / Adreno 650):
 * - Streams completed [N] bubbles live via sendMessageAsync() so bubble [1] paints immediately
 * - Dynamic per-page maxOutputTokens cap (128..768) stops runaway repetition & shrinks KV cost
 * - Near-greedy SamplerConfig (topK=1/temp=0.0 for Hy-MT, topK=4/temp=0.08 for Qwen3)
 * - Caps CPU fallback at 4 threads on 8-core big.LITTLE SoCs to stay on performance cores
 * - Isolates compiled shader/CPU caches per model+backend so stale ~750 MB caches delete cleanly
 * - Retries on CPU automatically on BOTH initialize() and first inference (LiteRT-LM #1860)
 */
public final class LocalLlmTranslator {
    private static final long STREAM_TIMEOUT_SECONDS = 65L;

    public interface StatusListener {
        void onStatus(String message);
    }

    public interface StreamListener {
        void onPartialLines(String[] completedLines, int completedCount, String backendName);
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

    /** Caps CPU fallback at 4 threads on 8-core big.LITTLE SoCs (e.g. Snapdragon 870) to avoid stalling on efficiency cores. */
    private static int optimalCpuThreads() {
        int cores = Runtime.getRuntime().availableProcessors();
        if (cores >= 6) return 4;
        return Math.max(2, cores > 1 ? cores - 1 : 1);
    }

    private static boolean isHyMt3(String modelId) {
        return AppPrefs.OFFLINE_HY_MT3_1_8B.equals(modelId);
    }

    private static boolean isHyMt(String modelId) {
        return AppPrefs.OFFLINE_HY_MT3_1_8B.equals(modelId)
                || AppPrefs.OFFLINE_HY_MT2_1_8B.equals(modelId);
    }

    private static String shortModelName(String modelId) {
        if (AppPrefs.OFFLINE_HY_MT3_1_8B.equals(modelId)) return "Hy-MT3 1.8B";
        if (AppPrefs.OFFLINE_HY_MT2_1_8B.equals(modelId)) return "Hy-MT2 1.8B";
        if (AppPrefs.OFFLINE_QWEN3_1_7B_INT8.equals(modelId)) return "Qwen3 1.7B INT8";
        if (AppPrefs.OFFLINE_QWEN3_0_6B_INT8.equals(modelId)) return "Qwen3 0.6B INT8";
        if (AppPrefs.OFFLINE_QWEN35_0_8B.equals(modelId)) return "Qwen3 0.6B GPU";
        return "Qwen3 1.7B GPU";
    }

    private static SamplerConfig samplerFor(String modelId) {
        // Greedy decoding (topK=1, temp=0.0) matches Hy-MT3's verified Android benchmarks and cuts Hindi/English mixing.
        if (isHyMt(modelId)) {
            return new SamplerConfig(1, 0.90, 0.0, 0);
        }
        return new SamplerConfig(4, 0.90, 0.08, 0);
    }

    /**
     * One-shot background shader/weight cache compilation right after model download finishes.
     * Opens, initializes, and immediately closes the engine so setup UI never retains ~2 GB of RAM.
     */
    public static void precompileOnceAsync(final Context ctx, final String modelId, final String backendPref, final StatusListener statusListener) {
        if (ctx == null || modelId == null || AppPrefs.OFFLINE_MLKIT_FAST.equals(modelId)) return;
        final Context app = ctx.getApplicationContext();
        Thread t = new Thread(() -> {
            Engine tmp = null;
            try {
                OfflineModelManager.ModelSpec spec = OfflineModelManager.getSpec(modelId);
                if (spec == null) return;
                File modelFile = OfflineModelManager.getModelFile(app, spec);
                if (!modelFile.exists() || modelFile.length() != spec.sizeBytes) return;
                boolean tryGpu = AppPrefs.BACKEND_GPU_AUTO.equals(backendPref);
                String targetName = tryGpu ? "GPU" : "CPU";
                if (statusListener != null) {
                    statusListener.onStatus("Pre-compiling " + spec.displayName + " (" + targetName + " cache)...");
                }
                File cacheDir = OfflineModelManager.cacheDirFor(app, modelId, targetName);
                Backend backend = tryGpu ? new Backend.GPU() : new Backend.CPU(optimalCpuThreads(), null);
                try {
                    tmp = new Engine(new EngineConfig(
                            modelFile.getAbsolutePath(), backend, null, null, 2048, null, cacheDir.getAbsolutePath()));
                    tmp.initialize();
                } catch (Throwable gpuErr) {
                    if (tmp != null) {
                        try { tmp.close(); } catch (Throwable ignored) {}
                        tmp = null;
                    }
                    if (!tryGpu) throw gpuErr;
                    targetName = "CPU";
                    File cpuCache = OfflineModelManager.cacheDirFor(app, modelId, "CPU");
                    tmp = new Engine(new EngineConfig(
                            modelFile.getAbsolutePath(), new Backend.CPU(optimalCpuThreads(), null),
                            null, null, 2048, null, cpuCache.getAbsolutePath()));
                    tmp.initialize();
                }
                if (statusListener != null) {
                    statusListener.onStatus(spec.displayName + " ready (" + targetName + " cache compiled)!");
                }
            } catch (Throwable err) {
                android.util.Log.w("MangaTranslate", "Post-download precompile skipped", err);
            } finally {
                if (tmp != null) {
                    try { tmp.close(); } catch (Throwable ignored) {}
                }
            }
        }, "LiteRtPrecompile");
        t.setDaemon(true);
        t.start();
    }

    /** Preloads the engine and prefills the Qwen3 system prompt in the background so page 1 has zero cold start. */
    public void prewarmAsync(final String modelId, final String backendPref, final String targetLang, final StatusListener statusListener) {
        if (modelId == null || AppPrefs.OFFLINE_MLKIT_FAST.equals(modelId)) return;
        owner.execute(() -> {
            try {
                Engine eng = ensureEngineLocked(modelId, backendPref, statusListener);
                if (!isHyMt(modelId)) {
                    ensureTemplateLocked(eng, modelId, targetLang);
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

        Engine created = null;
        Throwable gpuErr = null;
        if (AppPrefs.BACKEND_GPU_AUTO.equals(effectivePref)) {
            try {
                File gpuCache = OfflineModelManager.cacheDirFor(appCtx, modelId, "GPU");
                EngineConfig gpuCfg = new EngineConfig(
                        modelFile.getAbsolutePath(),
                        new Backend.GPU(),
                        null,
                        null,
                        2048,
                        null,
                        gpuCache.getAbsolutePath()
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
                File cpuCache = OfflineModelManager.cacheDirFor(appCtx, modelId, "CPU");
                EngineConfig cpuCfg = new EngineConfig(
                        modelFile.getAbsolutePath(),
                        new Backend.CPU(optimalCpuThreads(), null),
                        null,
                        null,
                        2048,
                        null,
                        cpuCache.getAbsolutePath()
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
    private Conversation ensureTemplateLocked(Engine eng, String modelId, String targetLang) {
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
                    samplerFor(modelId),
                    false,
                    Collections.emptyList(),
                    extraCtx,
                    null,
                    true,
                    768,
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

    private static final class StreamOutput {
        final String text;
        final String channelSummary;

        StreamOutput(String text, String channelSummary) {
            this.text = text;
            this.channelSummary = channelSummary;
        }
    }

    private StreamOutput runSingleInference(
            Engine eng,
            String modelId,
            String targetLang,
            List<String> origLines,
            List<String> srcCodes,
            StreamListener streamListener
    ) throws Exception {
        int maxOutTokens = OfflineTextParser.estimateMaxOutputTokens(origLines, targetLang);
        if (isHyMt(modelId)) {
            // Tencent Hy-MT2/Hy-MT3 expect one single user message with no system role and a fresh conversation per page.
            String prompt;
            if (origLines.size() == 1) {
                String sc = (srcCodes != null && !srcCodes.isEmpty()) ? srcCodes.get(0) : "auto";
                prompt = OfflineTextParser.buildSingleBubblePrompt(origLines.get(0), sc, targetLang, isHyMt3(modelId));
            } else {
                prompt = isHyMt3(modelId)
                        ? OfflineTextParser.buildHyMt3Prompt(origLines, targetLang)
                        : OfflineTextParser.buildHyMt2Prompt(origLines, targetLang);
            }
            ConversationConfig hyCfg = new ConversationConfig(
                    null,
                    Collections.emptyList(),
                    Collections.emptyList(),
                    samplerFor(modelId),
                    false,
                    Collections.emptyList(),
                    Collections.emptyMap(),
                    null,
                    false,
                    maxOutTokens,
                    null
            );
            try (Conversation conv = eng.createConversation(hyCfg)) {
                return streamConversation(conv, prompt, Collections.emptyMap(), maxOutTokens, origLines.size(), streamListener);
            }
        }

        String sysPrompt = OfflineTextParser.buildSystemInstruction(targetLang);
        String userPrompt;
        if (origLines.size() == 1) {
            String sc = (srcCodes != null && !srcCodes.isEmpty()) ? srcCodes.get(0) : "auto";
            userPrompt = OfflineTextParser.buildSingleBubblePrompt(origLines.get(0), sc, targetLang, false);
        } else {
            userPrompt = OfflineTextParser.buildBatchPrompt(origLines, targetLang);
        }
        Map<String, Object> extraCtx = Collections.singletonMap("enable_thinking", Boolean.FALSE);

        // Fast path: clone prefilled system-prompt KV cache to skip re-prefilling on every page.
        Conversation tpl = ensureTemplateLocked(eng, modelId, targetLang);
        if (tpl != null) {
            try (Conversation cloned = tpl.clone()) {
                return streamConversation(cloned, userPrompt, extraCtx, maxOutTokens, origLines.size(), streamListener);
            } catch (Throwable cloneErr) {
                android.util.Log.w("MangaTranslate", "Conversation.clone() failed; falling back to fresh conversation", cloneErr);
                closeTemplateLocked();
            }
        }

        ConversationConfig convCfg = new ConversationConfig(
                Contents.Companion.of(sysPrompt),
                Collections.emptyList(),
                Collections.emptyList(),
                samplerFor(modelId),
                false,
                Collections.emptyList(),
                extraCtx,
                null,
                false,
                maxOutTokens,
                new ThinkingConfig(false, 0)
        );
        try (Conversation conv = eng.createConversation(convCfg)) {
            return streamConversation(conv, userPrompt, extraCtx, maxOutTokens, origLines.size(), streamListener);
        }
    }

    private String retrySingleBubbleWithLlm(Engine eng, String modelId, String orig, String srcCode, String targetLang) {
        try {
            String prompt = OfflineTextParser.buildSingleBubblePrompt(orig, srcCode, targetLang, isHyMt3(modelId));
            int cap = 128;
            ConversationConfig cfg = new ConversationConfig(
                    isHyMt(modelId) ? null : Contents.Companion.of(OfflineTextParser.buildSystemInstruction(targetLang)),
                    Collections.emptyList(),
                    Collections.emptyList(),
                    new SamplerConfig(1, 0.90, 0.0, 0),
                    false,
                    Collections.emptyList(),
                    isHyMt(modelId) ? Collections.emptyMap() : Collections.singletonMap("enable_thinking", Boolean.FALSE),
                    null,
                    false,
                    cap,
                    isHyMt(modelId) ? null : new ThinkingConfig(false, 0)
            );
            try (Conversation conv = eng.createConversation(cfg)) {
                StreamOutput out = streamConversation(
                        conv, prompt,
                        isHyMt(modelId) ? Collections.emptyMap() : Collections.singletonMap("enable_thinking", Boolean.FALSE),
                        cap, 1, null);
                String[] parsed = OfflineTextParser.parseNumberedTranslations(out.text, 1);
                return parsed[0] != null ? parsed[0].trim() : null;
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    private StreamOutput streamConversation(
            Conversation conv,
            String prompt,
            Map<String, Object> extraCtx,
            int maxOutTokens,
            int expectedCount,
            StreamListener streamListener
    ) throws Exception {
        final StringBuilder fullText = new StringBuilder(Math.max(128, expectedCount * 48));
        final StringBuilder channelBuf = new StringBuilder();
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<Throwable> errorRef = new AtomicReference<>();
        final int[] lastEmittedCount = {0};
        final String backendLabel = activeBackendName;

        conv.sendMessageAsync(
                prompt,
                new MessageCallback() {
                    @Override
                    public void onMessage(Message message) {
                        String chunk = extractText(message);
                        if (!chunk.isEmpty()) {
                            synchronized (fullText) {
                                fullText.append(chunk);
                                if (streamListener != null && chunk.indexOf('\n') >= 0) {
                                    String[] completed = OfflineTextParser.parseCompletedNumberedLines(
                                            fullText.toString(), expectedCount);
                                    int cnt = 0;
                                    for (String s : completed) if (s != null && !s.isEmpty()) cnt++;
                                    if (cnt > lastEmittedCount[0]) {
                                        lastEmittedCount[0] = cnt;
                                        streamListener.onPartialLines(completed, cnt, backendLabel);
                                    }
                                }
                            }
                        }
                        if (channelBuf.length() == 0 && message != null && message.getChannels() != null && !message.getChannels().isEmpty()) {
                            synchronized (channelBuf) {
                                channelBuf.append(describeChannels(message));
                            }
                        }
                    }

                    @Override
                    public void onDone() {
                        done.countDown();
                    }

                    @Override
                    public void onError(Throwable throwable) {
                        errorRef.set(throwable);
                        done.countDown();
                    }
                },
                extraCtx,
                null,
                null,
                null,
                Integer.valueOf(maxOutTokens)
        );

        boolean finished = done.await(STREAM_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        if (!finished) {
            try { conv.cancelProcess(); } catch (Throwable ignored) {}
            throw new IllegalStateException("Offline LLM timed out after " + STREAM_TIMEOUT_SECONDS + "s");
        }
        Throwable err = errorRef.get();
        if (err != null) {
            if (err instanceof Exception) throw (Exception) err;
            throw new RuntimeException(err);
        }
        synchronized (fullText) {
            return new StreamOutput(fullText.toString(), channelBuf.toString());
        }
    }

    public TranslationResult translateBlocks(
            final List<MangaBlock> ocrBlocks,
            final String modelId,
            final String backendPref,
            final String targetLang,
            final MlKitTranslator fallback
    ) throws Exception {
        return translateBlocks(ocrBlocks, modelId, backendPref, targetLang, fallback, null, null);
    }

    public TranslationResult translateBlocks(
            final List<MangaBlock> ocrBlocks,
            final String modelId,
            final String backendPref,
            final String targetLang,
            final MlKitTranslator fallback,
            final StatusListener statusListener
    ) throws Exception {
        return translateBlocks(ocrBlocks, modelId, backendPref, targetLang, fallback, statusListener, null);
    }

    public TranslationResult translateBlocks(
            final List<MangaBlock> ocrBlocks,
            final String modelId,
            final String backendPref,
            final String targetLang,
            final MlKitTranslator fallback,
            final StatusListener statusListener,
            final StreamListener streamListener
    ) throws Exception {
        if (ocrBlocks == null || ocrBlocks.isEmpty()) {
            return new TranslationResult(new ArrayList<>(), "Offline LLM");
        }
        return owner.submit(new Callable<TranslationResult>() {
            @Override
            public TranslationResult call() throws Exception {
                Engine eng = ensureEngineLocked(modelId, backendPref, statusListener);
                List<String> origLines = new ArrayList<>(ocrBlocks.size());
                List<String> srcCodes = new ArrayList<>(ocrBlocks.size());
                for (MangaBlock b : ocrBlocks) {
                    origLines.add(b.orig);
                    srcCodes.add(b.lang);
                }

                StreamOutput output;
                try {
                    output = runSingleInference(eng, modelId, targetLang, origLines, srcCodes, streamListener);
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
                            output = runSingleInference(eng, modelId, targetLang, origLines, srcCodes, streamListener);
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

                String rawReply = output.text;
                String[] parsed = OfflineTextParser.parseNumberedTranslations(rawReply, ocrBlocks.size());
                List<MangaBlock> out = new ArrayList<>(ocrBlocks.size());
                int llmHits = 0;
                int fallbackCount = 0;
                int retryCount = 0;
                final int maxSingleRetries = 4;
                String targetCode = FreeTranslateBatcher.targetLangCode(targetLang);

                for (int i = 0; i < ocrBlocks.size(); i++) {
                    MangaBlock b = ocrBlocks.get(i);
                    String normOrig = OfflineTextParser.normalizeOcrText(b.orig);
                    String translated = parsed[i];
                    String srcCode = (b.lang != null && !b.lang.isEmpty() && !"auto".equals(b.lang))
                            ? b.lang : "";
                    boolean sameLang = !srcCode.isEmpty() && srcCode.equalsIgnoreCase(targetCode);
                    boolean shortSafe = OfflineTextParser.isShortAcronymOrNumber(normOrig);
                    boolean blank = translated == null || translated.trim().isEmpty();
                    boolean bad = blank || (!sameLang && !shortSafe
                            && (OfflineTextParser.isEffectivelyUnchanged(normOrig, translated)
                            || OfflineTextParser.isWrongTargetScript(translated, targetLang)));

                    if (!bad) {
                        llmHits++;
                    } else if (!sameLang && !shortSafe) {
                        // 1) Fast validated ML Kit fallback (~50ms if packs installed)
                        String bestFallback = null;
                        if (fallback != null) {
                            try {
                                String trySrc = !srcCode.isEmpty() ? srcCode : "en";
                                String ml = fallback.translateSingle(b.orig, trySrc, targetLang, false);
                                if (ml != null && !ml.trim().isEmpty()
                                        && !OfflineTextParser.isEffectivelyUnchanged(normOrig, ml)
                                        && !OfflineTextParser.isWrongTargetScript(ml, targetLang)) {
                                    bestFallback = ml;
                                    fallbackCount++;
                                } else if (!"en".equals(trySrc) && !"en".equalsIgnoreCase(targetCode)) {
                                    String mlEn = fallback.translateSingle(b.orig, "en", targetLang, false);
                                    if (mlEn != null && !mlEn.trim().isEmpty()
                                            && !OfflineTextParser.isEffectivelyUnchanged(normOrig, mlEn)
                                            && !OfflineTextParser.isWrongTargetScript(mlEn, targetLang)) {
                                        bestFallback = mlEn;
                                        fallbackCount++;
                                    }
                                }
                            } catch (Exception ignored) {}
                        }
                        if (bestFallback != null) {
                            translated = bestFallback;
                        } else if (ocrBlocks.size() > 1 && retryCount < maxSingleRetries) {
                            // 2) Targeted single-bubble greedy retry (marker-free prompt)
                            retryCount++;
                            String retryVal = retrySingleBubbleWithLlm(eng, modelId, b.orig, srcCode, targetLang);
                            if (retryVal != null && !retryVal.isEmpty()
                                    && !OfflineTextParser.isEffectivelyUnchanged(normOrig, retryVal)
                                    && !OfflineTextParser.isWrongTargetScript(retryVal, targetLang)) {
                                translated = retryVal;
                                llmHits++;
                            }
                        }
                        if (translated == null || translated.trim().isEmpty()) {
                            translated = b.orig;
                        }
                    } else if (blank) {
                        translated = b.orig;
                    } else {
                        llmHits++;
                    }
                    out.add(new MangaBlock(b.yMin, b.xMin, b.yMax, b.xMax, b.orig, translated.trim(), b.lang, b.shape, b.bgColor, b.textColor));
                }

                if (llmHits == 0 && fallbackCount == 0) {
                    String preview = OfflineTextParser.stripThinking(rawReply).replaceAll("\\s+", " ").trim();
                    if (preview.length() > 90) preview = preview.substring(0, 90) + "...";
                    throw new IllegalStateException("Offline LLM (" + activeBackendName + ") returned untranslated/wrong-script output for "
                            + targetLang + (preview.isEmpty() ? " (empty output" + output.channelSummary + ")" : ": " + preview));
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
