package io.github.strengthened.keycloakmcp.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.WebApplicationException;

import org.keycloak.admin.client.Keycloak;

import io.quarkiverse.mcp.server.ToolCallException;

/** Sets up identity providers from the other party's documents and keys. */
@Singleton
public class IdentityProviderConfigService {

    /**
     * A provider type Keycloak reads a metadata document for, the document's name, and the config keys every such
     * document gives. Keycloak answers 200 for a JSON document that is not one, so the keys are the only proof.
     */
    private record Metadata(String document, List<String> keys) {
    }

    private static final Metadata DISCOVERY = new Metadata("an OpenID Connect discovery document",
            List.of("authorizationUrl", "tokenUrl"));
    private static final Map<String, Metadata> IMPORTABLE = Map.of("oidc", DISCOVERY, "keycloak-oidc", DISCOVERY,
            "oauth2", DISCOVERY, "saml", new Metadata("SAML metadata", List.of("singleSignOnServiceUrl")));

    @Inject
    @Caller
    Keycloak keycloak;

    /**
     * Has Keycloak fetch {@code url} and returns the config it reads from the document; creates nothing.
     *
     * @param confirm runs with the URL as it will be requested, before the request; it throws to refuse
     */
    public Map<String, String> importConfig(String realm, String providerId, String url,
            Consumer<String> confirm) {
        Metadata metadata = IMPORTABLE.get(providerId);
        if (metadata == null) {
            throw new ToolCallException("Keycloak imports a config only for oidc, keycloak-oidc, oauth2, saml, not for "
                    + providerId + ".");
        }
        String target = httpUrl(url);
        confirm.accept(target);
        Map<String, String> config = KeycloakErrors.call(() -> {
            try {
                return keycloak.realm(realm).identityProviders()
                        .importFrom(Map.<String, Object> of("providerId", providerId, "fromUrl", target));
            } catch (WebApplicationException e) {
                // Keycloak answers every failed fetch or parse with a bare 500
                if (e.getResponse().getStatus() != 500) {
                    throw e;
                }
                throw new ToolCallException("Keycloak could not import from " + target + ": it must answer with "
                        + metadata.document() + ", without a redirect. The Keycloak server log has the cause.");
            }
        });
        if (!config.keySet().containsAll(metadata.keys())) {
            throw new ToolCallException(target + " is not " + metadata.document() + ": it gives no "
                    + String.join(" and ", metadata.keys()) + ".");
        }
        return new TreeMap<>(config);
    }

    /** The URL in ASCII form, so the confirmation question shows no invisible or look-alike characters. */
    static String httpUrl(String url) {
        try {
            URI uri = new URI(url);
            if (("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getRawUserInfo() == null) {
                return uri.toASCIIString();
            }
        } catch (URISyntaxException e) {
            // refused below
        }
        throw new ToolCallException("The URL must be an absolute http or https URL with a host and without user info.");
    }
}
