package tv.streamfix;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;

final class XtreamLogin {
    private static byte[] readBounded(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int n;
        while ((n = input.read(buffer)) != -1) {
            if (data.size() + n > limit) throw new IOException();
            data.write(buffer, 0, n);
        }
        return data.toByteArray();
    }

    static byte[] read(InputStream body, String encoding) throws IOException {
        byte[] bytes;
        if ("gzip".equalsIgnoreCase(encoding)) {
            try (GZIPInputStream gzip = new GZIPInputStream(body)) {
                bytes = readBounded(gzip, 1024 * 1024);
            }
        } else if (encoding == null || "identity".equalsIgnoreCase(encoding)) {
            bytes = readBounded(body, 1024 * 1024);
        } else {
            throw new IOException();
        }
        try {
            JSONObject login = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            JSONObject server = login.optJSONObject("server_info");
            if (server == null) return bytes;
            server.put("url", "127.0.0.1");
            server.put("port", String.valueOf(Relay.PORT));
            server.put("server_protocol", "http");
            server.put("https_port", "0");
            if (server.has("http_port")) server.put("http_port", String.valueOf(Relay.PORT));
            return login.toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException unsupported) {
            return bytes;
        }
    }
}
