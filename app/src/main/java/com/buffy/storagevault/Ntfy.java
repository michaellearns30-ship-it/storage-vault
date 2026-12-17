package com.buffy.storagevault;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Plain HTTP calls to ntfy.sh. No third-party library. */
public final class Ntfy {
    public static final String BASE = "https://ntfy.sh";
    private static final int MAX_DOWNLOAD = 2200000;

    private Ntfy() {}

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return "";
        }
    }

    public static HttpURLConnection openStream(String topic) throws IOException {
        URL url = new URL(BASE + "/" + enc(topic) + "/json");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setRequestMethod("GET");
        c.setConnectTimeout(15000);
        c.setReadTimeout(120000);
        c.setRequestProperty("Accept", "application/x-ndjson");
        c.connect();
        if (c.getResponseCode() != 200) {
            c.disconnect();
            throw new IOException("ntfy answered HTTP " + c.getResponseCode());
        }
        return c;
    }

    /** Posts one small JSON message to the topic. */
    public static void postMessage(String topic, String message) throws IOException {
        URL url = new URL(BASE + "/" + enc(topic));
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
        byte[] body = message.getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = c.getOutputStream()) {
            os.write(body);
        }
        int code = c.getResponseCode();
        drain(c);
        c.disconnect();
        if (code < 200 || code >= 300) throw new IOException("ntfy post answered HTTP " + code);
    }

    /** Uploads raw bytes as one ntfy attachment with a JSON envelope as the message text. */
    public static boolean putAttachment(String topic, String message, String filename, byte[] data) {
        HttpURLConnection c = null;
        try {
            String urlStr = BASE + "/" + enc(topic) + "?message=" + enc(message) + "&filename=" + enc(filename);
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setRequestMethod("PUT");
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/octet-stream");
            try (OutputStream os = c.getOutputStream()) {
                os.write(data);
            }
            int code = c.getResponseCode();
            drain(c);
            return code >= 200 && code < 300;
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Downloads an ntfy attachment. Only https://ntfy.sh URLs are followed. */
    public static byte[] download(String urlStr) throws IOException {
        if (urlStr == null || !urlStr.startsWith(BASE + "/")) {
            throw new IOException("Refused a download link that is not from ntfy.sh.");
        }
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        c.setRequestMethod("GET");
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("ntfy download answered HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > MAX_DOWNLOAD) throw new IOException("Attachment is too large.");
                }
                return out.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }

    private static void drain(HttpURLConnection c) {
        try (InputStream in = c.getInputStream()) {
            byte[] buf = new byte[1024];
            while (in.read(buf) > 0) {
                // discard
            }
        } catch (Exception ignored) {
            // error stream or empty body
        }
    }
}
