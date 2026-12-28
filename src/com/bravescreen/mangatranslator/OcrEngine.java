package com.bravescreen.mangatranslator;

import android.graphics.Bitmap;
import android.graphics.Rect;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions;
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Bundled on-device ML Kit Text Recognition v2 wrapper (100% offline, zero API key).
 * Runs only the script recognizers needed for the user's selected languages, merges
 * overlapping detections preferring CJK/Kana/Hangul over Latin noise, and outputs
 * normalized [0..1000] MangaBlocks ready for color sampling and translation.
 */
public final class OcrEngine {
    private TextRecognizer latinRecognizer;
    private TextRecognizer jaRecognizer;
    private TextRecognizer koRecognizer;
    private TextRecognizer zhRecognizer;

    private synchronized TextRecognizer getLatin() {
        if (latinRecognizer == null) {
            latinRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        }
        return latinRecognizer;
    }

    private synchronized TextRecognizer getJapanese() {
        if (jaRecognizer == null) {
            jaRecognizer = TextRecognition.getClient(new JapaneseTextRecognizerOptions.Builder().build());
        }
        return jaRecognizer;
    }

    private synchronized TextRecognizer getKorean() {
        if (koRecognizer == null) {
            koRecognizer = TextRecognition.getClient(new KoreanTextRecognizerOptions.Builder().build());
        }
        return koRecognizer;
    }

    private synchronized TextRecognizer getChinese() {
        if (zhRecognizer == null) {
            zhRecognizer = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
        }
        return zhRecognizer;
    }

    /**
     * Recognizes text blocks off the UI thread.
     * Note: ML Kit v2 supports Japanese, Korean, Chinese (Hans/Hant), and Latin (FR/ES/IT/PT/ID/VI).
     */
    public List<MangaBlock> recognize(Bitmap bmp, List<String> enabledSourceLangs) throws Exception {
        if (bmp == null || bmp.isRecycled()) return new ArrayList<>();
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        if (w < 8 || h < 8) return new ArrayList<>();

        Set<String> scripts = chooseScripts(enabledSourceLangs);
        InputImage image = InputImage.fromBitmap(bmp, 0);

        List<MangaBlock> candidates = new ArrayList<>();
        for (String script : scripts) {
            TextRecognizer rec;
            switch (script) {
                case "ja": rec = getJapanese(); break;
                case "ko": rec = getKorean(); break;
                case "zh": rec = getChinese(); break;
                default: rec = getLatin(); break;
            }
            Text result;
            try {
                result = Tasks.await(rec.process(image), 12, TimeUnit.SECONDS);
            } catch (Throwable t) {
                continue;
            }
            if (result == null) continue;

            for (Text.TextBlock tb : result.getTextBlocks()) {
                Rect box = tb.getBoundingBox();
                String raw = tb.getText();
                if (box == null || raw == null) continue;
                String cleaned = OfflineTextParser.normalizeOcrText(raw);
                if (cleaned.length() < 1 || !OfflineTextParser.hasReadableLetter(cleaned)) continue;

                // Ignore tiny border noise (< ~1.2% screen width or height)
                int y0 = Math.max(0, Math.min(1000, Math.round((box.top * 1000f) / h)));
                int x0 = Math.max(0, Math.min(1000, Math.round((box.left * 1000f) / w)));
                int y1 = Math.max(0, Math.min(1000, Math.round((box.bottom * 1000f) / h)));
                int x1 = Math.max(0, Math.min(1000, Math.round((box.right * 1000f) / w)));
                if (x1 - x0 < 14 || y1 - y0 < 10) continue;

                String detected = OfflineTextParser.detectScriptLang(cleaned, enabledSourceLangs);
                if ("auto".equals(detected) && !"latin".equals(script)) {
                    detected = "zh".equals(script) ? pickChineseCode(enabledSourceLangs) : script;
                }
                // Skip pure Latin watermark noise when user ONLY enabled East Asian scripts (no Latin languages).
                if ("latin".equals(script) && !hasLatinLangEnabled(enabledSourceLangs) && !hasCjk(cleaned)) {
                    continue;
                }

                String shape = ((x1 - x0) > (y1 - y0) * 2.4f) ? "box" : "bubble";
                candidates.add(new MangaBlock(y0, x0, y1, x1, cleaned, cleaned, detected, shape, 0, 0));
            }
        }

        List<MangaBlock> merged = mergeOverlaps(candidates);
        return alignKanjiOnlyToPageScript(merged);
    }

    /**
     * When both Japanese and Chinese are enabled, pure-Kanji bubbles like "確認" or "大丈夫"
     * default to zh-CN. If the page clearly has Japanese Kana bubbles, promote them to "ja".
     */
    private static List<MangaBlock> alignKanjiOnlyToPageScript(List<MangaBlock> blocks) {
        int jaKanaCount = 0;
        int koCount = 0;
        for (MangaBlock b : blocks) {
            if ("ja".equals(b.lang)) {
                for (int i = 0; i < b.orig.length(); i++) {
                    char ch = b.orig.charAt(i);
                    if ((ch >= 0x3040 && ch <= 0x30FF) || (ch >= 0x31F0 && ch <= 0x31FF)) {
                        jaKanaCount++;
                        break;
                    }
                }
            } else if ("ko".equals(b.lang)) {
                koCount++;
            }
        }
        if (jaKanaCount == 0 || koCount > jaKanaCount) return blocks;
        List<MangaBlock> out = new ArrayList<>(blocks.size());
        for (MangaBlock b : blocks) {
            if ("zh-CN".equals(b.lang) || "zh-TW".equals(b.lang)) {
                out.add(new MangaBlock(b.yMin, b.xMin, b.yMax, b.xMax, b.orig, b.text, "ja", b.shape, b.bgColor, b.textColor));
            } else {
                out.add(b);
            }
        }
        return out;
    }

    private static Set<String> chooseScripts(List<String> enabled) {
        Set<String> out = new HashSet<>();
        if (enabled == null || enabled.isEmpty()) {
            out.add("ja");
            return out;
        }
        for (String code : enabled) {
            if ("ja".equals(code)) out.add("ja");
            else if ("ko".equals(code)) out.add("ko");
            else if ("zh-CN".equals(code) || "zh-TW".equals(code)) out.add("zh");
            else if ("fr".equals(code) || "es".equals(code) || "it".equals(code)
                    || "pt".equals(code) || "id".equals(code) || "vi".equals(code)) {
                out.add("latin");
            }
        }
        if (out.isEmpty()) {
            out.add("ja");
        }
        return out;
    }

    private static boolean hasLatinLangEnabled(List<String> enabled) {
        if (enabled == null) return false;
        for (String code : enabled) {
            if ("fr".equals(code) || "es".equals(code) || "it".equals(code)
                    || "pt".equals(code) || "id".equals(code) || "vi".equals(code)) {
                return true;
            }
        }
        return false;
    }

    private static String pickChineseCode(List<String> enabled) {
        if (enabled != null && enabled.contains("zh-TW") && !enabled.contains("zh-CN")) {
            return "zh-TW";
        }
        return "zh-CN";
    }

    private static boolean hasCjk(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (OfflineTextParser.isCjkOrKana(s.charAt(i))) return true;
        }
        return false;
    }

    /** Deduplicates overlapping multi-script detections, favoring richer CJK/Kana/Hangul text. */
    private static List<MangaBlock> mergeOverlaps(List<MangaBlock> items) {
        List<MangaBlock> kept = new ArrayList<>();
        for (MangaBlock b : items) {
            int matchIdx = -1;
            for (int i = 0; i < kept.size(); i++) {
                if (MangaJsonParser.computeIoU(kept.get(i), b) > 0.45) {
                    matchIdx = i;
                    break;
                }
            }
            if (matchIdx < 0) {
                kept.add(b);
            } else {
                MangaBlock cur = kept.get(matchIdx);
                if (score(b) > score(cur)) {
                    kept.set(matchIdx, b);
                }
            }
        }
        return kept;
    }

    private static int score(MangaBlock b) {
        int s = b.orig.length();
        for (int i = 0; i < b.orig.length(); i++) {
            if (OfflineTextParser.isCjkOrKana(b.orig.charAt(i))) s += 3;
        }
        return s;
    }

    public synchronized void close() {
        try { if (latinRecognizer != null) latinRecognizer.close(); } catch (Exception ignored) {}
        try { if (jaRecognizer != null) jaRecognizer.close(); } catch (Exception ignored) {}
        try { if (koRecognizer != null) koRecognizer.close(); } catch (Exception ignored) {}
        try { if (zhRecognizer != null) zhRecognizer.close(); } catch (Exception ignored) {}
        latinRecognizer = null;
        jaRecognizer = null;
        koRecognizer = null;
        zhRecognizer = null;
    }
}
