package tv.streamfix;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Set;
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
    private final Thread acceptor;
    private final Set<Socket> clients = ConcurrentHashMap.newKeySet();
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(0, 10, 15, TimeUnit.SECONDS,
            new SynchronousQueue<>());

    static boolean isSelf(String host, int port) {
        return port == PORT && ("127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host)
                || "localhost.".equalsIgnoreCase(host) || "[::1]".equals(host));
    }

    static String validate(String value) {
        URI uri = URI.create(value.trim());
        String scheme = uri.getScheme();
        if (!("http".equals(scheme) || "https".equals(scheme)) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || !(uri.getPath().isEmpty() || "/".equals(uri.getRawPath()))
                || uri.getPort() == 0 || uri.getPort() > 65535
                || isSelf(uri.getHost(), uri.getPort()))
            throw new IllegalArgumentException();
        return scheme + "://" + uri.getRawAuthority();
    }

    Relay(String server) throws IOException {
        origin = validate(server);
        listener = new ServerSocket();
        listener.setReuseAddress(true);
        listener.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT), 10);
        acceptor = new Thread(() -> {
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
        }, "StreamFix");
    }

    void start() {
        acceptor.start();
    }

    public void close() throws IOException {
        listener.close();
        try {
            // On Android 9, accept() can still hold the port when close() returns.
            acceptor.join();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        } finally {
            workers.shutdownNow();
            for (Socket socket : clients) socket.close();
        }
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
            if (!request.allowed()) {
                String allow = request.route == Request.Route.PLAYBACK ? "GET, HEAD" : "GET";
                status(out, 405, "Content-Length: 0\r\nAllow: " + allow + "\r\n");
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
                if (request.head()) {
                    started = true;
                    status(out, code, responseHeaders(upstream));
                    return;
                }
                boolean loginResponse = code < 300 && request.route == Request.Route.LOGIN;
                if (loginResponse && code == HttpURLConnection.HTTP_PARTIAL) throw new IOException();
                InputStream body = code >= 400 ? upstream.getErrorStream() : upstream.getInputStream();
                if (loginResponse && body != null && code != HttpURLConnection.HTTP_NO_CONTENT) {
                    byte[] login = XtreamLogin.read(body, upstream.getContentEncoding());
                    started = true;
                    status(out, code, "Content-Type: application/json\r\nContent-Length: " + login.length + "\r\n");
                    out.write(login);
                } else {
                    started = true;
                    status(out, code, responseHeaders(upstream));
                    if (body != null) {
                        if (code < 300 && request.route != Request.Route.METADATA) {
                            Transport.copy(body, out, repairs);
                        } else {
                            byte[] buffer = new byte[32768];
                            int n;
                            while ((n = body.read(buffer)) != -1) out.write(buffer, 0, n);
                        }
                    }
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
}
