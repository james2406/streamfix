package tv.streamfix;

import java.io.*;
import java.net.*;
import java.util.*;

final class Request {
    enum Route {
        LOGIN("GET"), METADATA("GET"), PLAYBACK("GET", "HEAD"), OTHER("GET");

        final List<String> methods;

        Route(String... methods) {
            this.methods = Arrays.asList(methods);
        }
    }

    final Route route;
    private final String method;
    private final String path;
    private final Map<String, String> headers = new HashMap<>();

    private Request(String method, String path) throws IOException {
        this.method = method;
        this.path = path;
        this.route = classify(path);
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
        String[] line = lines[0].split(" ", -1);
        if (line.length != 3 || !line[0].matches("GET|HEAD|POST|PUT|DELETE|PATCH|OPTIONS|TRACE|CONNECT")
                || !line[2].matches("HTTP/1[.][01]") || !line[1].startsWith("/")
                || line[1].startsWith("//") || line[1].contains("\\") || line[1].contains("#"))
            throw new IOException();
        Request request = new Request(line[0], line[1]);
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon < 1) throw new IOException();
            String key = lines[i].substring(0, colon).toLowerCase(Locale.ROOT);
            String value = lines[i].substring(colon + 1).trim();
            if (value.contains("\r") || value.contains("\n")) throw new IOException();
            if (key.equals("content-length") && !value.matches("[0-9]+")) throw new IOException();
            if (request.headers.put(key, value) != null && (key.equals("host")
                    || key.equals("content-length"))) throw new IOException();
        }
        Map<String, String> headers = request.headers;
        if (!("127.0.0.1:" + Relay.PORT).equals(headers.get("host"))
                || headers.containsKey("origin") || headers.containsKey("transfer-encoding")
                || headers.containsKey("sec-fetch-site")) throw new IOException();
        return request;
    }

    boolean head() {
        return method.equals("HEAD");
    }

    boolean allowed() {
        return route.methods.contains(method);
    }

    private static Route classify(String path) throws IOException {
        if (path.startsWith("/live/") || path.startsWith("/timeshift/")) return Route.PLAYBACK;
        String[] parts = path.split("[?]", 2);
        if (parts[0].equals("/xmltv.php")) return Route.METADATA;
        if (!parts[0].equals("/player_api.php")) return Route.OTHER;
        if (parts.length == 2) {
            for (String parameter : parts[1].split("&")) {
                int equals = parameter.indexOf('=');
                String name = equals < 0 ? parameter : parameter.substring(0, equals);
                if (URLDecoder.decode(name, "UTF-8").equals("action")) return Route.METADATA;
            }
        }
        return Route.LOGIN;
    }

    HttpURLConnection open(String origin) throws IOException {
        URL url = new URL(origin + path);
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection conn = (HttpURLConnection) url.openConnection(Proxy.NO_PROXY);
            try {
                conn.setRequestMethod(method);
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(30000);
                conn.setUseCaches(false);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("Accept-Encoding", "identity");
                for (String key : new String[]{"range", "if-range", "user-agent", "accept"}) {
                    if (headers.containsKey(key)) conn.setRequestProperty(key, headers.get(key));
                }
                int status = conn.getResponseCode();
                if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308)
                    return conn;
                String location = conn.getHeaderField("Location");
                if (location == null) throw new IOException();
                URL next = new URL(url, location);
                if (next.getUserInfo() != null || next.getHost().isEmpty()
                        || !("https".equals(next.getProtocol()) || ("http".equals(next.getProtocol())
                        && "http".equals(url.getProtocol())))
                        || Relay.isSelf(next.getHost(), next.getPort()))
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
}
