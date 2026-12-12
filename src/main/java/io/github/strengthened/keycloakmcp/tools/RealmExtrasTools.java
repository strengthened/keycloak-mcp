package io.github.strengthened.keycloakmcp.tools;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.NotBlank;

import io.github.strengthened.keycloakmcp.model.RealmKey;
import io.github.strengthened.keycloakmcp.service.RealmExtrasService;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;

/** Realm keys, default groups and SMTP settings. */
@Singleton
public class RealmExtrasTools {

    @Inject
    RealmExtrasService extras;

    @Tool(title = "List realm keys", annotations = @Tool.Annotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false), description = "List a realm's keys: kid, algorithm, use (SIG signs tokens, ENC encrypts), type, status (ACTIVE signs or encrypts, PASSIVE only verifies or decrypts, DISABLED is unused), priority (the highest active key of an algorithm is used), the key provider's name and the expiry. Never includes key material.")
    List<RealmKey> listRealmKeys(@ToolArg(description = "Realm name") @NotBlank String realm) {
        return extras.keys(realm);
    }
}
