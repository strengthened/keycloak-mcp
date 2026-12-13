package io.github.strengthened.keycloakmcp.docs;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ConnectException;
import java.net.ProxySelector;
import java.net.SocketException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodySubscriber;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkus.runtime.Startup;
import io.quarkus.tls.TlsConfiguration;
import io.quarkus.tls.TlsConfigurationRegistry;

/**
 * GETs from the two docs base URLs: no redirects, no credentials, a 3 s limit to connect, a 10 s limit on the whole
 * answer and a size cap per kind of request. Trust and proxy come from the docs settings and apply to this client only; it is
 * built at
 * startup, so an unknown TLS configuration name or a malformed proxy stops the server. Failures become tool errors
 * naming the host. Each request is timed as {@value #NAME} by host, kind
 * and status and traced as a client span named by kind; the doc path never becomes a tag or a span name. No trace
 * context is sent to GitHub.
 */
@Startup
@Singleton
public class DocsHttp {

    static final String NAME = "keycloak.mcp.docs.requests";
    private static final long RETRY_PAUSE = 200;
    private static final Duration DOWN_WINDOW = Duration.ofSeconds(60);
    private static final int MB = 1024 * 1024;

    /** What a request reads: the base URL it goes to, its size cap and its route template for spans. */
    public enum Kind {
        TAGS(true, MB, "/git/matching-refs/tags/{minor}"),
        TREE(true, 8 * MB, "/git/trees/{tag}:docs"),
        FILE(false, MB, "/{tag}/docs/{path}");

        final boolean api;
        final int cap;
        final String template;

        Kind(boolean api, int cap, String template) {
            this.api = api;
            this.cap = cap;
            this.template = template;
        }

        String tag() {
            return name().toLowerCase();
        }
    }

    private final String apiUrl;
    private final String rawUrl;
    private final Duration timeout;
    private final MeterRegistry registry;
    private final Tracer tracer;
    private final HttpClient client;
    private final Clock clock;
    private final Map<String, Down> down = new ConcurrentHashMap<>();

    @Inject
    DocsHttp(DocsConfig config, TlsConfigurationRegistry tls, MeterRegistry registry, Tracer tracer) {
        this(config.apiUrl(), config.rawUrl(), Duration.ofSeconds(3), Duration.ofSeconds(10),
                config.tlsConfigurationName().map(name -> sslContext(tls, name)).orElse(null),
                config.proxy().map(proxy -> new DocsProxySelector(proxy, config.noProxy().orElse(List.of())))
                        .orElse(null),
                registry, tracer);
    }

    /** {@code ssl} null uses the JDK's default context, {@code proxy} null connects directly. */
    DocsHttp(String apiUrl, String rawUrl, Duration connectTimeout, Duration timeout, SSLContext ssl, ProxySelector proxy,
            MeterRegistry registry, Tracer tracer) {
        this(apiUrl, rawUrl, connectTimeout, timeout, ssl, proxy, registry, tracer, Clock.systemUTC());
    }

    DocsHttp(String apiUrl, String rawUrl, Duration connectTimeout, Duration timeout, SSLContext ssl, ProxySelector proxy,
            MeterRegistry registry, Tracer tracer, Clock clock) {
        this.clock = clock;
        this.apiUrl = strip(apiUrl);
        this.rawUrl = strip(rawUrl);
        this.timeout = timeout;
        this.registry = registry;
        this.tracer = tracer;
        HttpClient.Builder client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(connectTimeout);
        if (ssl != null) {
            client.sslContext(ssl);
        }
        if (proxy != null) {
            client.proxy(proxy);
        }
        this.client = client.build();
    }

    private static SSLContext sslContext(TlsConfigurationRegistry tls, String name) {
        TlsConfiguration configuration = tls.get(name).orElseThrow(() -> new IllegalStateException(
                "MCP_DOCS_TLS_CONFIGURATION names " + name + ", but there is no quarkus.tls." + name
                        + ".* configuration"));
        try {
            return configuration.createSSLContext();
        } catch (Exception e) {
            throw new IllegalStateException("TLS configuration " + name + " gives no SSL context: " + e, e);
        }
    }

    /**
     * @param path the part after the kind's base URL, starting with {@code /}; callers build it from parsed versions
     *        and index paths only
     * @return the body of a 2xx answer
     */
    public byte[] get(Kind kind, String path) {
        try {
            return attempt(kind, path, true);
        } catch (Reset reset) {
            try {
                Thread.sleep(RETRY_PAUSE);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw reset;
            }
            return attempt(kind, path, false);
        }
    }

    /** One request; a reset on the first of two attempts is thrown as {@link Reset} and holds nothing. */
    private byte[] attempt(Kind kind, String path, boolean mayRetry) {
        URI uri = URI.create((kind.api ? apiUrl : rawUrl) + path);
        String host = uri.getHost();
        Span span = tracer.spanBuilder("GET docs " + kind.tag()).setSpanKind(SpanKind.CLIENT)
                .setAttribute("http.request.method", "GET").setAttribute("url.full", uri.toString())
                .setAttribute("url.template", kind.template).setAttribute("server.address", host).startSpan();
        long start = System.nanoTime();
        String status = "error";
        try {
            Down held = down.get(host);
            if (held != null && clock.instant().isBefore(held.until)) {
                status = "down";
                throw fail(span, status, held.message + " (not retried until " + held.until + ")" + held.hint);
            }
            HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(timeout).GET();
            if (kind.api) {
                request.header("Accept", "application/vnd.github+json");
            }
            HttpResponse<byte[]> response = client.sendAsync(request.build(), info -> capped(kind.cap))
                    .get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            status = String.valueOf(response.statusCode());
            span.setAttribute("http.response.status_code", (long) response.statusCode());
            if (response.statusCode() / 100 != 2) {
                String message = host + " answered " + status + rateLimit(response);
                if (rateLimited(response)) {
                    hold(host, response.headers().firstValueAsLong("x-ratelimit-reset").stream()
                            .mapToObj(Instant::ofEpochSecond).findFirst().orElse(clock.instant().plus(DOWN_WINDOW)),
                            message, "");
                }
                throw fail(span, status, message);
            }
            return response.body();
        } catch (TimeoutException e) {
            status = "timeout";
            hold(host, clock.instant().plus(DOWN_WINDOW), host + " timed out", hint(host));
            throw fail(span, status, host + " timed out" + hint(host));
        } catch (ExecutionException e) {
            status = switch (e.getCause()) {
                case TooLarge _ -> "too_large";
                case SSLException _ -> "tls";
                case HttpTimeoutException _ -> "timeout";
                case ConnectException _ -> "unreachable";
                case IOException io when isReset(io) -> "reset";
                default -> "error";
            };
            String hint = switch (status) {
                case "tls", "timeout", "unreachable", "reset" -> hint(host);
                default -> "";
            };
            String message = host + switch (status) {
                case "too_large" -> " sent more than " + kind.cap / MB + " MB";
                case "tls" -> " failed the TLS handshake (" + e.getCause().getMessage() + ")";
                case "timeout" -> " timed out";
                case "unreachable" -> " could not be reached";
                case "reset" -> " connection was reset";
                default -> " failed: " + e.getCause().getClass().getSimpleName() + " (" + e.getCause().getMessage()
                        + ")";
            };
            if (status.equals("reset") && mayRetry) {
                throw new Reset(fail(span, status, message + hint));
            }
            if (!hint.isEmpty()) {
                hold(host, clock.instant().plus(DOWN_WINDOW), message, hint);
            }
            throw fail(span, status, message + hint);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw fail(span, status, host + " was interrupted");
        } finally {
            span.end();
            Timer.builder(NAME).tag("host", host).tag("kind", kind.tag()).tag("status", status).register(registry)
                    .record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
        }
    }

    /** What to do when the docs host cannot be reached; appended to the four network failures only. */
    private static String hint(String host) {
        return ". Without access to " + host
                + ", set MCP_DOCS_ENABLED=false, set MCP_DOCS_DIR to a directory of docs, or set MCP_DOCS_API_URL and"
                + " MCP_DOCS_RAW_URL to a mirror.";
    }

    /** The JDK client reports a peer that closes or resets before answering as one of these two. */
    private static boolean isReset(IOException e) {
        String message = e.getMessage() == null ? "" : e.getMessage();
        return message.equals("HTTP/1.1 header parser received no bytes")
                || e instanceof SocketException && message.equalsIgnoreCase("Connection reset");
    }

    /** Lets the next call to each host go to the network. */
    void forgetDownHosts() {
        down.clear();
    }

    /** Fails every call to {@code host} at once until {@code until}, with {@code message} and {@code hint}. */
    private void hold(String host, Instant until, String message, String hint) {
        down.put(host, new Down(until, message, hint));
    }

    /** A failed first attempt that {@link #get} retries; the caller never sees it. */
    private static final class Reset extends ToolCallException {
        Reset(ToolCallException cause) {
            super(cause.getMessage());
        }
    }

    private record Down(Instant until, String message, String hint) {
    }

    private static ToolCallException fail(Span span, String errorType, String message) {
        span.setStatus(StatusCode.ERROR).setAttribute("error.type", errorType);
        return new ToolCallException("Keycloak docs unavailable: " + message);
    }

    private static boolean rateLimited(HttpResponse<?> response) {
        return (response.statusCode() == 403 || response.statusCode() == 429)
                && response.headers().firstValue("x-ratelimit-remaining").filter("0"::equals).isPresent();
    }

    private static String rateLimit(HttpResponse<?> response) {
        return rateLimited(response) ? response.headers().firstValueAsLong("x-ratelimit-reset")
                .stream().mapToObj(reset -> " (GitHub API rate limit, resets at " + Instant.ofEpochSecond(reset) + ")")
                .findFirst().orElse(" (GitHub API rate limit)") : "";
    }

    private static String strip(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    /** Collects the body and fails with {@link TooLarge} as soon as it passes {@code cap} bytes. */
    private static BodySubscriber<byte[]> capped(int cap) {
        return new BodySubscriber<>() {
            final ByteArrayOutputStream seen = new ByteArrayOutputStream();
            final CompletableFuture<byte[]> body = new CompletableFuture<>();
            Flow.Subscription subscription;

            @Override
            public CompletionStage<byte[]> getBody() {
                return body;
            }

            @Override
            public void onSubscribe(Flow.Subscription subscription) {
                this.subscription = subscription;
                subscription.request(Long.MAX_VALUE);
            }

            @Override
            public void onNext(List<ByteBuffer> buffers) {
                if (body.isDone()) {
                    return;
                }
                for (ByteBuffer buffer : buffers) {
                    if (seen.size() + buffer.remaining() > cap) {
                        subscription.cancel();
                        body.completeExceptionally(new TooLarge());
                        return;
                    }
                    byte[] chunk = new byte[buffer.remaining()];
                    buffer.get(chunk);
                    seen.writeBytes(chunk);
                }
            }

            @Override
            public void onError(Throwable error) {
                body.completeExceptionally(error);
            }

            @Override
            public void onComplete() {
                body.complete(seen.toByteArray());
            }
        };
    }

    /** The body passed the kind's cap. */
    static final class TooLarge extends IOException {
        TooLarge() {
            super("body above the size cap");
        }
    }
}
