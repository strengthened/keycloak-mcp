package io.github.strengthened.keycloakmcp.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** KEYCLOAK_CA_FILE as a system property, which the source reads before the environment variable. */
class KeycloakCaConfigSourceTest {

    static final Map<String, String> SET = Map.of(
            "quarkus.tls.keycloak.trust-store.pem.certs", "/etc/ca/ca.crt",
            "quarkus.keycloak.admin-client.tls-configuration-name", "keycloak",
            "quarkus.oidc.tls.tls-configuration-name", "keycloak",
            "quarkus.oidc-client.tls.tls-configuration-name", "keycloak");

    final KeycloakCaConfigSource source = new KeycloakCaConfigSource();

    @AfterEach
    void clear() {
        System.clearProperty(KeycloakCaConfigSource.VARIABLE);
    }

    @Test
    void aCaFileNamesTheKeycloakTlsConfigurationForEveryKeycloakConnection() {
        System.setProperty(KeycloakCaConfigSource.VARIABLE, " /etc/ca/ca.crt ");

        assertEquals(SET.keySet(), source.getPropertyNames());
        SET.forEach((name, value) -> assertEquals(value, source.getValue(name), name));
    }

    @Test
    void blankServesNothing() {
        System.setProperty(KeycloakCaConfigSource.VARIABLE, " ");

        assertTrue(source.getPropertyNames().isEmpty());
        SET.keySet().forEach(name -> assertNull(source.getValue(name), name));
    }

    @Test
    void unsetServesNothing() {
        assumeTrue(System.getenv(KeycloakCaConfigSource.VARIABLE) == null, "KEYCLOAK_CA_FILE is set in this environment");

        assertTrue(source.getPropertyNames().isEmpty());
        SET.keySet().forEach(name -> assertNull(source.getValue(name), name));
    }

    @Test
    void servesOnlyItsOwnProperties() {
        System.setProperty(KeycloakCaConfigSource.VARIABLE, "/etc/ca/ca.crt");

        assertNull(source.getValue("quarkus.tls.trust-store.pem.certs"));
        assertEquals("KeycloakCaConfigSource", source.getName());
        assertEquals(200, source.getOrdinal());
    }
}
