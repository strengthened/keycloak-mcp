package io.github.strengthened.keycloakmcp.service;

import java.util.Map;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

/**
 * A client's example tokens as raw JSON. The admin client's typed {@code AccessToken} and {@code IDToken} would
 * reshape the claims (custom ones, nulls), so the tool reads the maps Keycloak sends.
 */
@Path("/admin/realms/{realm}/clients/{id}/evaluate-scopes")
public interface ClientScopeEvaluateProxy {

    @GET
    @Path("generate-example-access-token")
    @Produces(MediaType.APPLICATION_JSON)
    Map<String, Object> accessToken(@PathParam("realm") String realm, @PathParam("id") String id,
            @QueryParam("userId") String userId, @QueryParam("scope") String scope);

    @GET
    @Path("generate-example-id-token")
    @Produces(MediaType.APPLICATION_JSON)
    Map<String, Object> idToken(@PathParam("realm") String realm, @PathParam("id") String id,
            @QueryParam("userId") String userId, @QueryParam("scope") String scope);

    @GET
    @Path("generate-example-userinfo")
    @Produces(MediaType.APPLICATION_JSON)
    Map<String, Object> userinfo(@PathParam("realm") String realm, @PathParam("id") String id,
            @QueryParam("userId") String userId, @QueryParam("scope") String scope);
}
