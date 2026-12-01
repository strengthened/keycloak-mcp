package io.github.strengthened.keycloakmcp.model;

/** {@code docsTag} and {@code exactMatch} are null when docs are off or the version has no docs tag. */
public record ServerVersion(String version, String docsTag, Boolean exactMatch) {
}
