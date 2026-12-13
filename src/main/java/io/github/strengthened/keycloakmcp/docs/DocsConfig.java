package io.github.strengthened.keycloakmcp.docs;

import java.util.List;
import java.util.Optional;

import io.smallrye.config.ConfigMapping;

/**
 * Where the Keycloak documentation comes from (GitHub's API and raw file URLs of {@code keycloak/keycloak}) and how
 * the docs client reaches it. The trust and proxy settings apply to the docs client only.
 */
@ConfigMapping(prefix = "keycloak-mcp.docs")
public interface DocsConfig {

    /** Off hides every docs surface and stops every outbound docs call. */
    boolean enabled();

    /** {@code https://api.github.com/repos/keycloak/keycloak} or a mirror's equivalent, without a trailing slash. */
    String apiUrl();

    /** {@code https://raw.githubusercontent.com/keycloak/keycloak} or a mirror's equivalent. */
    String rawUrl();

    /**
     * A directory with one folder per release tag, {@code
     * <dir>
     * /26.8.2/docs/...}, read before the network. Startup
     * fails when it is set and is not a readable directory.
     */
    Optional<String> dir();

    /**
     * False serves {@link #dir()} only: no docs request leaves the server. Startup fails when it is false and no
     * directory is set.
     */
    boolean network();

    /** A TLS registry configuration whose trust store replaces the JDK's; a name the registry lacks stops startup. */
    Optional<String> tlsConfigurationName();

    /** {@code host:port} of an HTTP proxy for both URLs. */
    Optional<String> proxy();

    /** Host names, or {@code .suffix} entries, reached directly despite {@link #proxy()}. */
    Optional<List<String>> noProxy();
}
