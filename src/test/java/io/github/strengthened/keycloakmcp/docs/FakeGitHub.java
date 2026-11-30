package io.github.strengthened.keycloakmcp.docs;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/**
 * A fake of the two GitHub URLs the docs client reads, serving {@code src/test/resources/fake-github/}: tag lists
 * from {@code refs/<major>.<minor>.json} (a minor without a file answers {@code []}), trees from
 * {@code trees/<tag>.json} and files from {@code raw/<tag>/<path>}. {@code /raw/test/big/<n>} answers {@code n}
 * bytes without a length, {@code /raw/test/redirect} answers 302. It records every request path and can answer 403
 * with GitHub's rate-limit headers, stall, or stop. It is a global test resource: the app starts with both URLs
 * pointed at it, once for every test class.
 */
@QuarkusTestResource(FakeGitHub.class)
public class FakeGitHub implements QuarkusTestResourceLifecycleManager {

    /** {@code x-ratelimit-reset} of the rate-limited answer: 2026-01-01T00:00:00Z. */
    static final long RATE_LIMIT_RESET = 1767225600L;

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<String> acceptHeaders = new CopyOnWriteArrayList<>();
    private volatile boolean rateLimited;
    private volatile CountDownLatch stall;
    private HttpServer server;
    private int port;

    @Override
    public Map<String, String> start() {
        port = 0;
        listen();
        port = server.getAddress().getPort();
        return Map.of("keycloak-mcp.docs.api-url", apiUrl(), "keycloak-mcp.docs.raw-url", rawUrl());
    }

    @Override
    public void stop() {
        release();
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    /** Listens again on the same port after {@link #stop()}. */
    public void restart() {
        if (server == null) {
            listen();
        }
    }

    public String apiUrl() {
        return "http://localhost:" + port + "/api";
    }

    public String rawUrl() {
        return "http://localhost:" + port + "/raw";
    }

    /** Request paths with their query strings, in arrival order. */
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
        } catch (IOException e) {
            throw new IllegalStateException("FakeGitHub could not listen on port " + port, e);
        }
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", this::handle);
        server.start();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getRawPath();
            String query = exchange.getRequestURI().getRawQuery();
            requests.add(query == null ? path : path + "?" + query);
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
