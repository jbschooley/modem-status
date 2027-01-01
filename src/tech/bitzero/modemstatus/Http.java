package tech.bitzero.modemstatus;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Minimal zero-dependency HTTP helper with redirect + cookie jar handling for hotspot APIs. */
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
        String curUrl = url;
        String curMethod = method;
        String curBody = body;
        String curType = contentType;
        String curCookie = cookie;

        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(curUrl).openConnection();
            conn.setRequestMethod(curMethod);
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setInstanceFollowRedirects(false);
            if (curCookie != null && !curCookie.isEmpty()) conn.setRequestProperty("Cookie", curCookie);
            if (curType != null) conn.setRequestProperty("Content-Type", curType);
            if (curBody != null) {
                conn.setDoOutput(true);
                byte[] bytes = curBody.getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = conn.getOutputStream()) { os.write(bytes); }
            }

            int code = conn.getResponseCode();
            curCookie = mergeCookies(conn.getHeaderFields(), curCookie);
            String location = conn.getHeaderField("Location");

            if ((code == 301 || code == 302 || code == 303 || code == 307 || code == 308) && location != null) {
                conn.disconnect();
                curUrl = new URL(new URL(curUrl), location).toString();
                if (code == 301 || code == 302 || code == 303) {
                    curMethod = "GET";
                    curBody = null;
                    curType = null;
                }
                continue;
            }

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
            conn.disconnect();
            return new Response(code, respBody, curCookie);
        }
        return new Response(310, "", curCookie);
    }

    /** Merges Set-Cookie headers by cookie name so updated sessionId values replace older ones. */
    private static String mergeCookies(Map<String, List<String>> headers, String existing) {
        Map<String, String> jar = new LinkedHashMap<>();
        if (existing != null && !existing.isEmpty()) {
            for (String part : existing.split(";")) {
                int eq = part.indexOf('=');
                if (eq > 0) jar.put(part.substring(0, eq).trim(), part.substring(eq + 1).trim());
            }
        }
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (e.getKey() == null || !"set-cookie".equalsIgnoreCase(e.getKey())) continue;
            for (String sc : e.getValue()) {
                String pair = sc.split(";", 2)[0].trim();
                int eq = pair.indexOf('=');
                if (eq > 0) jar.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
            }
        }
        if (jar.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : jar.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }
}
