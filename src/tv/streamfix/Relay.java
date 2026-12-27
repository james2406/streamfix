package tv.streamfix;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** One origin, one request per socket. No URL, header, or exception logging. */
final class Relay implements Closeable {
    static final int PORT = 8787;
    static final String ADDRESS = "http://127.0.0.1:" + PORT;
    final AtomicLong repairs = new AtomicLong();
    final AtomicLong requests = new AtomicLong();
    final AtomicLong failures = new AtomicLong();
    private final String origin;
    private final ServerSocket listener;
    private final Set<Socket> clients = ConcurrentHashMap.newKeySet();
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(0, 10, 15, TimeUnit.SECONDS,
            new SynchronousQueue<>());

    static String validate(String value) {
        URI uri = URI.create(value.trim());
        String scheme = uri.getScheme();
        if (!("http".equals(scheme) || "https".equals(scheme)) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || !(uri.getPath().isEmpty() || "/".equals(uri.getRawPath()))
                || uri.getPort() == 0 || uri.getPort() > 65535
                || (uri.getPort() == PORT && ("127.0.0.1".equals(uri.getHost())
                || "localhost".equalsIgnoreCase(uri.getHost()))))
            throw new IllegalArgumentException();
        return scheme + "://" + uri.getRawAuthority();
    }

    Relay(String server) throws IOException {
        origin = validate(server);
        listener = new ServerSocket();
        listener.setReuseAddress(true);
        listener.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT), 10);
    }

    void start() {
        new Thread(() -> {
            while (!listener.isClosed()) {
                try {
                    Socket socket = listener.accept();
                    clients.add(socket);
                    try {
                        workers.execute(() -> serve(socket));
                    } catch (RejectedExecutionException full) {
                        clients.remove(socket);
                        socket.close();
                    }
                } catch (IOException stopped) {
                    if (!listener.isClosed()) failures.incrementAndGet();
                }
            }
        }, "StreamFix").start();
    }

    public void close() throws IOException {
        listener.close();
        workers.shutdownNow();
        for (Socket socket : clients) socket.close();
    }

    private void serve(Socket client) {
        try (Socket socket = client) {
            socket.setSoTimeout(10000);
            InputStream in = new BufferedInputStream(socket.getInputStream());
            OutputStream out = socket.getOutputStream();
            Request request;
            try {
                request = Request.read(in);
            } catch (IllegalArgumentException | IOException invalid) {
                status(out, 400, "Content-Length: 0\r\n");
                return;
            }
            requests.incrementAndGet();
            HttpURLConnection upstream = null;
            boolean started = false;
            try {
                upstream = request.open(origin);
                int code = upstream.getResponseCode();
                if (code < 200) throw new IOException();
                if (code >= 400) failures.incrementAndGet();
                InputStream body = code >= 400 ? upstream.getErrorStream() : upstream.getInputStream();
                if (code == 200 && request.login() && body != null) {
                    String encoding = upstream.getContentEncoding();
                    if ("gzip".equalsIgnoreCase(encoding)) body = new GZIPInputStream(body);
                    else if (encoding != null && !"identity".equalsIgnoreCase(encoding)) throw new IOException();
                    byte[] login = localize(Request.readBounded(body, 1024 * 1024));
                    started = true;
                    status(out, code, "Content-Type: application/json\r\nContent-Length: " + login.length + "\r\n");
                    out.write(login);
                } else {
                    started = true;
                    status(out, code, responseHeaders(upstream));
                    if (body != null && !request.method.equals("HEAD")) Transport.copy(body, out, repairs);
                }
            } catch (IOException | RuntimeException error) {
                if (!started) {
                    failures.incrementAndGet();
                    status(out, 502, "Content-Length: 0\r\n");
                }
            } finally {
                if (upstream != null) upstream.disconnect();
            }
        } catch (IOException disconnected) {
            // Expected when the player changes channel.
        } finally {
            clients.remove(client);
        }
    }

    private static String responseHeaders(HttpURLConnection upstream) {
        StringBuilder headers = new StringBuilder();
        for (String key : new String[]{"Content-Type", "Content-Length", "Content-Range",
                "Accept-Ranges", "Content-Encoding", "Last-Modified", "Retry-After"}) {
            String value = upstream.getHeaderField(key);
            if (value != null && !value.contains("\r") && !value.contains("\n"))
                headers.append(key).append(": ").append(value).append("\r\n");
        }
        return headers.toString();
    }

    private static void status(OutputStream out, int code, String headers) throws IOException {
        out.write(("HTTP/1.1 " + code + " Relay\r\nConnection: close\r\nCache-Control: no-store\r\n"
                + headers + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
    }

    private static byte[] localize(byte[] bytes) {
        try {
            JSONObject login = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            JSONObject server = login.optJSONObject("server_info");
            if (server == null) return bytes;
            server.put("url", "127.0.0.1");
            server.put("port", String.valueOf(PORT));
            server.put("server_protocol", "http");
            server.put("https_port", "0");
            if (server.has("http_port")) server.put("http_port", String.valueOf(PORT));
            return login.toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException unsupported) {
            return bytes;
        }
    }
}
