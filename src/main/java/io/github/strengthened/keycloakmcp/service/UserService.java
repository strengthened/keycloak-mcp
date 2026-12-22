package io.github.strengthened.keycloakmcp.service;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.resource.UserResource;
import org.keycloak.representations.idm.ClientMappingsRepresentation;
import org.keycloak.representations.idm.CredentialRepresentation;
import org.keycloak.representations.idm.MappingsRepresentation;
import org.keycloak.representations.idm.RealmRepresentation;
import org.keycloak.representations.idm.RoleRepresentation;
import org.keycloak.representations.idm.UserRepresentation;

import io.github.strengthened.keycloakmcp.model.GroupSummary;
import io.github.strengthened.keycloakmcp.model.RequiredActionSummary;
import io.github.strengthened.keycloakmcp.model.UserCount;
import io.github.strengthened.keycloakmcp.model.UserDetail;
import io.github.strengthened.keycloakmcp.model.UserFilter;
import io.github.strengthened.keycloakmcp.model.UserInput;
import io.github.strengthened.keycloakmcp.model.RoleMappings;
import io.github.strengthened.keycloakmcp.model.UserSummary;
import io.quarkiverse.mcp.server.ToolCallException;

@Singleton
public class UserService {

    @Inject
    @Caller
    Keycloak keycloak;

    @Inject
    RequiredActionService requiredActions;

    public List<UserSummary> search(String realm, UserFilter filter, int first, int max) {
        String search = searchParam(filter);
        String q = attributeQuery(filter.attributes());
        return KeycloakErrors.call(() -> proxy().search(realm, search, filter.username(), filter.email(),
                filter.firstName(), filter.lastName(), filter.exact(), filter.enabled(), filter.emailVerified(),
                filter.idpAlias(), filter.idpUserId(), q, filter.createdAfter(), filter.createdBefore(), first, max,
                true)).stream()
                .map(UserService::summary)
                .toList();
    }

    public UserCount count(String realm, UserFilter filter) {
        String search = searchParam(filter);
        String q = attributeQuery(filter.attributes());
        return new UserCount(KeycloakErrors.call(() -> proxy().count(realm, search, filter.username(), filter.email(),
                filter.firstName(), filter.lastName(), filter.exact(), filter.enabled(), filter.emailVerified(),
                filter.idpAlias(), filter.idpUserId(), q, filter.createdAfter(), filter.createdBefore())));
    }

    private UsersProxy proxy() {
        return keycloak.proxy(UsersProxy.class);
    }

    /**
     * Keycloak's {@code search} parameter. It ignores the field filters when {@code search} is set, so the two are
     * refused together. A field filter makes Keycloak include service accounts; {@code enabled},
     * {@code emailVerified} and the dates on their own would too, so they go with {@code search=*}, which does not.
     */
    static String searchParam(UserFilter filter) {
        String search = query(filter.search());
        boolean fields = Stream.of(filter.username(), filter.email(), filter.firstName(), filter.lastName(),
                filter.exact(), filter.attributes(), filter.idpAlias(), filter.idpUserId()).anyMatch(Objects::nonNull);
        if (fields) {
            if (search != null) {
                throw new ToolCallException("search cannot be combined with username, email, firstName, lastName,"
                        + " exact, attributes, idpAlias or idpUserId: Keycloak would ignore them. Leave search out.");
            }
            return null;
        }
        boolean others = Stream.of(filter.enabled(), filter.emailVerified(), filter.createdAfter(),
                filter.createdBefore()).anyMatch(Objects::nonNull);
        return search == null && others ? "*" : search;
    }

    /** Keycloak's {@code q} parameter: quoted {@code "key":"value"} pairs joined by spaces, or null. */
    static String attributeQuery(Map<String, String> attributes) {
        if (attributes == null || attributes.isEmpty()) {
            return null;
        }
        return new TreeMap<>(attributes).entrySet().stream()
                .map(entry -> quoted(entry.getKey(), ':') + ":" + quoted(entry.getValue(), null))
                .collect(Collectors.joining(" "));
    }

    /** Keycloak's parser drops backslashes and ends a key at its first colon, quoted or not. */
    private static String quoted(String term, Character forbidden) {
        if (term.indexOf('\\') >= 0 || (forbidden != null && term.indexOf(forbidden) >= 0)) {
            throw new ToolCallException("Keycloak cannot search for the attribute " + term
                    + ": a key or value cannot contain a backslash, and a key cannot contain a colon.");
        }
        return "\"" + term.replace("\"", "\\\"") + "\"";
    }

    public UserDetail get(String realm, String userId) {
        return KeycloakErrors.call(() -> detail(user(realm, userId).toRepresentation()));
    }

    public List<GroupSummary> groups(String realm, String userId) {
        return KeycloakErrors.call(() -> user(realm, userId).groups().stream()
                .map(GroupService::summary)
                .toList());
    }

    public RoleMappings roles(String realm, String userId) {
        return KeycloakErrors.call(() -> roles(user(realm, userId).roles().getAll()));
    }

    /** Description of the {@code expectedUsername} argument. */
    public static final String EXPECTED_ARG = "Username of that user, as read with getUser or searchUsers; the call is"
            + " refused if the id names someone else";

    /**
     * Reads the user and returns its username, or refuses when it is not {@code expectedUsername}. Keycloak stores
     * usernames in lower case, so the comparison ignores case.
     */
    public String expect(String realm, String userId, String expectedUsername) {
        String username = KeycloakErrors.call(() -> user(realm, userId).toRepresentation().getUsername());
        return requireExpected(realm, userId, username, expectedUsername);
    }

    /** The comparison of {@link #expect}, for callers that already read the user. */
    public static String requireExpected(String realm, String userId, String username, String expectedUsername) {
        if (!username.equalsIgnoreCase(expectedUsername)) {
            throw new ToolCallException("User " + userId + " in realm " + realm + " is " + username + ", not "
                    + expectedUsername + ". Nothing was changed.");
        }
        return username;
    }

    /** How a dialog names a user: readable for the person, exact for the record. */
    public static String label(String username, String userId) {
        return "user " + username + " (" + userId + ")";
    }

    public void delete(String realm, String userId) {
        KeycloakErrors.checked(() -> keycloak.realm(realm).users().delete(userId));
    }

    public UserDetail create(String realm, String username, UserInput input) {
        requireEnabledActions(realm, input.requiredActions(), List.of());
        UserRepresentation user = new UserRepresentation();
        user.setUsername(username);
        user.setEnabled(true);
        apply(user, input);
        String id = KeycloakErrors.createdId(() -> keycloak.realm(realm).users().create(user));
        return get(realm, id);
    }

    public UserDetail update(String realm, String userId, UserInput input) {
        KeycloakErrors.run(() -> {
            UserResource resource = user(realm, userId);
            UserRepresentation user = resource.toRepresentation();
            requireEnabledActions(realm, input.requiredActions(), user.getRequiredActions());
            if (input.username() != null && !input.username().equalsIgnoreCase(user.getUsername())) {
                requireRenameAllowed(realm);
            }
            apply(user, input);
            resource.update(user);
        });
        return get(realm, userId);
    }

    public void resetPassword(String realm, String userId, String password, boolean temporary) {
        CredentialRepresentation credential = new CredentialRepresentation();
        credential.setType(CredentialRepresentation.PASSWORD);
        credential.setValue(password);
        credential.setTemporary(temporary);
        KeycloakErrors.run(() -> user(realm, userId).resetPassword(credential));
    }

    /**
     * Keycloak drops an action it does not know without a word, so every new one must be enabled in the realm;
     * {@code current} are the user's actions, which may stay.
     */
    private void requireEnabledActions(String realm, List<String> actions, List<String> current) {
        if (actions == null || actions.isEmpty()) {
            return;
        }
        List<String> enabled = requiredActions.list(realm).stream()
                .filter(RequiredActionSummary::enabled)
                .map(RequiredActionSummary::alias)
                .toList();
        List<String> refused = actions.stream()
                .filter(action -> !enabled.contains(action) && (current == null || !current.contains(action)))
                .toList();
        if (!refused.isEmpty()) {
            throw new ToolCallException("Not an enabled required action of realm " + realm + ": "
                    + String.join(", ", refused) + ". Enabled: " + String.join(", ", enabled)
                    + ". Nothing was changed.");
        }
    }

    /**
     * With the email address as username Keycloak answers 204 and ignores the new name; without
     * {@code editUsernameAllowed} it answers a message key. A caller who may not read these settings gets
     * Keycloak's own answer.
     */
    private void requireRenameAllowed(String realm) {
        RealmRepresentation settings = keycloak.realm(realm).toRepresentation();
        if (Boolean.TRUE.equals(settings.isRegistrationEmailAsUsername())) {
            throw new ToolCallException("Realm " + realm + " uses the email address as the username, so change the"
                    + " email instead. Nothing was changed.");
        }
        if (Boolean.FALSE.equals(settings.isEditUsernameAllowed())) {
            throw new ToolCallException("Realm " + realm + " does not allow changing usernames. Turn it on with"
                    + " updateRealmLogin (editUsernameAllowed=true). Nothing was changed.");
        }
    }

    static void apply(UserRepresentation user, UserInput input) {
        if (input.username() != null) {
            user.setUsername(input.username());
        }
        if (input.emailVerified() != null) {
            user.setEmailVerified(input.emailVerified());
        }
        if (input.requiredActions() != null) {
            user.setRequiredActions(input.requiredActions());
        }
        if (input.email() != null) {
            user.setEmail(input.email());
        }
        if (input.firstName() != null) {
            user.setFirstName(input.firstName());
        }
        if (input.lastName() != null) {
            user.setLastName(input.lastName());
        }
        if (input.enabled() != null) {
            user.setEnabled(input.enabled());
        }
        if (input.attributes() != null) {
            Map<String, List<String>> attributes = new HashMap<>();
            if (user.getAttributes() != null) {
                attributes.putAll(user.getAttributes());
            }
            attributes.putAll(input.attributes());
            user.setAttributes(attributes);
        }
    }

    private UserResource user(String realm, String userId) {
        return keycloak.realm(realm).users().get(userId);
    }

    /**
     * Keycloak's {@code search} is prefix-based; plain terms are wrapped for substring matching. Terms with {@code *}
     * or quotes pass through so callers keep Keycloak's prefix and exact syntax.
     */
    static String query(String search) {
        if (search == null || search.isBlank()) {
            return null;
        }
        String term = search.strip();
        return term.contains("*") || term.startsWith("\"") ? term : "*" + term + "*";
    }

    static UserSummary summary(UserRepresentation user) {
        return new UserSummary(user.getId(), user.getUsername(), user.getEmail(), user.getFirstName(),
                user.getLastName(), Boolean.TRUE.equals(user.isEnabled()));
    }

    static UserDetail detail(UserRepresentation user) {
        return new UserDetail(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getFirstName(),
                user.getLastName(),
                Boolean.TRUE.equals(user.isEnabled()),
                Boolean.TRUE.equals(user.isEmailVerified()),
                user.getCreatedTimestamp() == null ? null : Instant.ofEpochMilli(user.getCreatedTimestamp()),
                user.getAttributes() == null ? Map.of() : user.getAttributes(),
                user.getRequiredActions() == null ? List.of() : user.getRequiredActions());
    }

    static RoleMappings roles(MappingsRepresentation mappings) {
        List<String> realmRoles = names(mappings.getRealmMappings());
        Map<String, List<String>> clientRoles = new TreeMap<>();
        if (mappings.getClientMappings() != null) {
            for (ClientMappingsRepresentation client : mappings.getClientMappings().values()) {
                clientRoles.put(client.getClient(), names(client.getMappings()));
            }
        }
        return new RoleMappings(realmRoles, clientRoles);
    }

    private static List<String> names(List<RoleRepresentation> roles) {
        return roles == null ? List.of() : roles.stream().map(RoleRepresentation::getName).sorted().toList();
    }
}
