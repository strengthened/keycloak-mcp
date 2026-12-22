package io.github.strengthened.keycloakmcp.service;

import java.util.List;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.PartType;
import org.jboss.resteasy.reactive.RestForm;
import org.keycloak.representations.idm.CertificateRepresentation;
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

    /** Stores nothing: Keycloak only reads the upload. */
    @POST
    @Path("upload-certificate")
    @Produces(MediaType.APPLICATION_JSON)
    CertificateRepresentation uploadCertificate(@PathParam("realm") String realm,
            @RestForm("keystoreFormat") String keystoreFormat,
            @RestForm("file") @PartType(MediaType.APPLICATION_OCTET_STREAM) byte[] file);
}
