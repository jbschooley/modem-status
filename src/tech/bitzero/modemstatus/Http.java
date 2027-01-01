package tech.bitzero.modemstatus;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Minimal zero-dependency HTTP helper with optional cookie/session handling for hotspot APIs. */
public final class Http {
    public static final class Response {
        public final int code;
        public final String body;
        public final String cookies;

        Response(int code, String body, String cookies) {
            this.code = code;
            this.body = body;
            this.cookies = cookies;
        }
    }

    public static Response get(String url, String cookie, int timeoutMs) throws Exception {
        return request("GET", url, null, null, cookie, timeoutMs);
    }

    public static Response postForm(String url, String formBody, String cookie, int timeoutMs) throws Exception {
        return request("POST", url, "application/x-www-form-urlencoded", formBody, cookie, timeoutMs);
    }

    public static Response postJson(String url, String jsonBody, String cookie, int timeoutMs) throws Exception {
        return request("POST", url, "application/json", jsonBody, cookie, timeoutMs);
    }

    public static Response request(String method, String url, String contentType, String body,
                                   String cookie, int timeoutMs) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(timeoutMs);
        conn.setReadTimeout(timeoutMs);
        conn.setInstanceFollowRedirects(false);
        if (cookie != null && !cookie.isEmpty()) conn.setRequestProperty("Cookie", cookie);
        if (contentType != null) conn.setRequestProperty("Content-Type", contentType);
        if (body != null) {
            conn.setDoOutput(true);
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) { os.write(bytes); }
        }
        int code = conn.getResponseCode();
        InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String respBody = "";
        if (is != null) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) out.write(buf, 0, n);
            is.close();
            respBody = out.toString(StandardCharsets.UTF_8.name());
        }
        String mergedCookie = extractCookies(conn.getHeaderFields(), cookie);
        conn.disconnect();
        return new Response(code, respBody, mergedCookie);
    }

    private static String extractCookies(Map<String, List<String>> headers, String existing) {
        List<String> setCookies = headers.get("Set-Cookie");
        if (setCookies == null) setCookies = headers.get("set-cookie");
        if (setCookies == null || setCookies.isEmpty()) return existing;
        StringBuilder sb = new StringBuilder();
        if (existing != null && !existing.isEmpty()) sb.append(existing);
        for (String sc : setCookies) {
            String pair = sc.split(";", 2)[0].trim();
            if (pair.isEmpty()) continue;
            if (sb.length() > 0) sb.append("; ");
            sb.append(pair);
        }
        return sb.toString();
    }
}
