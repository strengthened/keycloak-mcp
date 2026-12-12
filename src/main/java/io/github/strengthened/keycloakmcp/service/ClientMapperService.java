package io.github.strengthened.keycloakmcp.service;

import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.ProtocolMappersResource;
import org.keycloak.admin.client.resource.RoleScopeResource;
import org.keycloak.admin.client.resource.RolesResource;
import org.keycloak.representations.idm.ClientRepresentation;
import org.keycloak.representations.idm.ProtocolMapperRepresentation;
import org.keycloak.representations.idm.ProtocolMapperTypeRepresentation;
import org.keycloak.representations.idm.RoleRepresentation;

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

    /** {@code roleClientId} null means a realm role. A role already mapped stays as it is. */
    public ClientDetail addScopeMapping(String realm, String clientId, String role, String roleClientId) {
        ClientRepresentation client = oidcClient(realm, clientId);
        RoleScopeResource scope = scope(realm, client, roleClientId);
        RoleRepresentation found = role(realm, roleClientId, role);
        KeycloakErrors.run(() -> scope.add(List.of(found)));
        return clients.get(realm, clientId);
    }

    /** Keycloak answers the removal of a role that is not mapped with 204, so the tool checks first. */
    public RoleRepresentation scopeMapping(String realm, String clientId, String role, String roleClientId) {
        ClientRepresentation client = oidcClient(realm, clientId);
        return KeycloakErrors.call(() -> scope(realm, client, roleClientId).listAll()).stream()
                .filter(mapped -> mapped.getName().equals(role))
                .findFirst()
                .orElseThrow(() -> new ToolCallException("Role " + role + ofClient(roleClientId)
                        + " is not a scope mapping of client " + clientId + " in realm " + realm
                        + ". Nothing was changed."));
    }

    public ClientDetail removeScopeMapping(String realm, String clientId, String role, String roleClientId) {
        RoleRepresentation mapped = scopeMapping(realm, clientId, role, roleClientId);
        ClientRepresentation client = oidcClient(realm, clientId);
        KeycloakErrors.run(() -> scope(realm, client, roleClientId).remove(List.of(mapped)));
        return clients.get(realm, clientId);
    }

    private RoleScopeResource scope(String realm, ClientRepresentation client, String roleClientId) {
        var mappings = keycloak.realm(realm).clients().get(client.getId()).getScopeMappings();
        return roleClientId == null ? mappings.realmLevel()
                : mappings.clientLevel(clients.find(realm, roleClientId).getId());
    }

    /** Keycloak needs the stored role in the body; a name alone gives a 500. */
    private RoleRepresentation role(String realm, String roleClientId, String name) {
        RolesResource roles = roleClientId == null ? keycloak.realm(realm).roles()
                : keycloak.realm(realm).clients().get(clients.find(realm, roleClientId).getId()).roles();
        return KeycloakErrors.call(() -> roles.list(name, true).stream()
                .filter(role -> role.getName().equals(name))
                .findFirst()
                .orElseThrow(() -> new ToolCallException("Role " + name + ofClient(roleClientId)
                        + " not found in realm " + realm)));
    }

    private static String ofClient(String roleClientId) {
        return roleClientId == null ? "" : " of client " + roleClientId;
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
