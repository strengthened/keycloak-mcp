package io.github.strengthened.keycloakmcp.service;

import java.util.List;
import java.util.Map;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

/**
 * A realm's organizations as raw JSON. The admin client 26.0.12 lacks fields Keycloak 26.8 sends (a domain's
 * {@code autoRedirect} and {@code identityProviderAlias}, a provider's {@code organizationLinks}), so a typed
 * read-modify-write would drop them.
 */
@Path("/admin/realms/{realm}/organizations")
public interface OrganizationsProxy {

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    List<Map<String, Object>> search(@PathParam("realm") String realm, @QueryParam("search") String search,
            @QueryParam("exact") Boolean exact, @QueryParam("first") Integer first, @QueryParam("max") Integer max,
            @QueryParam("briefRepresentation") Boolean briefRepresentation);

    @GET
    @Path("{id}")
    @Produces(MediaType.APPLICATION_JSON)
    Map<String, Object> get(@PathParam("realm") String realm, @PathParam("id") String id);

    @GET
    @Path("{id}/members/count")
    @Produces(MediaType.APPLICATION_JSON)
    long memberCount(@PathParam("realm") String realm, @PathParam("id") String id);

    @GET
    @Path("{id}/identity-providers")
    @Produces(MediaType.APPLICATION_JSON)
    List<Map<String, Object>> identityProviders(@PathParam("realm") String realm, @PathParam("id") String id);
}
