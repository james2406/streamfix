package tv.streamfix;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Request {
    private final String path;

    private final Map<String, String> headers = new HashMap<>();

    final String method;
    private byte[] form;

    private Request(String method, String path) {
        this.method = method;
        this.path = path;
    }

    static Request read(InputStream input) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int tail = 0;
        while (tail != 0x0d0a0d0a) {
            int b = input.read();
            if (b < 0 || data.size() >= 32768) throw new IOException();
            data.write(b);
            tail = (tail << 8) | b;
        }
        String[] lines = data.toString("ISO-8859-1").split("\r\n");
        String[] line = lines[0].split(" ");
        if (line.length != 3 || !line[0].matches("GET|HEAD|POST") || !line[1].startsWith("/")
                || line[1].startsWith("//") || line[1].contains("\\") || line[1].contains("#"))
            throw new IOException();
        Request request = new Request(line[0], line[1]);
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon < 1) throw new IOException();
            String key = lines[i].substring(0, colon).toLowerCase(Locale.ROOT);
            String value = lines[i].substring(colon + 1).trim();
            if (value.contains("\r") || value.contains("\n")) throw new IOException();
            if (request.headers.put(key, value) != null && (key.equals("host")
                    || key.equals("content-length"))) throw new IOException();
        }
        Map<String, String> headers = request.headers;
        if (!("127.0.0.1:" + Relay.PORT).equals(headers.get("host"))
                || headers.containsKey("origin") || headers.containsKey("transfer-encoding")
                || headers.containsKey("sec-fetch-site")) throw new IOException();
        if (request.method.equals("POST")) {
            int length = Integer.parseInt(headers.getOrDefault("content-length", "-1"));
            if (length < 0 || length > 65536 || !headers.getOrDefault("content-type", "")
                    .startsWith("application/x-www-form-urlencoded")) throw new IOException();
            request.form = new byte[length];
            new DataInputStream(input).readFully(request.form);
        }
        return request;
    }

    boolean login() {
        return !method.equals("HEAD") && (path.equals("/player_api.php")
                || path.startsWith("/player_api.php?")) && !path.contains("action=")
                && (form == null || !new String(form, StandardCharsets.US_ASCII).contains("action="));
    }

    HttpURLConnection open(String origin) throws IOException {
        URL url = new URL(origin + path);
        boolean post = form != null;
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection conn = (HttpURLConnection) url.openConnection(Proxy.NO_PROXY);
            try {
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(30000);
                conn.setUseCaches(false);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestMethod(post ? "POST" : method.equals("HEAD") ? "HEAD" : "GET");
                conn.setRequestProperty("Accept-Encoding", "identity");
                for (String key : new String[]{"range", "if-range", "user-agent", "accept"}) {
                    if (headers.containsKey(key)) conn.setRequestProperty(key, headers.get(key));
                }
                if (post) {
                    conn.setDoOutput(true);
                    conn.setFixedLengthStreamingMode(form.length);
                    conn.setRequestProperty("Content-Type", headers.get("content-type"));
                    try (OutputStream out = conn.getOutputStream()) { out.write(form); }
                }
                int status = conn.getResponseCode();
                if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308)
                    return conn;
                String location = conn.getHeaderField("Location");
                if (location == null) throw new IOException();
                URL next = new URL(url, location);
                boolean sameServer = url.getAuthority().equalsIgnoreCase(next.getAuthority());
                post = post && (status == 307 || status == 308);
                if (next.getUserInfo() != null || next.getHost().isEmpty()
                        || !("https".equals(next.getProtocol()) || ("http".equals(next.getProtocol())
                        && "http".equals(url.getProtocol()))) || (post && !sameServer)
                        || ("127.0.0.1".equals(next.getHost()) && next.getPort() == Relay.PORT))
                    throw new IOException();
                url = next;
            } catch (IOException | RuntimeException error) {
                conn.disconnect();
                throw error;
            }
            conn.disconnect();
        }
        throw new IOException();
    }

    static byte[] readBounded(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int n;
        while ((n = input.read(buffer)) != -1) {
            if (data.size() + n > limit) throw new IOException();
            data.write(buffer, 0, n);
        }
        return data.toByteArray();
    }
}
