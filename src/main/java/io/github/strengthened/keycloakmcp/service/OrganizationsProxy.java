package io.github.strengthened.keycloakmcp.service;

import java.util.List;
import java.util.Map;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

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

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    Response create(@PathParam("realm") String realm, Map<String, Object> organization);

    @PUT
    @Path("{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    Response update(@PathParam("realm") String realm, @PathParam("id") String id, Map<String, Object> organization);

    @DELETE
    @Path("{id}")
    Response delete(@PathParam("realm") String realm, @PathParam("id") String id);

    @GET
    @Path("{id}/members/count")
    @Produces(MediaType.APPLICATION_JSON)
    long memberCount(@PathParam("realm") String realm, @PathParam("id") String id);

    @GET
    @Path("{id}/members")
    @Produces(MediaType.APPLICATION_JSON)
    List<Map<String, Object>> members(@PathParam("realm") String realm, @PathParam("id") String id,
            @QueryParam("search") String search, @QueryParam("membershipType") String membershipType,
            @QueryParam("first") Integer first, @QueryParam("max") Integer max);

    @GET
    @Path("{id}/members/{userId}")
    @Produces(MediaType.APPLICATION_JSON)
    Map<String, Object> member(@PathParam("realm") String realm, @PathParam("id") String id,
            @PathParam("userId") String userId);

    /** The body is the user id as a JSON string. */
    @POST
    @Path("{id}/members")
    @Consumes(MediaType.APPLICATION_JSON)
    Response addMember(@PathParam("realm") String realm, @PathParam("id") String id, String userId);

    /** The body is {@code "MANAGED"} or {@code "UNMANAGED"} with its JSON quotes. */
    @PUT
    @Path("{id}/members/{userId}/membership-type")
    @Consumes(MediaType.APPLICATION_JSON)
    Response setMembershipType(@PathParam("realm") String realm, @PathParam("id") String id,
            @PathParam("userId") String userId, String membershipType);

    @DELETE
    @Path("{id}/members/{userId}")
    Response removeMember(@PathParam("realm") String realm, @PathParam("id") String id,
            @PathParam("userId") String userId);

    @GET
    @Path("members/{userId}/organizations")
    @Produces(MediaType.APPLICATION_JSON)
    List<Map<String, Object>> userOrganizations(@PathParam("realm") String realm, @PathParam("userId") String userId,
            @QueryParam("briefRepresentation") Boolean briefRepresentation);

    @GET
    @Path("{id}/identity-providers")
    @Produces(MediaType.APPLICATION_JSON)
    List<Map<String, Object>> identityProviders(@PathParam("realm") String realm, @PathParam("id") String id);

    /** The body is the provider alias as a JSON string. */
    @POST
    @Path("{id}/identity-providers")
    @Consumes(MediaType.APPLICATION_JSON)
    Response link(@PathParam("realm") String realm, @PathParam("id") String id, String alias);

    /** The body holds {@code autoMembership} and {@code membershipType}. */
    @PUT
    @Path("{id}/identity-providers/{alias}")
    @Consumes(MediaType.APPLICATION_JSON)
    Response updateLink(@PathParam("realm") String realm, @PathParam("id") String id,
            @PathParam("alias") String alias, Map<String, Object> settings);

    @DELETE
    @Path("{id}/identity-providers/{alias}")
    Response unlink(@PathParam("realm") String realm, @PathParam("id") String id, @PathParam("alias") String alias);

    /** Answers 204 with no body; without {@code clientId} Keycloak uses the account client. */
    @POST
    @Path("{id}/members/invite-user")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    Response inviteUser(@PathParam("realm") String realm, @PathParam("id") String id,
            @FormParam("email") String email, @FormParam("firstName") String firstName,
            @FormParam("lastName") String lastName, @QueryParam("client_id") String clientId);

    /** {@code status} is case sensitive: PENDING or EXPIRED; {@code email} matches exactly, ignoring case. */
    @GET
    @Path("{id}/invitations")
    @Produces(MediaType.APPLICATION_JSON)
    List<Map<String, Object>> invitations(@PathParam("realm") String realm, @PathParam("id") String id,
            @QueryParam("status") String status, @QueryParam("email") String email,
            @QueryParam("search") String search, @QueryParam("first") Integer first, @QueryParam("max") Integer max);

    @GET
    @Path("{id}/invitations/{invitationId}")
    @Produces(MediaType.APPLICATION_JSON)
    Map<String, Object> invitation(@PathParam("realm") String realm, @PathParam("id") String id,
            @PathParam("invitationId") String invitationId);

    /** Deletes the invitation and invites its email again, under a new id. */
    @POST
    @Path("{id}/invitations/{invitationId}/resend")
    Response resendInvitation(@PathParam("realm") String realm, @PathParam("id") String id,
            @PathParam("invitationId") String invitationId);

    @DELETE
    @Path("{id}/invitations/{invitationId}")
    Response deleteInvitation(@PathParam("realm") String realm, @PathParam("id") String id,
            @PathParam("invitationId") String invitationId);
}
