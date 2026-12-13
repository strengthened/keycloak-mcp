package io.github.strengthened.keycloakmcp.docs;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.Test;

import io.github.strengthened.keycloakmcp.docs.DocsHttp.Kind;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.opentelemetry.api.trace.TracerProvider;
import io.quarkiverse.mcp.server.ToolCallException;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/**
 * The docs client trusts what its TLS configuration names: {@link FakeGitHub}'s HTTPS listener answers the
 * configured client and fails the JDK's default trust store, naming the host.
 */
@QuarkusTest
@TestProfile(DocsTlsProfile.class)
class DocsTlsTest {

    static final String TAGS = "/git/matching-refs/tags/26.8.";

    @Inject
    DocsHttp http;
    @ConfigProperty(name = "fake-github.https-url")
    String httpsUrl;

    @Test
    void theConfiguredTrustStoreReachesTheTestCa() {
        String body = new String(http.get(Kind.TAGS, TAGS));

        assertTrue(body.contains("refs/tags/26.8.2"), body);
    }

    @Test
    void theJdkTrustStoreFailsNamingTheHost() {
        DocsHttp untrusting = new DocsHttp(httpsUrl + "/api", httpsUrl + "/raw", Duration.ofSeconds(5), Duration.ofSeconds(5),
                null, null,
                new SimpleMeterRegistry(), TracerProvider.noop().get("test"));

        ToolCallException e = assertThrows(ToolCallException.class, () -> untrusting.get(Kind.TAGS, TAGS));

        assertTrue(e.getMessage().startsWith("Keycloak docs unavailable: localhost failed the TLS handshake"),
                e.getMessage());
        assertTrue(e.getMessage().endsWith(". Without access to localhost, set MCP_DOCS_ENABLED=false, set "
                + "MCP_DOCS_DIR to a directory of docs, or set MCP_DOCS_API_URL and MCP_DOCS_RAW_URL to a mirror."),
                e.getMessage());
    }
}
