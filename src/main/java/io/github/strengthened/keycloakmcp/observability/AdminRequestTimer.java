package io.github.strengthened.keycloakmcp.observability;

import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;

import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;
import jakarta.ws.rs.client.ClientResponseContext;
import jakarta.ws.rs.client.ClientResponseFilter;
import jakarta.ws.rs.client.WebTarget;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.spi.ResteasyClientProvider;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.quarkus.runtime.StartupEvent;

/**
 * Times every Keycloak Admin API request as {@value #NAME}, tagged with the method, the route template from
 * {@link AdminRoutes} and the status. Micrometer doesn't instrument the admin clients, so at startup this wraps the
 * client provider every {@link Keycloak} instance is built with and registers itself on each new client. The token
 * endpoint and other non-admin calls are not timed.
 */
@Singleton
public class AdminRequestTimer implements ClientRequestFilter, ClientResponseFilter {

    static final String NAME = "keycloak.mcp.admin.requests";
    private static final String START = AdminRequestTimer.class.getName() + ".start";

    @Inject
    MeterRegistry registry;

    void install(@Observes StartupEvent event) {
        ResteasyClientProvider current = Keycloak.getClientProvider();
        if (!(current instanceof Timed)) {
            Keycloak.setClientProvider(new Timed(current, this));
        }
    }

    @Override
    public void filter(ClientRequestContext request) {
        request.setProperty(START, System.nanoTime());
    }

    @Override
    public void filter(ClientRequestContext request, ClientResponseContext response) {
        String route = AdminRoutes.template(request.getUri().getRawPath());
        if (!route.startsWith("/admin") || !(request.getProperty(START) instanceof Long start)) {
            return;
        }
        Timer.builder(NAME)
                .tag("method", request.getMethod())
                .tag("route", route)
                .tag("status", String.valueOf(response.getStatus()))
                .register(registry)
                .record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
    }

    /** Delegates to the provider Quarkus configured, and registers the timer on every client it builds. */
    record Timed(ResteasyClientProvider delegate, AdminRequestTimer timer) implements ResteasyClientProvider {

        @Override
        public Client newRestEasyClient(Object messageHandler, SSLContext sslContext, boolean disableTrustManager) {
            return delegate.newRestEasyClient(messageHandler, sslContext, disableTrustManager).register(timer);
        }

        @Override
        public <R> R targetProxy(WebTarget target, Class<R> targetClass) {
            return delegate.targetProxy(target, targetClass);
        }
    }
}
