package io.github.strengthened.keycloakmcp.docs;

import io.smallrye.config.ConfigMapping;

/** Where the Keycloak documentation comes from: GitHub's API and raw file URLs of {@code keycloak/keycloak}. */
@ConfigMapping(prefix = "keycloak-mcp.docs")
public interface DocsConfig {

    /** Off hides every docs surface and stops every outbound docs call. */
    boolean enabled();

    /** {@code https://api.github.com/repos/keycloak/keycloak} or a mirror's equivalent, without a trailing slash. */
    String apiUrl();

    /** {@code https://raw.githubusercontent.com/keycloak/keycloak} or a mirror's equivalent. */
    String rawUrl();
}
