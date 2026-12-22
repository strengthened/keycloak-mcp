package io.github.strengthened.keycloakmcp.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.keycloak.representations.idm.IdentityProviderRepresentation;

import io.quarkiverse.mcp.server.ToolCallException;

/** Which URL Keycloak 26.8.4 fetches on a key reload, per provider type. */
class IdentityProviderConfigServiceTest {

    static final String STORED = "https://idp.example/certs";

    static Optional<String> keysUrl(String providerId, Map<String, String> config) {
        IdentityProviderRepresentation provider = new IdentityProviderRepresentation();
        provider.setAlias("corp");
        provider.setProviderId(providerId);
        provider.setConfig(new HashMap<>(config));
        return IdentityProviderConfigService.keysUrl(provider);
    }

    @Test
    void oidcTypesReadTheStoredJwksUrlOnlyWhenTheyUseIt() {
        Map<String, String> config = Map.of("useJwksUrl", "true", "jwksUrl", STORED);
        for (String type : new String[] { "oidc", "keycloak-oidc", "gitlab" }) {
            assertEquals(Optional.of(STORED), keysUrl(type, config), type);
            assertEquals(Optional.empty(), keysUrl(type, Map.of("jwksUrl", STORED)), type);
        }
    }

    @Test
    void defaultTrustReadsTheJwksUrlWithoutUseJwksUrlToo() {
        assertEquals(Optional.of(STORED), keysUrl("default-trust", Map.of("jwksUrl", STORED)));
        assertEquals(Optional.empty(), keysUrl("default-trust", Map.of("jwksUrl", STORED, "useJwksUrl", "false")));
    }

    @Test
    void samlReadsTheMetadataUrl() {
        assertEquals(Optional.of(STORED), keysUrl("saml",
                Map.of("useMetadataDescriptorUrl", "true", "metadataDescriptorUrl", STORED)));
        assertEquals(Optional.empty(), keysUrl("saml", Map.of("useJwksUrl", "true", "jwksUrl", STORED)));
    }

    @Test
    void googleAndLinkedInReadTheirOwnUrlWhateverTheConfigSays() {
        Map<String, String> config = Map.of("useJwksUrl", "false", "jwksUrl", STORED);

        assertEquals(Optional.of("https://www.googleapis.com/oauth2/v3/certs"), keysUrl("google", config));
        assertEquals(Optional.of("https://www.linkedin.com/oauth/.well-known/openid-configuration"),
                keysUrl("linkedin-openid-connect", config));
    }

    @Test
    void refusesATypeWhoseKeysKeycloakDoesNotReload() {
        for (String type : new String[] { "spiffe", "kubernetes", "oauth2", "someone-elses-spi" }) {
            ToolCallException refusal = assertThrows(ToolCallException.class,
                    () -> keysUrl(type, Map.of("useJwksUrl", "true", "jwksUrl", STORED)), type);
            assertEquals("Keycloak cannot reload keys for a " + type + " provider; reloadIdentityProviderKeys takes "
                    + "default-trust, gitlab, google, keycloak-oidc, linkedin-openid-connect, oidc, saml.",
                    refusal.getMessage());
        }
    }
}
