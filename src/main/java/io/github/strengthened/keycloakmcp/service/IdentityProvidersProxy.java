package io.github.strengthened.keycloakmcp.service;

import java.util.List;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.keycloak.representations.idm.IdentityProviderRepresentation;

/** The identity provider calls the admin client has no method for, such as the list's type and capability filters. */
@Path("/admin/realms/{realm}/identity-provider")
public interface IdentityProvidersProxy {

    @GET
    @Path("instances")
    @Produces(MediaType.APPLICATION_JSON)
    List<IdentityProviderRepresentation> list(@PathParam("realm") String realm, @QueryParam("search") String search,
            @QueryParam("type") String type, @QueryParam("capability") String capability,
            @QueryParam("realmOnly") Boolean realmOnly, @QueryParam("first") Integer first,
            @QueryParam("max") Integer max);
}
