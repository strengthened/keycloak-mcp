package io.github.strengthened.keycloakmcp.service;

import java.util.List;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.keycloak.representations.idm.UserRepresentation;

/**
 * A realm's user search and count with every filter at once; no method of the admin client 26.0.12 takes them all.
 */
@Path("/admin/realms/{realm}/users")
public interface UsersProxy {

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    List<UserRepresentation> search(@PathParam("realm") String realm, @QueryParam("search") String search,
            @QueryParam("username") String username, @QueryParam("email") String email,
            @QueryParam("firstName") String firstName, @QueryParam("lastName") String lastName,
            @QueryParam("exact") Boolean exact, @QueryParam("enabled") Boolean enabled,
            @QueryParam("emailVerified") Boolean emailVerified, @QueryParam("idpAlias") String idpAlias,
            @QueryParam("idpUserId") String idpUserId, @QueryParam("q") String q,
            @QueryParam("createdAfter") String createdAfter, @QueryParam("createdBefore") String createdBefore,
            @QueryParam("first") Integer first, @QueryParam("max") Integer max,
            @QueryParam("briefRepresentation") Boolean briefRepresentation);

    @GET
    @Path("count")
    @Produces(MediaType.APPLICATION_JSON)
    Integer count(@PathParam("realm") String realm, @QueryParam("search") String search,
            @QueryParam("username") String username, @QueryParam("email") String email,
            @QueryParam("firstName") String firstName, @QueryParam("lastName") String lastName,
            @QueryParam("exact") Boolean exact, @QueryParam("enabled") Boolean enabled,
            @QueryParam("emailVerified") Boolean emailVerified, @QueryParam("idpAlias") String idpAlias,
            @QueryParam("idpUserId") String idpUserId, @QueryParam("q") String q,
            @QueryParam("createdAfter") String createdAfter, @QueryParam("createdBefore") String createdBefore);
}
