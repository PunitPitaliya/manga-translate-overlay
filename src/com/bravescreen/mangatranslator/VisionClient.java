package com.bravescreen.mangatranslator;

import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Zero-dependency HTTPS client for Gemini Native Vision and OpenAI-Compatible Vision APIs.
 */
public final class VisionClient {
    public static final class Result {
        public final List<MangaBlock> blocks;
        public final long latencyMs;
        public final int payloadKb;
        public final String model;

        public Result(List<MangaBlock> blocks, long latencyMs, int payloadKb, String model) {
            this.blocks = blocks;
            this.latencyMs = latencyMs;
            this.payloadKb = payloadKb;
            this.model = model;
        }
    }

    private VisionClient() {}

    public static Result translateImage(byte[] jpegBytes, AppPrefs prefs) throws Exception {
        String provider = prefs.getProvider();
        String apiKey = prefs.getApiKey();
        String model = prefs.getModel();
        if (apiKey.isEmpty()) {
            throw new IllegalStateException("API key is empty. Open Manga Translate and paste your Vision AI key.");
        }

        String prompt = MangaJsonParser.buildPrompt(
                prefs.getTargetLang(),
                prefs.getEnabledSourceLangs()
        );
        String b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP);
        int payloadKb = Math.max(1, jpegBytes.length / 1024);
        long start = System.currentTimeMillis();

        String rawText;
        if ("openai".equals(provider)) {
            rawText = callOpenAiVision(prefs.getBaseUrl(), apiKey, model, prompt, b64);
        } else {
            rawText = callGeminiVision(apiKey, model, prompt, b64);
        }

        long elapsed = System.currentTimeMillis() - start;
        List<MangaBlock> blocks = MangaJsonParser.parseBlocks(rawText);
        return new Result(blocks, elapsed, payloadKb, model);
    }

    /**
     * Lightweight API key connectivity check (no image uploaded).
     */
    public static String testConnection(AppPrefs prefs) throws Exception {
        String provider = prefs.getProvider();
        String apiKey = prefs.getApiKey();
        String model = prefs.getModel();
        if (apiKey.isEmpty()) {
            throw new IllegalStateException("Please enter an API key first.");
        }
        long start = System.currentTimeMillis();
        if ("openai".equals(provider)) {
            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("max_tokens", 12);
            JSONArray msgs = new JSONArray();
            msgs.put(new JSONObject().put("role", "user").put("content", "Reply with OK"));
            body.put("messages", msgs);
            String base = prefs.getBaseUrl().replaceAll("/+$", "");
            if (!base.startsWith("https://")) {
                throw new IllegalStateException("Base URL must use https:// for API key security.");
            }
            postJson(base + "/chat/completions", body.toString(), "Authorization", "Bearer " + apiKey);
        } else {
            JSONObject body = new JSONObject();
            JSONArray contents = new JSONArray();
            contents.put(new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", "Reply with OK"))));
            body.put("contents", contents);
            String endpoint = "https://generativelanguage.googleapis.com/v1beta/models/"
                    + URLEncoder.encode(model, "UTF-8")
                    + ":generateContent";
            postJson(endpoint, body.toString(), "x-goog-api-key", apiKey);
        }
        return "Connected to " + model + " in " + (System.currentTimeMillis() - start) + " ms";
    }

    private static String callGeminiVision(String apiKey, String model, String prompt, String base64Jpeg) throws Exception {
        JSONObject partText = new JSONObject().put("text", prompt);
        JSONObject inlineData = new JSONObject()
                .put("mime_type", "image/jpeg")
                .put("data", base64Jpeg);
        JSONObject partImg = new JSONObject().put("inline_data", inlineData);

        JSONArray parts = new JSONArray().put(partText).put(partImg);
        JSONArray contents = new JSONArray().put(new JSONObject().put("role", "user").put("parts", parts));

        JSONObject genConfig = new JSONObject()
                .put("temperature", 0.25)
                .put("responseMimeType", "application/json");

        JSONObject payload = new JSONObject()
                .put("contents", contents)
                .put("generationConfig", genConfig);

        String endpoint = "https://generativelanguage.googleapis.com/v1beta/models/"
                + URLEncoder.encode(model, "UTF-8")
                + ":generateContent";

        String respBody = postJsonWithRetry(endpoint, payload.toString(), "x-goog-api-key", apiKey);
        JSONObject root = new JSONObject(respBody);
        JSONArray candidates = root.optJSONArray("candidates");
        if (candidates == null || candidates.length() == 0) {
            throw new RuntimeException("Gemini returned no candidates (possibly safety-filtered).");
        }
        JSONObject content = candidates.getJSONObject(0).optJSONObject("content");
        JSONArray respParts = content != null ? content.optJSONArray("parts") : null;
        if (respParts == null || respParts.length() == 0) {
            throw new RuntimeException("Gemini returned empty response parts.");
        }
        return respParts.getJSONObject(0).optString("text", "");
    }

    private static String callOpenAiVision(String baseUrl, String apiKey, String model, String prompt, String base64Jpeg) throws Exception {
        String base = baseUrl.replaceAll("/+$", "");
        if (!base.startsWith("https://")) {
            throw new IllegalStateException("Base URL must use https:// for API key security.");
        }
        JSONObject textPart = new JSONObject().put("type", "text").put("text", prompt);
        JSONObject imgPart = new JSONObject()
                .put("type", "image_url")
                .put("image_url", new JSONObject().put("url", "data:image/jpeg;base64," + base64Jpeg));
        JSONArray userContent = new JSONArray().put(textPart).put(imgPart);

        JSONArray messages = new JSONArray()
                .put(new JSONObject().put("role", "user").put("content", userContent));

        JSONObject payload = new JSONObject()
                .put("model", model)
                .put("temperature", 0.25)
                .put("response_format", new JSONObject().put("type", "json_object"))
                .put("messages", messages);

        String respBody = postJsonWithRetry(base + "/chat/completions", payload.toString(), "Authorization", "Bearer " + apiKey);
        JSONObject root = new JSONObject(respBody);
        JSONArray choices = root.optJSONArray("choices");
        if (choices == null || choices.length() == 0) {
            throw new RuntimeException("Vision API returned no choices.");
        }
        JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
        return msg != null ? msg.optString("content", "") : "";
    }

    private static String postJsonWithRetry(String urlStr, String jsonBody, String headerName, String headerValue) throws Exception {
        try {
            return postJson(urlStr, jsonBody, headerName, headerValue);
        } catch (RetryableHttpException e) {
            Thread.sleep(600);
            return postJson(urlStr, jsonBody, headerName, headerValue);
        }
    }

    private static String postJson(String urlStr, String jsonBody, String headerName, String headerValue) throws Exception {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            if (!"https".equalsIgnoreCase(url.getProtocol())) {
                throw new SecurityException("Only HTTPS API endpoints are allowed.");
            }
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(45000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            if (headerName != null && !headerName.isEmpty() && headerValue != null && !headerValue.isEmpty()) {
                conn.setRequestProperty(headerName, headerValue);
            }

            byte[] outBytes = jsonBody.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(outBytes.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(outBytes);
            }

            int code = conn.getResponseCode();
            InputStream stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
            String resp = readAll(stream);
            if (code >= 200 && code < 300) {
                return resp;
            }
            String snippet = resp.replaceAll("\\s+", " ").trim();
            if (snippet.length() > 160) snippet = snippet.substring(0, 160) + "...";
            String msg = "HTTP " + code + (snippet.isEmpty() ? "" : ": " + snippet);
            if (code == 429 || code >= 500) {
                throw new RetryableHttpException(msg);
            }
            throw new RuntimeException(msg);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readAll(InputStream is) throws Exception {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }

    private static final class RetryableHttpException extends RuntimeException {
        RetryableHttpException(String msg) { super(msg); }
    }
}
