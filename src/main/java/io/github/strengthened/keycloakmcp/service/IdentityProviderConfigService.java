package io.github.strengthened.keycloakmcp.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Consumer;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.representations.idm.CertificateRepresentation;
import org.keycloak.representations.idm.IdentityProviderRepresentation;

import io.github.strengthened.keycloakmcp.model.CertificateFormat;
import io.github.strengthened.keycloakmcp.model.IdentityProviderCertificate;
import io.quarkiverse.mcp.server.ToolCallException;

/** Sets up identity providers from the other party's documents and keys. */
@Singleton
public class IdentityProviderConfigService {

    private static final String SAML = "saml";

    /**
     * A provider type Keycloak reads a metadata document for, the document's name, and the config keys every such
     * document gives. Keycloak answers 200 for a JSON document that is not one, so the keys are the only proof.
     */
    private record Metadata(String document, List<String> keys) {
    }

    private static final Metadata DISCOVERY = new Metadata("an OpenID Connect discovery document",
            List.of("authorizationUrl", "tokenUrl"));
    private static final Map<String, Metadata> IMPORTABLE = Map.of("oidc", DISCOVERY, "keycloak-oidc", DISCOVERY,
            "oauth2", DISCOVERY, SAML, new Metadata("SAML metadata", List.of("singleSignOnServiceUrl")));

    @Inject
    @Caller
    Keycloak keycloak;

    @Inject
    IdentityProviderService providers;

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

    /** The SAML service provider descriptor of a provider; no other type has one. */
    public String export(String realm, String alias) {
        String providerId = providers.find(realm, alias).getProviderId();
        if (!SAML.equals(providerId)) {
            throw new ToolCallException("Only a saml provider has a descriptor to export; " + alias + " is of type "
                    + providerId + ".");
        }
        try (Response response = KeycloakErrors
                .call(() -> keycloak.realm(realm).identityProviders().get(alias).export(null))) {
            if (response.getStatusInfo().getFamily() != Response.Status.Family.SUCCESSFUL) {
                throw new ToolCallException("Keycloak could not export identity provider " + alias + ": it returned "
                        + response.getStatus() + ". The Keycloak server log has the cause.");
            }
            return response.readEntity(String.class);
        }
    }

    /**
     * Has Keycloak fetch the provider's signing keys again and says whether it did.
     *
     * @param confirm runs before the request with the keys URL stored in the provider, or empty when the config names
     *        none; it throws to refuse
     */
    public String reloadKeys(String realm, String alias, Consumer<Optional<String>> confirm) {
        IdentityProviderRepresentation provider = providers.find(realm, alias);
        if (!provider.isEnabled()) {
            throw new ToolCallException(
                    "Identity provider " + alias + " is disabled, so Keycloak cannot reload its keys.");
        }
        confirm.accept(keysUrl(provider).map(IdentityProviderConfigService::httpUrl));
        boolean reloaded = KeycloakErrors.call(() -> {
            try {
                return keycloak.realm(realm).identityProviders().get(alias).reloadKeys();
            } catch (WebApplicationException e) {
                if (e.getResponse().getStatus() != 500) {
                    throw e;
                }
                throw new ToolCallException("Keycloak could not reload the keys of identity provider " + alias
                        + ": its keys URL could not be read. The Keycloak server log has the cause.");
            }
        });
        if (reloaded) {
            return "Reloaded the keys of identity provider " + alias + " in realm " + realm;
        }
        return "No keys reloaded for identity provider " + alias + " in realm " + realm + ": it needs "
                + (SAML.equals(provider.getProviderId())
                        ? "useMetadataDescriptorUrl=true and metadataDescriptorUrl"
                        : "useJwksUrl=true and jwksUrl")
                + " in its config.";
    }

    /**
     * Has Keycloak read a certificate, public key or JWKS into the values a provider config takes; stores nothing.
     */
    public IdentityProviderCertificate parseCertificate(String realm, CertificateFormat format, String content) {
        if (PrivateKeys.in(content)) {
            throw new ToolCallException("The content holds a private key, which is never sent to Keycloak. Give the"
                    + " certificate or the public key only.");
        }
        CertificateRepresentation read = KeycloakErrors.call(() -> {
            try {
                return keycloak.proxy(IdentityProvidersProxy.class).uploadCertificate(realm, format.keycloakName(),
                        content.getBytes(StandardCharsets.UTF_8));
            } catch (WebApplicationException e) {
                // Keycloak answers unreadable content with a 400 or a bare 500
                int status = e.getResponse().getStatus();
                if (status != 400 && status != 500) {
                    throw e;
                }
                throw new ToolCallException("Keycloak could not read the content as " + format + ".");
            }
        });
        return new IdentityProviderCertificate(read.getPublicKey(), read.getCertificate(), read.getKid());
    }

    /** The URL Keycloak reads the provider's keys from, as far as its config names one. */
    private static Optional<String> keysUrl(IdentityProviderRepresentation provider) {
        Map<String, String> config = provider.getConfig() == null ? Map.of() : provider.getConfig();
        boolean saml = SAML.equals(provider.getProviderId());
        if (!Boolean.parseBoolean(config.get(saml ? "useMetadataDescriptorUrl" : "useJwksUrl"))) {
            return Optional.empty();
        }
        return Optional.ofNullable(config.get(saml ? "metadataDescriptorUrl" : "jwksUrl"))
                .filter(url -> !url.isBlank());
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
