package io.github.strengthened.keycloakmcp.model;

/** How a client has a client scope: always in its tokens, or only when it asks with the scope parameter. */
public enum ClientScopeType {
    DEFAULT,
    OPTIONAL
}
