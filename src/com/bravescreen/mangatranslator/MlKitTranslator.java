package com.bravescreen.mangatranslator;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.TranslateRemoteModel;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Fast on-device ML Kit Translate wrapper (~30 MB per language pack, 100% offline once downloaded).
 * Serves both as the lightweight "ML Kit Only" mode and as a per-line fallback when the ~1 GB
 * offline LLM isn't downloaded yet or drops a single bubble index.
 */
public final class MlKitTranslator {
    public interface ProgressCallback {
        void onProgress(String message);
    }

    private final Map<String, Translator> cache = new HashMap<>();

    /** Returns the ML Kit language tag or null if ML Kit Translate does not support the language (e.g. Malayalam). */
    public static String toMlKitCode(String codeOrName) {
        if (codeOrName == null) return null;
        String k = codeOrName.trim().toLowerCase();
        switch (k) {
            case "ja": case "japanese": return TranslateLanguage.JAPANESE;
            case "ko": case "korean": return TranslateLanguage.KOREAN;
            case "zh": case "zh-cn": case "zh-tw": case "chinese": return TranslateLanguage.CHINESE;
            case "fr": case "french": return TranslateLanguage.FRENCH;
            case "es": case "spanish": return TranslateLanguage.SPANISH;
            case "it": case "italian": return TranslateLanguage.ITALIAN;
            case "pt": case "portuguese": return TranslateLanguage.PORTUGUESE;
            case "th": case "thai": return TranslateLanguage.THAI;
            case "id": case "indonesian": return TranslateLanguage.INDONESIAN;
            case "vi": case "vietnamese": return TranslateLanguage.VIETNAMESE;
            case "ru": case "russian": return TranslateLanguage.RUSSIAN;
            case "hi": case "hindi": return TranslateLanguage.HINDI;
            case "bn": case "bengali": return TranslateLanguage.BENGALI;
            case "te": case "telugu": return TranslateLanguage.TELUGU;
            case "mr": case "marathi": return TranslateLanguage.MARATHI;
            case "ta": case "tamil": return TranslateLanguage.TAMIL;
            case "gu": case "gujarati": return TranslateLanguage.GUJARATI;
            case "kn": case "kannada": return TranslateLanguage.KANNADA;
            case "de": case "german": return TranslateLanguage.GERMAN;
            case "ar": case "arabic": return TranslateLanguage.ARABIC;
            case "en": case "english": return TranslateLanguage.ENGLISH;
            default:
                return TranslateLanguage.fromLanguageTag(k);
        }
    }

    public static boolean isSupported(String codeOrName) {
        return toMlKitCode(codeOrName) != null;
    }

    private synchronized Translator getClient(String srcMlKit, String tgtMlKit) {
        String key = srcMlKit + "->" + tgtMlKit;
        Translator t = cache.get(key);
        if (t == null) {
            TranslatorOptions opts = new TranslatorOptions.Builder()
                    .setSourceLanguage(srcMlKit)
                    .setTargetLanguage(tgtMlKit)
                    .build();
            t = Translation.getClient(opts);
            cache.put(key, t);
        }
        return t;
    }

    public String translateSingle(String text, String srcCode, String targetLangName, boolean allowDownload) throws Exception {
        if (text == null || text.trim().isEmpty()) return "";
        String src = toMlKitCode(srcCode);
        String tgt = toMlKitCode(targetLangName);
        if (src == null || tgt == null) return text;
        if (src.equals(tgt)) return text;

        Translator t = getClient(src, tgt);
        if (allowDownload) {
            Tasks.await(t.downloadModelIfNeeded(new DownloadConditions.Builder().build()), 90, TimeUnit.SECONDS);
        }
        return Tasks.await(t.translate(OfflineTextParser.normalizeOcrText(text)), 8, TimeUnit.SECONDS);
    }

    public List<MangaBlock> translateBlocks(List<MangaBlock> ocrBlocks, String targetLangName) throws Exception {
        String tgt = toMlKitCode(targetLangName);
        if (tgt == null) {
            throw new IllegalStateException("ML Kit offline packs do not support " + targetLangName + " — use Qwen3 Offline AI, Online Free, or Vision AI.");
        }
        Set<String> downloaded = getDownloadedCodes();
        if (!ocrBlocks.isEmpty() && !downloaded.contains(tgt)) {
            throw new IllegalStateException("Missing ML Kit offline pack for " + targetLangName + " (" + tgt.toUpperCase() + "). Download it in Settings → Offline AI.");
        }

        // Verify at least one source pack on the page is downloaded so raw OCR text is never cached as translated.
        if (!ocrBlocks.isEmpty()) {
            boolean anySourceReady = false;
            String missingSample = null;
            for (MangaBlock b : ocrBlocks) {
                String src = toMlKitCode(b.lang);
                if (src != null && (src.equals(tgt) || downloaded.contains(src))) {
                    anySourceReady = true;
                    break;
                }
                if (missingSample == null && src != null) missingSample = src.toUpperCase();
            }
            if (!anySourceReady && missingSample != null) {
                throw new IllegalStateException("Missing ML Kit offline pack for " + missingSample + " → " + tgt.toUpperCase() + ". Download packs in Settings → Offline AI.");
            }
        }

        List<MangaBlock> out = new ArrayList<>(ocrBlocks.size());
        for (MangaBlock b : ocrBlocks) {
            String src = toMlKitCode(b.lang);
            String translated = b.orig;
            if (src != null && !src.equals(tgt) && downloaded.contains(src) && downloaded.contains(tgt)) {
                try {
                    translated = translateSingle(b.orig, src, tgt, false);
                } catch (Exception ignored) {
                    translated = b.orig;
                }
            }
            out.add(new MangaBlock(b.yMin, b.xMin, b.yMax, b.xMax, b.orig, translated, b.lang, b.shape, b.bgColor, b.textColor));
        }
        return out;
    }

    /** Downloads all selected source packs + target pack (~30 MB each) so fast offline fallback is ready. */
    public static void downloadPacks(List<String> srcLangs, String targetLangName, ProgressCallback cb) throws Exception {
        String tgtCode = toMlKitCode(targetLangName);
        if (tgtCode == null) {
            throw new IllegalStateException("ML Kit does not support target language: " + targetLangName + " (use Qwen3 Offline AI or Vision AI).");
        }
        RemoteModelManager mgr = RemoteModelManager.getInstance();
        Set<String> needed = new HashSet<>();
        needed.add(tgtCode);
        if (srcLangs != null) {
            for (String s : srcLangs) {
                String c = toMlKitCode(s);
                if (c != null) needed.add(c);
            }
        }
        DownloadConditions cond = new DownloadConditions.Builder().build();
        int idx = 0;
        for (String code : needed) {
            idx++;
            if (cb != null) cb.onProgress("Downloading ML Kit pack " + idx + "/" + needed.size() + " (" + code.toUpperCase() + ")...");
            TranslateRemoteModel model = new TranslateRemoteModel.Builder(code).build();
            Tasks.await(mgr.download(model, cond), 120, TimeUnit.SECONDS);
        }
    }

    public static Set<String> getDownloadedCodes() {
        Set<String> out = new HashSet<>();
        try {
            Set<TranslateRemoteModel> models = Tasks.await(
                    RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel.class),
                    5, TimeUnit.SECONDS
            );
            for (TranslateRemoteModel m : models) {
                out.add(m.getLanguage());
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static void deleteAllPacks() {
        try {
            RemoteModelManager mgr = RemoteModelManager.getInstance();
            Set<TranslateRemoteModel> models = Tasks.await(
                    mgr.getDownloadedModels(TranslateRemoteModel.class), 5, TimeUnit.SECONDS
            );
            for (TranslateRemoteModel m : models) {
                Tasks.await(mgr.deleteDownloadedModel(m), 10, TimeUnit.SECONDS);
            }
        } catch (Throwable ignored) {}
    }

    public synchronized void close() {
        for (Translator t : cache.values()) {
            try { t.close(); } catch (Exception ignored) {}
        }
        cache.clear();
    }
}
