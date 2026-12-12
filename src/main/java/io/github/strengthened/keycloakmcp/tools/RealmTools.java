package io.github.strengthened.keycloakmcp.tools;

import java.util.List;
import java.util.Optional;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.NotBlank;

import io.github.strengthened.keycloakmcp.docs.DocsService;
import io.github.strengthened.keycloakmcp.guard.ProtectMaster;
import io.github.strengthened.keycloakmcp.guard.Confirmation;
import io.github.strengthened.keycloakmcp.guard.RequireConfirmFlag;
import io.github.strengthened.keycloakmcp.model.RealmDetail;
import io.github.strengthened.keycloakmcp.model.RealmSummary;
import io.github.strengthened.keycloakmcp.model.ServerVersion;
import io.github.strengthened.keycloakmcp.service.RealmService;
import io.quarkiverse.mcp.server.Elicitation;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolGuardrails;

@Singleton
public class RealmTools {

    @Inject
    Confirmation confirmation;

    @Inject
    RealmService realms;

    @Inject
    DocsService docs;

    @Tool(title = "List realms", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List all realms visible to the identity the server acts as: the signed-in user over HTTP, the configured admin over stdio.")
    List<RealmSummary> listRealms() {
        return realms.list();
    }

    @Tool(title = "Get server version", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Get the version of the Keycloak server, and docsTag: the release tag whose documentation the doc tools serve for it (null when docs are off or unavailable; exactMatch false when the version has no tag of its own).")
    ServerVersion getServerVersion() {
        return docs.serverVersion(realms.version());
    }

    @Tool(title = "Get realm", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Get a realm's settings, grouped as the realm settings tools change them: general (display name, enabled flag, SSL requirement, user-managed access, organizations, admin permissions), login, sessions, tokens (lifespans and timeouts in seconds), password policy, brute force detection, themes (null is the server default), localization, admin event expiry (seconds), the user profile's unmanaged attribute policy, the default groups (paths) and the SMTP settings (null when none; the password shows only as passwordSet).")
    RealmDetail getRealm(@ToolArg(description = "Realm name") @NotBlank String realm) {
        return realms.get(realm);
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Create realm", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false, openWorldHint = false), description = "Create a realm with Keycloak's default settings. Realm-level change. "
            + Confirmation.ASKS)
    RealmDetail createRealm(
            @ToolArg(description = "Name of the new realm, used in URLs") @NotBlank String realm,
            @ToolArg(description = "Name shown on login pages") Optional<String> displayName,
            @ToolArg(description = "Whether users can log in; default true") Optional<Boolean> enabled,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        confirmation.require("createRealm", elicitation, confirm,
                "Create realm " + realm + "? Realm-level change.");
        return realms.create(realm, displayName.orElse(null), enabled.orElse(true));
    }

    @ToolGuardrails(input = { ProtectMaster.class, RequireConfirmFlag.class })
    @Tool(title = "Delete realm", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Delete a realm with all its users, clients, roles and groups. Irreversible. "
            + Confirmation.ASKS
            + " The master realm cannot be deleted.")
    String deleteRealm(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        confirmation.require("deleteRealm", elicitation, confirm,
                "Delete realm " + realm + " with all its users, clients, roles and groups? Irreversible.");
        realms.delete(realm);
        return "Deleted realm " + realm;
    }
}
