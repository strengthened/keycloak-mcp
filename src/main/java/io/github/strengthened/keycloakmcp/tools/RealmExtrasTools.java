package io.github.strengthened.keycloakmcp.tools;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.NotBlank;

import io.github.strengthened.keycloakmcp.guard.Confirmation;
import io.github.strengthened.keycloakmcp.guard.ProtectMaster;
import io.github.strengthened.keycloakmcp.model.RealmDetail;
import io.github.strengthened.keycloakmcp.model.RealmKey;
import io.github.strengthened.keycloakmcp.service.RealmExtrasService;
import io.quarkiverse.mcp.server.Elicitation;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolGuardrails;

/** Realm keys, default groups and SMTP settings. */
@Singleton
public class RealmExtrasTools {

    static final String DEFAULT_GROUP_CHANGE = " A realm-level change: "
            + Confirmation.ASKS_LOWER + " Returns the realm as getRealm shows it. Refused for the master realm.";

    @Inject
    Confirmation confirmation;

    @Inject
    RealmExtrasService extras;

    @Tool(title = "List realm keys", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List a realm's keys: kid, algorithm, use (SIG signs tokens, ENC encrypts), type, status (ACTIVE signs or encrypts, PASSIVE only verifies or decrypts, DISABLED is unused), priority (the highest active key of an algorithm is used), the key provider's name and the expiry. Never includes key material.")
    List<RealmKey> listRealmKeys(@ToolArg(description = "Realm name") @NotBlank String realm) {
        return extras.keys(realm);
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Add default group", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "Make a group a default group of a realm: every user created from now on joins it, with its roles. Existing users are not added. A group that already is a default group changes nothing and asks nothing."
            + DEFAULT_GROUP_CHANGE)
    RealmDetail addDefaultGroup(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Group path, for example /staff or /staff/interns") @NotBlank String path,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        return extras.addDefaultGroup(realm, path, question -> require("addDefaultGroup", question, confirm, elicitation));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Remove default group", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Stop making a group a default group of a realm: users created from now on no longer join it; current members stay. A group that is not a default group changes nothing and asks nothing."
            + DEFAULT_GROUP_CHANGE)
    RealmDetail removeDefaultGroup(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "Group path, for example /staff or /staff/interns") @NotBlank String path,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        return extras.removeDefaultGroup(realm, path,
                question -> require("removeDefaultGroup", question, confirm, elicitation));
    }

    private void require(String tool, String question, boolean confirm, Elicitation elicitation) {
        confirmation.require(tool, elicitation, confirm, question + " Proceed?",
                question + " Call again with confirm=true to proceed.");
    }
}
