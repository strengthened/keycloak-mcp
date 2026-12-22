package io.github.strengthened.keycloakmcp.model;

import java.util.List;
import java.util.Map;

/** A role as an update left it, with its attributes. */
public record UpdatedRole(String id, String name, String description, boolean composite, boolean clientRole,
        Map<String, List<String>> attributes) {
}
