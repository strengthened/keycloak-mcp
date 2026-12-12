package io.github.strengthened.keycloakmcp.model;

/** What new clients of a realm get a client scope as: always in their tokens, on request, or not at all. */
public enum ScopeType {
    DEFAULT,
    OPTIONAL,
    NONE
}
