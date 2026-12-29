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

    /** Returns the ML Kit language tag or null if ML Kit Translate does not support the language (e.g. Malayalam, Punjabi, Odia, Nepali). */
    public static String toMlKitCode(String codeOrName) {
        if (codeOrName == null) return null;
        String k = codeOrName.trim().toLowerCase();
        switch (k) {
            case "zh": case "zh-cn": case "zh-tw":
            case "chinese": case "chinese (simplified)": case "chinese (traditional)":
                return TranslateLanguage.CHINESE;
            case "tl": case "filipino": case "tagalog":
                return TranslateLanguage.TAGALOG;
            case "he": case "iw": case "hebrew":
                return TranslateLanguage.HEBREW;
            case "fa": case "persian": case "farsi":
                return TranslateLanguage.PERSIAN;
            case "ur": case "urdu":
                return TranslateLanguage.URDU;
            case "no": case "nb": case "norwegian":
                return TranslateLanguage.NORWEGIAN;
            case "uk": case "ukrainian":
                return TranslateLanguage.UKRAINIAN;
            case "ml": case "malayalam":
            case "pa": case "punjabi":
            case "or": case "odia":
            case "ne": case "nepali":
                return null;
            default: {
                String tag = FreeTranslateBatcher.targetLangCode(codeOrName);
                // Guard against FreeTranslateBatcher defaulting unknown names to "en".
                if ("en".equals(tag) && !"en".equals(k) && !"english".equals(k)) {
                    return TranslateLanguage.fromLanguageTag(k);
                }
                if ("zh-CN".equals(tag) || "zh-TW".equals(tag)) {
                    return TranslateLanguage.CHINESE;
                }
                return TranslateLanguage.fromLanguageTag(tag);
            }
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
        return Tasks.await(t.translate(OfflineTextParser.normalizeOcrText(text)), 20, TimeUnit.SECONDS);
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

        // Verify at least one usable source pack is downloaded (including "en" fallback for Latin/auto text).
        if (!ocrBlocks.isEmpty()) {
            boolean anySourceReady = false;
            String missingSample = null;
            for (MangaBlock b : ocrBlocks) {
                String src = resolveUsableSrc(b.lang, b.orig, tgt, downloaded);
                if (src != null && (src.equals(tgt) || downloaded.contains(src))) {
                    anySourceReady = true;
                    break;
                }
                if (missingSample == null) {
                    String rawCode = toMlKitCode(b.lang);
                    if (rawCode != null) missingSample = rawCode.toUpperCase();
                }
            }
            if (!anySourceReady && missingSample != null) {
                throw new IllegalStateException("Missing ML Kit offline pack for " + missingSample + " → " + tgt.toUpperCase() + ". Download packs in Settings → Offline AI.");
            }
        }

        List<MangaBlock> out = new ArrayList<>(ocrBlocks.size());
        int attempted = 0;
        int succeeded = 0;
        Throwable lastErr = null;
        for (MangaBlock b : ocrBlocks) {
            String src = resolveUsableSrc(b.lang, b.orig, tgt, downloaded);
            String translated = b.orig;
            if (src != null && !src.equals(tgt) && downloaded.contains(src) && downloaded.contains(tgt)) {
                attempted++;
                try {
                    String cand = translateSingle(b.orig, src, tgt, false);
                    boolean bad = OfflineTextParser.isEffectivelyUnchanged(b.orig, cand)
                            || OfflineTextParser.isWrongTargetScript(cand, targetLangName);
                    if (bad && !"en".equals(src) && !"en".equals(tgt)
                            && downloaded.contains("en") && looksLatin(b.orig)) {
                        String enRetry = translateSingle(b.orig, "en", tgt, false);
                        if (!OfflineTextParser.isEffectivelyUnchanged(b.orig, enRetry)
                                && !OfflineTextParser.isWrongTargetScript(enRetry, targetLangName)) {
                            cand = enRetry;
                            bad = false;
                        }
                    }
                    translated = cand;
                    if (!bad || OfflineTextParser.isShortAcronymOrNumber(b.orig)) {
                        succeeded++;
                    }
                } catch (Throwable t) {
                    lastErr = t;
                    android.util.Log.e("MangaTranslate", "ML Kit translate failed (" + src + "->" + tgt + ")", t);
                    translated = b.orig;
                }
            }
            out.add(new MangaBlock(b.yMin, b.xMin, b.yMax, b.xMax, b.orig, translated, b.lang, b.shape, b.bgColor, b.textColor));
        }
        if (attempted > 0 && succeeded == 0) {
            if (lastErr != null) {
                String reason = lastErr.getMessage() != null ? lastErr.getMessage() : lastErr.getClass().getSimpleName();
                throw new IllegalStateException("ML Kit offline translation failed: " + reason);
            }
            throw new IllegalStateException("ML Kit returned untranslated text for " + targetLangName + " — verify source/target packs or switch to Hy-MT3 Offline AI.");
        }
        return out;
    }

    /** Picks b.lang when its pack is installed, or falls back to an installed Latin pack (preferring "en") for auto/misclassified bubbles. */
    private static String resolveUsableSrc(String rawLang, String orig, String tgtMlKit, Set<String> downloaded) {
        String direct = toMlKitCode(rawLang);
        if (direct != null && (direct.equals(tgtMlKit) || downloaded.contains(direct))) {
            return direct;
        }
        if (looksLatin(orig)) {
            if (!"en".equals(tgtMlKit) && downloaded.contains("en")) {
                return "en";
            }
            String singleLatin = null;
            int latinMatches = 0;
            for (String code : downloaded) {
                if (!code.equals(tgtMlKit) && OfflineTextParser.isLatinSourceLang(code)) {
                    singleLatin = code;
                    latinMatches++;
                }
            }
            if (latinMatches == 1) return singleLatin;
        }
        return direct;
    }

    private static boolean looksLatin(String s) {
        if (s == null) return false;
        int latin = 0;
        int letters = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (Character.isLetter(ch)) {
                letters++;
                if ((ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') || (ch >= 0x00C0 && ch <= 0x024F)) {
                    latin++;
                }
            }
        }
        return letters > 0 && latin * 2 >= letters;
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
                    10, TimeUnit.SECONDS
            );
            for (TranslateRemoteModel m : models) {
                out.add(m.getLanguage());
            }
        } catch (Throwable t) {
            android.util.Log.w("MangaTranslate", "Failed querying downloaded ML Kit models", t);
        }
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
