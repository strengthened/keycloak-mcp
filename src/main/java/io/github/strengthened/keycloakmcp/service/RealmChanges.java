package io.github.strengthened.keycloakmcp.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.keycloak.representations.idm.RealmRepresentation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.quarkiverse.mcp.server.ToolCallException;

/**
 * The settings a realm update changes: the patch's fields whose value differs from the realm's, in the patch's order.
 * Fields are the realm representation's JSON names, which the tool arguments share.
 */
public final class RealmChanges {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final JsonNode before;
    private final Map<String, Object> patch;

    private RealmChanges(JsonNode before, Map<String, Object> patch) {
        this.before = before;
        this.patch = patch;
    }

    /** The changes {@code patch} (JSON field to value, nulls skipped) makes to {@code current}. */
    public static RealmChanges of(RealmRepresentation current, Map<String, Object> patch) {
        JsonNode before = JSON.valueToTree(current);
        Map<String, Object> changed = new LinkedHashMap<>();
        patch.forEach((field, value) -> {
            if (value != null && !same(before.get(field), JSON.valueToTree(value))) {
                changed.put(field, value);
            }
        });
        return new RealmChanges(before, changed);
    }

    public boolean isEmpty() {
        return patch.isEmpty();
    }

    public List<String> fields() {
        return List.copyOf(patch.keySet());
    }

    /** Only the changed fields, to send. */
    public Map<String, Object> patch() {
        return patch;
    }

    /** The body to send: a realm representation with only the changed fields set. */
    public RealmRepresentation body() {
        return JSON.convertValue(patch, RealmRepresentation.class);
    }

    /** {@code Change realm r: field old → new; …. Realm-level change.} */
    public String question(String realm) {
        return "Change realm " + realm + ": " + patch.entrySet().stream()
                .map(e -> e.getKey() + " " + shown(before.get(e.getKey())) + " → "
                        + shown(JSON.valueToTree(e.getValue())))
                .collect(Collectors.joining("; ")) + ". Realm-level change.";
    }

    /** Fails naming every sent value that {@code after}, read back from Keycloak, does not hold. */
    public void requireApplied(RealmRepresentation after) {
        JsonNode now = JSON.valueToTree(after);
        List<String> missed = new ArrayList<>();
        List<String> applied = new ArrayList<>();
        patch.forEach((field, value) -> {
            JsonNode asked = JSON.valueToTree(value);
            if (same(now.get(field), asked)) {
                applied.add(field);
            } else {
                missed.add(field + " (asked " + shown(asked) + ", still " + shown(now.get(field)) + ")");
            }
        });
        if (!missed.isEmpty()) {
            throw new ToolCallException("Keycloak did not apply " + String.join(", ", missed) + ". Applied: "
                    + (applied.isEmpty() ? "nothing" : String.join(", ", applied)) + ".");
        }
    }

    /**
     * Keycloak returns sets (supported locales) in no fixed order, so arrays compare as sets. An empty text or array
     * is unset: Keycloak stores an empty password policy or locale list as null.
     */
    private static boolean same(JsonNode current, JsonNode wanted) {
        if (unset(current) || unset(wanted)) {
            return unset(current) && unset(wanted);
        }
        if (current.isArray() && wanted.isArray()) {
            return new HashSet<>(asList(current)).equals(new HashSet<>(asList(wanted)));
        }
        return current.equals(wanted);
    }

    private static List<JsonNode> asList(JsonNode array) {
        List<JsonNode> items = new ArrayList<>();
        array.forEach(items::add);
        return items;
    }

    private static boolean unset(JsonNode value) {
        return value == null || value.isNull() || value.isTextual() && value.asText().isEmpty()
                || value.isArray() && value.isEmpty();
    }

    private static String shown(JsonNode value) {
        if (unset(value)) {
            return "(none)";
        }
        return value.isTextual() ? "\"" + value.asText() + "\"" : value.toString();
    }
}
