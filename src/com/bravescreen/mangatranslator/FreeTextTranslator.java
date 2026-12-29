package com.bravescreen.mangatranslator;

import org.json.JSONArray;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Online No-Key text translator using unauthenticated HTTPS POST batching (~1 KB per page).
 * Works with zero API key; falls back to per-bubble calls only if a batch marker is dropped.
 */
public final class FreeTextTranslator {
    private static final String GTX_ENDPOINT = "https://translate.googleapis.com/translate_a/single?client=gtx&dt=t";

    private FreeTextTranslator() {}

    public static List<MangaBlock> translateBlocks(List<MangaBlock> ocrBlocks, String targetLangName) throws Exception {
        if (ocrBlocks == null || ocrBlocks.isEmpty()) return new ArrayList<>();
        String tl = FreeTranslateBatcher.targetLangCode(targetLangName);

        List<String> texts = new ArrayList<>(ocrBlocks.size());
        for (MangaBlock b : ocrBlocks) {
            texts.add(b.orig);
        }

        String packed = FreeTranslateBatcher.packBatch(texts);
        String rawBatch = postTranslate(packed, "auto", tl);
        String[] unpacked = FreeTranslateBatcher.unpackBatch(rawBatch, ocrBlocks.size());

        List<MangaBlock> out = new ArrayList<>(ocrBlocks.size());
        int retried = 0;
        int succeeded = 0;
        Throwable lastErr = null;
        for (int i = 0; i < ocrBlocks.size(); i++) {
            MangaBlock b = ocrBlocks.get(i);
            String normOrig = OfflineTextParser.normalizeOcrText(b.orig);
            String translated = unpacked[i];
            boolean needsRetry = (translated == null || translated.trim().isEmpty())
                    || (!"en".equalsIgnoreCase(tl) && normOrig.length() >= 3 && translated.trim().equalsIgnoreCase(normOrig));
            if (needsRetry) {
                retried++;
                try {
                    String sl = (b.lang != null && !b.lang.isEmpty() && !"auto".equals(b.lang)) ? b.lang : "auto";
                    String single = postTranslate(normOrig, sl, tl);
                    if (single != null && !single.trim().isEmpty()) {
                        translated = single;
                        succeeded++;
                    }
                } catch (Throwable t) {
                    lastErr = t;
                }
            } else {
                succeeded++;
            }
            String finalVal = (translated == null || translated.trim().isEmpty()) ? b.orig : translated.trim();
            out.add(new MangaBlock(b.yMin, b.xMin, b.yMax, b.xMax, b.orig, finalVal, b.lang, b.shape, b.bgColor, b.textColor));
        }
        if (retried > 0 && succeeded == 0 && lastErr != null) {
            throw new IllegalStateException("Online Free translation failed: "
                    + (lastErr.getMessage() != null ? lastErr.getMessage() : lastErr.getClass().getSimpleName()));
        }
        return out;
    }

    private static String postTranslate(String text, String sl, String tl) throws Exception {
        String urlStr = GTX_ENDPOINT + "&sl=" + URLEncoder.encode(sl, "UTF-8")
                + "&tl=" + URLEncoder.encode(tl, "UTF-8");
        String form = "q=" + URLEncoder.encode(text, "UTF-8");
        byte[] body = form.getBytes(StandardCharsets.UTF_8);

        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(12000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
        conn.setRequestProperty("User-Agent", "Mozilla/5.0");

        try (OutputStream os = conn.getOutputStream()) {
            os.write(body);
        }

        int code = conn.getResponseCode();
        InputStream is = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (is != null) {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line);
                }
            }
        }
        conn.disconnect();

        if (code < 200 || code >= 300) {
            throw new IllegalStateException("Free translate HTTP " + code);
        }

        JSONArray root = new JSONArray(sb.toString());
        JSONArray segments = root.optJSONArray(0);
        if (segments == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < segments.length(); i++) {
            JSONArray seg = segments.optJSONArray(i);
            if (seg != null && !seg.isNull(0)) {
                out.append(seg.optString(0, ""));
            }
        }
        return out.toString().trim();
    }
}
