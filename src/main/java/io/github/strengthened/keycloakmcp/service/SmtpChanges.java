package io.github.strengthened.keycloakmcp.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import io.quarkiverse.mcp.server.ToolCallException;

/**
 * A change of a realm's SMTP settings, as Keycloak's map of strings. Keycloak replaces the whole map on write and
 * drops a stored secret sent back masked when a destination field changes, so the given fields are merged into the
 * stored map here and a destination change needs a new password.
 */
public final class SmtpChanges {

    /** What Keycloak returns in place of a stored secret, and accepts back to keep it. */
    static final String MASK = "**********";

    /** Fields the tools set, in question order; Keycloak's own names. */
    static final List<String> FIELDS = List.of("host", "port", "from", "fromDisplayName", "replyTo",
            "replyToDisplayName", "envelopeFrom", "ssl", "starttls", "allowutf8", "auth", "user");

    /** Keycloak keeps a stored secret only while these stay the same (DefaultExportImportManager.updateRealm). */
    static final List<String> DESTINATION = List.of("host", "port", "ssl", "starttls", "from", "user");

    private static final Set<String> BOOLEANS = Set.of("ssl", "starttls", "allowutf8", "auth");

    private final Map<String, String> stored;
    private final Map<String, String> merged;
    private final String password;

    private SmtpChanges(Map<String, String> stored, Map<String, String> merged, String password) {
        this.stored = stored;
        this.merged = merged;
        this.password = password;
    }

    /**
     * Merges and checks; throws a tool error to refuse.
     *
     * @param stored the settings as Keycloak returns them, secrets masked
     * @param given field to new value, in Keycloak's names; an empty value removes an optional field
     * @param password a new password, or null to keep the stored one
     */
    public static SmtpChanges of(Map<String, String> stored, Map<String, String> given, String password) {
        Map<String, String> merged = new HashMap<>(stored);
        given.forEach((field, value) -> {
            if (value.isBlank() && ("host".equals(field) || "from".equals(field))) {
                throw refuse(field + " cannot be empty.");
            }
            if (value.isEmpty()) {
                merged.remove(field);
            } else {
                merged.put(field, value);
            }
        });
        if (password != null && password.isBlank()) {
            throw refuse("password cannot be empty.");
        }
        if (blank(merged.get("host"))) {
            throw refuse("host is not set; give the SMTP server's host name.");
        }
        List<String> destination = DESTINATION.stream().filter(field -> changed(stored, merged, field)).toList();
        boolean authBefore = Boolean.parseBoolean(stored.get("auth"));
        boolean auth = Boolean.parseBoolean(merged.get("auth"));
        if (authBefore && "token".equals(stored.get("authType"))
                && (changed(stored, merged, "auth") || !destination.isEmpty() || password != null)) {
            throw refuse("The realm's SMTP settings use token (XOAUTH2) authentication, which this tool does not"
                    + " change: auth, user, password, host, port, ssl, starttls and from would drop its client"
                    + " secret. Change them in the admin console.");
        }
        if (!auth) {
            if (given.containsKey("user") && !given.get("user").isEmpty() || password != null) {
                throw refuse("user and password need auth=true.");
            }
            merged.remove("user");
            merged.remove("password");
        } else if (!"token".equals(merged.get("authType"))) {
            if (blank(merged.get("user"))) {
                throw refuse("auth=true needs a user.");
            }
            boolean passwordStored = authBefore && MASK.equals(stored.get("password"));
            if (password == null && !passwordStored) {
                throw refuse("auth=true needs a password; no password is stored.");
            }
            if (password == null && !destination.isEmpty()) {
                throw refuse("Changing " + String.join(", ", destination) + " needs the password again: Keycloak"
                        + " drops the stored password when the destination changes.");
            }
        }
        return new SmtpChanges(Map.copyOf(stored), merged, password);
    }

    public boolean isEmpty() {
        return password == null && FIELDS.stream().noneMatch(field -> changed(stored, merged, field))
                && passwordSet(stored) == passwordSet(merged);
    }

    /** The changes as {@code field old → new}; the password shows only as (none), (set) or (new). */
    public String question(String realm) {
        List<String> parts = new ArrayList<>();
        for (String field : FIELDS) {
            if (changed(stored, merged, field)) {
                parts.add(label(field) + " " + show(field, stored) + " → " + show(field, merged));
            }
        }
        String before = passwordSet(stored) ? "(set)" : "(none)";
        if (password != null) {
            parts.add("password " + before + " → (new)");
        } else if (passwordSet(stored) != passwordSet(merged)) {
            parts.add("password " + before + " → (none)");
        }
        return "Change SMTP settings of realm " + realm + ": " + String.join("; ", parts) + ". Realm-level change.";
    }

    /** The full map to send; a new copy on each call. */
    public Map<String, String> body() {
        Map<String, String> body = new LinkedHashMap<>(merged);
        if (password != null) {
            body.put("password", password);
        }
        return body;
    }

    /** Fails when a sent field did not stick or the password was dropped. */
    public void requireApplied(Map<String, String> readBack) {
        for (String field : FIELDS) {
            if (changed(merged, readBack, field)) {
                throw new ToolCallException("Keycloak did not apply " + label(field) + " (asked " + show(field, merged)
                        + ", still " + show(field, readBack) + ").");
            }
        }
        if (passwordSet(body()) && !passwordSet(readBack)) {
            throw new ToolCallException("Keycloak did not keep the SMTP password; set it again with password.");
        }
    }

    private static boolean passwordSet(Map<String, String> smtp) {
        return !blank(smtp.get("password"));
    }

    private static boolean changed(Map<String, String> before, Map<String, String> after, String field) {
        return !Objects.equals(normal(field, before), normal(field, after));
    }

    /** Absent booleans are false and empty text is unset, as Keycloak treats them. */
    private static String normal(String field, Map<String, String> smtp) {
        String value = smtp.get(field);
        if (BOOLEANS.contains(field)) {
            return String.valueOf(Boolean.parseBoolean(value));
        }
        return blank(value) ? null : value;
    }

    private static String show(String field, Map<String, String> smtp) {
        String value = normal(field, smtp);
        if (value == null) {
            return "(none)";
        }
        return BOOLEANS.contains(field) || "port".equals(field) ? value : "\"" + value + "\"";
    }

    private static String label(String field) {
        return "allowutf8".equals(field) ? "allowUtf8" : field;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static ToolCallException refuse(String reason) {
        return new ToolCallException(reason + " Nothing was changed.");
    }
}
