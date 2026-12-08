package io.github.strengthened.keycloakmcp.model;

import java.util.Locale;

/** When a realm requires HTTPS. Keycloak stores the value in lower case. */
public enum SslRequired {
    NONE,
    EXTERNAL,
    ALL;

    public String keycloakValue() {
        return name().toLowerCase(Locale.ROOT);
    }
}
