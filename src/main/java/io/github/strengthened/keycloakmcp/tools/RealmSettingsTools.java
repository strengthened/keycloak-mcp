package io.github.strengthened.keycloakmcp.tools;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.NotBlank;

import io.github.strengthened.keycloakmcp.guard.Confirmation;
import io.github.strengthened.keycloakmcp.guard.ProtectMaster;
import io.github.strengthened.keycloakmcp.model.RealmDetail;
import io.github.strengthened.keycloakmcp.model.SslRequired;
import io.github.strengthened.keycloakmcp.service.RealmSettingsService;
import io.github.strengthened.keycloakmcp.service.RealmSettingsService.Check;
import io.quarkiverse.mcp.server.Elicitation;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolGuardrails;

/**
 * Realm settings, one tool per group of getRealm. Only the settings given change; every change is a realm-level
 * change the user confirms, shown as {@code old → new}.
 */
@Singleton
public class RealmSettingsTools {

    static final String CHANGES = " Only the settings given change; a call that changes nothing asks nothing. Every change is a realm-level change and "
            + Confirmation.ASKS_LOWER
            + " The question lists each changed setting as old → new. Returns the realm as getRealm shows it. Refused for the master realm.";

    @Inject
    Confirmation confirmation;

    @Inject
    RealmSettingsService settings;

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Update realm general settings", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Change a realm's general settings: display name, HTML display name, enabled flag, SSL requirement, user-managed access, organizations and fine-grained admin permissions."
            + CHANGES)
    RealmDetail updateRealmGeneral(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Name shown on login pages") Optional<String> displayName,
            @ToolArg(description = "Name shown on login pages as HTML; Keycloak stores it as given") Optional<String> displayNameHtml,
            @ToolArg(description = "false stops every sign-in to the realm") Optional<Boolean> enabled,
            @ToolArg(description = "Which requests must use HTTPS: NONE, EXTERNAL (all but private addresses) or ALL") Optional<SslRequired> sslRequired,
            @ToolArg(description = "Whether users may manage access to their own resources (User-Managed Access)") Optional<Boolean> userManagedAccessAllowed,
            @ToolArg(description = "Whether the realm uses organizations") Optional<Boolean> organizationsEnabled,
            @ToolArg(description = "Whether fine-grained admin permissions are on; turning them off keeps their policies") Optional<Boolean> adminPermissionsEnabled,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        return update("updateRealmGeneral", realm, patch(
                "displayName", displayName,
                "displayNameHtml", displayNameHtml,
                "enabled", enabled,
                "sslRequired", sslRequired.map(SslRequired::keycloakValue),
                "userManagedAccessAllowed", userManagedAccessAllowed,
                "organizationsEnabled", organizationsEnabled,
                "adminPermissionsEnabled", adminPermissionsEnabled), RealmSettingsService.NO_CHECK, confirm, elicitation);
    }

    private RealmDetail update(String tool, String realm, Map<String, Object> patch, Check check, boolean confirm,
            Elicitation elicitation) {
        return settings.update(realm, patch, check, question -> confirmation.require(tool, elicitation, confirm,
                question + " Proceed?", question + " Call again with confirm=true to proceed."));
    }

    /** Pairs of realm representation JSON field and optional argument, in argument order; empty arguments are skipped. */
    static Map<String, Object> patch(Object... pairs) {
        Map<String, Object> patch = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            String field = (String) pairs[i];
            ((Optional<?>) pairs[i + 1]).ifPresent(value -> patch.put(field, value));
        }
        return patch;
    }
}
