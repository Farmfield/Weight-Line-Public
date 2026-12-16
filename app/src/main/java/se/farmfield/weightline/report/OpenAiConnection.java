package se.farmfield.weightline.report;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Shared HTTP helpers for the ChatGPT connection. */
public final class OpenAiConnection {
    private OpenAiConnection() { }
static String read(InputStream input, int limit) throws Exception {
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096]; int n;
            while ((n = in.read(buf)) != -1) { if (out.size() + n > limit) throw new Exception("Response too large"); out.write(buf, 0, n); }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
    static HttpURLConnection connect(String url, String method, String token) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method); c.setConnectTimeout(15000); c.setReadTimeout(60000); c.setInstanceFollowRedirects(false);
        if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
        c.setRequestProperty("Accept", "application/json"); return c;
    }
    static void send(HttpURLConnection c, String contentType, String data) throws Exception {
        c.setDoOutput(true); c.setRequestProperty("Content-Type", contentType);
        try (OutputStream out = c.getOutputStream()) { out.write(data.getBytes(StandardCharsets.UTF_8)); }
    }
    static String failure(int status) {
        if (status == 401) return "OpenAI rejected the credential (401).";
        if (status == 403) return "OpenAI denied access (403). Check account and permissions.";
        if (status == 429) return "OpenAI rate limit or quota reached (429). Check usage and billing.";
        return "OpenAI request failed (HTTP " + status + ").";
    }
}

