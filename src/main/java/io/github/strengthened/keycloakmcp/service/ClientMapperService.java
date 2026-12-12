package io.github.strengthened.keycloakmcp.service;

import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.ProtocolMappersResource;
import org.keycloak.representations.idm.ClientRepresentation;
import org.keycloak.representations.idm.ProtocolMapperRepresentation;
import org.keycloak.representations.idm.ProtocolMapperTypeRepresentation;

import io.github.strengthened.keycloakmcp.model.ClientDetail;
import io.quarkiverse.mcp.server.ToolCallException;

/** A client's own protocol mappers, its role scope mappings and its example tokens; OpenID Connect clients only. */
@Singleton
public class ClientMapperService {

    private static final String OIDC = "openid-connect";

    @Inject
    @Caller
    Keycloak keycloak;

    @Inject
    ClientService clients;

    @Inject
    ClientScopeMapperService scopeMappers;

    public ClientDetail addMapper(String realm, String clientId, String name, String mapperType,
            Map<String, String> config) {
        ClientRepresentation client = oidcClient(realm, clientId);
        ProtocolMapperTypeRepresentation type = scopeMappers.oidcType(mapperType);
        ClientScopeMapperService.checkConfig(type, config.keySet());
        ClientScopeMapperService.checkRequired(type, config.keySet());
        ProtocolMapperRepresentation mapper = ClientScopeMapperService.newMapper(name, mapperType, config);
        KeycloakErrors.createdId(() -> mappers(realm, client).createMapper(mapper));
        return clients.get(realm, clientId);
    }

    public ClientDetail updateMapper(String realm, String clientId, String name, Map<String, String> config) {
        ClientRepresentation client = oidcClient(realm, clientId);
        ProtocolMapperRepresentation mapper = findMapper(realm, client, name);
        ClientScopeMapperService.checkConfig(scopeMappers.oidcType(mapper.getProtocolMapper()), config.keySet());
        ClientScopeMapperService.merge(mapper, config);
        KeycloakErrors.run(() -> mappers(realm, client).update(mapper.getId(), mapper));
        return clients.get(realm, clientId);
    }

    public void deleteMapper(String realm, String clientId, String name) {
        ClientRepresentation client = oidcClient(realm, clientId);
        String id = findMapper(realm, client, name).getId();
        KeycloakErrors.run(() -> mappers(realm, client).delete(id));
    }

    private ProtocolMappersResource mappers(String realm, ClientRepresentation client) {
        return keycloak.realm(realm).clients().get(client.getId()).getProtocolMappers();
    }

    private static ProtocolMapperRepresentation findMapper(String realm, ClientRepresentation client, String name) {
        return (client.getProtocolMappers() == null ? List.<ProtocolMapperRepresentation> of()
                : client.getProtocolMappers()).stream()
                .filter(mapper -> mapper.getName().equals(name))
                .findFirst()
                .orElseThrow(() -> new ToolCallException("Protocol mapper " + name + " not found in client "
                        + client.getClientId() + " of realm " + realm));
    }

    /** Keycloak stores OpenID Connect mappers on a SAML client without complaint, so the tools refuse it first. */
    ClientRepresentation oidcClient(String realm, String clientId) {
        ClientRepresentation client = clients.find(realm, clientId);
        String protocol = client.getProtocol() == null ? OIDC : client.getProtocol();
        if (!OIDC.equals(protocol)) {
            throw new ToolCallException("Client " + clientId + " is a " + protocol
                    + " client; this tool handles openid-connect clients only. Nothing was changed.");
        }
        return client;
    }
}
