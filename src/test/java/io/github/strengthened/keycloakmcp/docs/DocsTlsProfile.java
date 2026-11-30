package io.github.strengthened.keycloakmcp.docs;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/** Both docs URLs on {@link FakeGitHub}'s HTTPS listener, trusted through a TLS configuration holding its test CA. */
public class DocsTlsProfile implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of("keycloak-mcp.docs.api-url", "${fake-github.https-url}/api",
                "keycloak-mcp.docs.raw-url", "${fake-github.https-url}/raw",
                "keycloak-mcp.docs.tls-configuration-name", "fake-github",
                "quarkus.tls.fake-github.trust-store.pem.certs", "${fake-github.ca}");
    }
}
