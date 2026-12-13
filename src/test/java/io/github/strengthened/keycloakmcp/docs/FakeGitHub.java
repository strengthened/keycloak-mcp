package io.github.strengthened.keycloakmcp.docs;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

import io.github.strengthened.keycloakmcp.TestCa;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/**
 * A fake of the two GitHub URLs the docs client reads, serving {@code src/test/resources/fake-github/}: tag lists
 * from {@code refs/<major>.<minor>.json} (a minor without a file answers {@code []}), trees from
 * {@code trees/<tag>.json} and files from {@code raw/<tag>/<path>}. {@code /raw/test/big/<n>} answers {@code n}
 * bytes without a length, {@code /raw/test/redirect} answers 302. It records every request path and can answer 403
 * with GitHub's rate-limit headers, stall, or stop. {@link #resetUrl()} is a listener of its own that answers every
 * connection with a TCP reset. It also listens on HTTPS with a certificate for {@code localhost}
 * from a test CA that {@code keytool} makes in {@code target/fake-github/}, and acts as a plain HTTP proxy: an
 * absolute-form request is answered from its path and recorded with its full URI. It is a global test resource, so
 * the app starts once for every test class; its {@code fake-github.*} properties feed the {@code %test} docs URLs,
 * and it fills in the test's {@link InjectFakeGitHub} fields.
 */
@QuarkusTestResource(FakeGitHub.class)
public class FakeGitHub implements QuarkusTestResourceLifecycleManager {

    /** {@code x-ratelimit-reset} of the rate-limited answer: 2026-01-01T00:00:00Z. */
    static final long RATE_LIMIT_RESET = 1767225600L;

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<String> acceptHeaders = new CopyOnWriteArrayList<>();
    private volatile boolean rateLimited;
    private volatile CountDownLatch stall;
    static final Path DIR = Path.of("target", "fake-github");
    private static final String PASSWORD = "fake-github";

    private HttpServer server;
    private HttpsServer httpsServer;
    private ServerSocket resetServer;
    private int port;
    private int httpsPort;
    private int resetPort;
    private final AtomicInteger resets = new AtomicInteger(Integer.MAX_VALUE);

    @Override
    public Map<String, String> start() {
        port = 0;
        httpsPort = 0;
        resetPort = 0;
        listen();
        port = server.getAddress().getPort();
        httpsPort = httpsServer.getAddress().getPort();
        resetPort = resetServer.getLocalPort();
        return Map.of("fake-github.url", "http://localhost:" + port, "fake-github.https-url", httpsUrl(),
                "fake-github.port", String.valueOf(port), "fake-github.ca", caPem().toAbsolutePath().toString());
    }

    @Override
    public void inject(TestInjector injector) {
        injector.injectIntoFields(this, new TestInjector.Annotated(InjectFakeGitHub.class));
    }

    @Override
    public void stop() {
        release();
        if (server != null) {
            server.stop(0);
            httpsServer.stop(0);
            closeQuietly(resetServer);
            server = null;
        }
    }

    /** Listens again on the same ports after {@link #stop()}. */
    public void restart() {
        if (server == null) {
            listen();
        }
    }

    public int port() {
        return port;
    }

    /** A URL whose server reads the request line and closes the connection with a TCP reset. */
    public String resetUrl() {
        return "http://localhost:" + resetPort;
    }

    /** Resets only the first {@code count} connections to {@link #resetUrl()}; later ones reach the HTTP listener. */
    public void resetFirst(int count) {
        resets.set(count);
    }

    public String httpsUrl() {
        return "https://localhost:" + httpsPort;
    }

    /** The PEM file of the test CA that signed the HTTPS certificate. */
    public static Path caPem() {
        return DIR.resolve("ca.pem");
    }

    public String apiUrl() {
        return "http://localhost:" + port + "/api";
    }

    public String rawUrl() {
        return "http://localhost:" + port + "/raw";
    }

    /** Request paths with their query strings, or the full URI of a proxied request, in arrival order. */
    public List<String> requests() {
        return List.copyOf(requests);
    }

    /** The {@code Accept} header of each request, in arrival order ({@code ""} when absent). */
    public List<String> acceptHeaders() {
        return List.copyOf(acceptHeaders);
    }

    public void reset() {
        requests.clear();
        acceptHeaders.clear();
        rateLimited = false;
        resets.set(Integer.MAX_VALUE);
        release();
    }

    public void rateLimited(boolean on) {
        rateLimited = on;
    }

    /** Holds every request without answering until {@link #reset()} or {@link #stop()}, at most 10 s. */
    public void stall() {
        stall = new CountDownLatch(1);
    }

    private void release() {
        CountDownLatch latch = stall;
        stall = null;
        if (latch != null) {
            latch.countDown();
        }
    }

    private void listen() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", port), 0);
            httpsServer = HttpsServer.create(new InetSocketAddress("localhost", httpsPort), 0);
            httpsServer.setHttpsConfigurator(new HttpsConfigurator(serverContext()));
            resetServer = new ServerSocket(resetPort, 0, InetAddress.getByName("localhost"));
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("FakeGitHub could not listen on ports " + port + ", " + httpsPort, e);
        }
        for (HttpServer listener : List.of(server, httpsServer)) {
            listener.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            listener.createContext("/", this::handle);
            listener.start();
        }
        ServerSocket listener = resetServer;
        Thread.ofVirtual().start(() -> resetLoop(listener));
    }

    private void resetLoop(ServerSocket listener) {
        while (!listener.isClosed()) {
            try {
                Socket socket = listener.accept();
                boolean resetIt = resets.getAndDecrement() > 0;
                Thread.ofVirtual().start(() -> {
                    try {
                        if (resetIt) {
                            resetConnection(socket);
                        } else {
                            forward(socket);
                        }
                    } catch (IOException e) {
                        // the client went away first
                    }
                });
            } catch (IOException e) {
                // closed by stop()
            }
        }
    }

    private static void resetConnection(Socket socket) throws IOException {
        try (socket) {
            InputStream in = socket.getInputStream();
            while (in.read() != '\n') {
                // the request line is read, nothing else
            }
            socket.setSoLinger(true, 0);
        }
    }

    /** Pipes the connection to the HTTP listener, so a request that is not reset is answered like any other. */
    private void forward(Socket client) throws IOException {
        Socket upstream = new Socket(InetAddress.getByName("localhost"), port);
        Thread.ofVirtual().start(() -> pipe(client, upstream));
        pipe(upstream, client);
    }

    private static void pipe(Socket from, Socket to) {
        try (from; to) {
            from.getInputStream().transferTo(to.getOutputStream());
        } catch (IOException e) {
            // one side closed
        }
    }

    private static void closeQuietly(ServerSocket socket) {
        try {
            socket.close();
        } catch (IOException e) {
            // already closed
        }
    }

    /** The server certificate's context, after making the test CA and the certificate once per JVM. */
    private static SSLContext serverContext() throws IOException, GeneralSecurityException {
        TestCa ca = TestCa.in(DIR, "FakeGitHub-Test-CA", PASSWORD);
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(ca.serverStore())) {
            keys.load(in, PASSWORD.toCharArray());
        }
        KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        managers.init(keys, PASSWORD.toCharArray());
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(managers.getKeyManagers(), null, null);
        return context;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            URI uri = exchange.getRequestURI();
            String path = uri.getRawPath();
            String query = uri.getRawQuery();
            requests.add(uri.isAbsolute() ? uri.toString() : query == null ? path : path + "?" + query);
            String accept = exchange.getRequestHeaders().getFirst("Accept");
            acceptHeaders.add(accept == null ? "" : accept);
            CountDownLatch latch = stall;
            if (latch != null) {
                latch.await(10, TimeUnit.SECONDS);
                return;
            }
            if (rateLimited) {
                exchange.getResponseHeaders().add("x-ratelimit-limit", "60");
                exchange.getResponseHeaders().add("x-ratelimit-remaining", "0");
                exchange.getResponseHeaders().add("x-ratelimit-reset", String.valueOf(RATE_LIMIT_RESET));
                send(exchange, 403, "{\"message\":\"API rate limit exceeded\"}");
                return;
            }
            route(exchange, path);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void route(HttpExchange exchange, String path) throws IOException {
        if (path.startsWith("/raw/test/big/")) {
            int size = Integer.parseInt(path.substring("/raw/test/big/".length()));
            exchange.sendResponseHeaders(200, 0);
            byte[] chunk = new byte[8192];
            Arrays.fill(chunk, (byte) 'a');
            try (OutputStream out = exchange.getResponseBody()) {
                for (int left = size; left > 0; left -= chunk.length) {
                    out.write(chunk, 0, Math.min(left, chunk.length));
                }
            }
        } else if (path.equals("/raw/test/redirect")) {
            exchange.getResponseHeaders().add("Location", rawUrl() + "/test/big/1");
            exchange.sendResponseHeaders(302, -1);
        } else if (path.startsWith("/api/git/matching-refs/tags/") && path.endsWith(".")) {
            String minor = path.substring("/api/git/matching-refs/tags/".length(), path.length() - 1);
            String body = resource("refs/" + minor + ".json");
            send(exchange, 200, body == null ? "[]" : body);
        } else if (path.startsWith("/api/git/trees/") && path.endsWith(":docs")) {
            String tag = path.substring("/api/git/trees/".length(), path.length() - ":docs".length());
            sendResource(exchange, "trees/" + tag + ".json");
        } else if (path.startsWith("/raw/") && path.contains("/docs/")) {
            int docs = path.indexOf("/docs/");
            sendResource(exchange, "raw/" + path.substring("/raw/".length(), docs) + "/"
                    + path.substring(docs + "/docs/".length()));
        } else {
            send(exchange, 404, "404: Not Found");
        }
    }

    private void sendResource(HttpExchange exchange, String name) throws IOException {
        String body = name.contains("..") ? null : resource(name);
        send(exchange, body == null ? 404 : 200, body == null ? "404: Not Found" : body);
    }

    private static String resource(String name) throws IOException {
        try (InputStream in = FakeGitHub.class.getResourceAsStream("/fake-github/" + name)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
