package io.github.strengthened.keycloakmcp.service;

import java.util.Map;
import java.util.Set;

import org.eclipse.microprofile.config.spi.ConfigSource;

/**
 * Serves the {@value #TLS_NAME} TLS configuration from {@code KEYCLOAK_CA_FILE}, a PEM bundle, and names it for the
 * admin client, OIDC and the OIDC client. Unset or blank serves nothing, so every Keycloak connection keeps the JDK's
 * cacerts: the TLS registry refuses a PEM trust store with no file, so the properties cannot sit in
 * application.properties with an empty default. The variable is read on every lookup, never cached, because a native
 * image runs this class' static initialization at build time.
 */
public class KeycloakCaConfigSource implements ConfigSource {

    static final String VARIABLE = "KEYCLOAK_CA_FILE";
    /** The TLS configuration that {@link CallerKeycloak} also reads. */
    public static final String TLS_NAME = "keycloak";

    @Override
    public Set<String> getPropertyNames() {
        return properties().keySet();
    }

    @Override
    public String getValue(String propertyName) {
        return properties().get(propertyName);
    }

    private static Map<String, String> properties() {
        String file = System.getProperty(VARIABLE, System.getenv(VARIABLE));
        if (file == null || file.isBlank()) {
            return Map.of();
        }
        return Map.of(
                "quarkus.tls." + TLS_NAME + ".trust-store.pem.certs", file.strip(),
                "quarkus.keycloak.admin-client.tls-configuration-name", TLS_NAME,
                "quarkus.oidc.tls.tls-configuration-name", TLS_NAME,
                "quarkus.oidc-client.tls.tls-configuration-name", TLS_NAME);
    }

    @Override
    public String getName() {
        return KeycloakCaConfigSource.class.getSimpleName();
    }

    @Override
    public int getOrdinal() {
        // Below application.properties (250), which leaves these properties to this source
        return 200;
    }
}
