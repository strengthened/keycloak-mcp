package io.github.strengthened.keycloakmcp.tools;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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

    static final String SMTP_CHANGE = " A realm-level change: " + Confirmation.ASKS_LOWER
            + " The question lists each change as old → new; the password shows only as (none), (set) or (new) and is"
            + " never returned. Returns the realm as getRealm shows it. Refused for the master realm.";

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Update SMTP settings", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Change the SMTP server a realm sends email through (password resets, email verification, action emails). Only the fields given change; an empty text removes an optional field. Basic authentication only: with auth on, changing host, port, ssl, starttls, from or user needs the password again, because Keycloak drops the stored one. Settings that use token (XOAUTH2) authentication keep their destination and authentication. A call that changes nothing asks nothing."
            + SMTP_CHANGE)
    RealmDetail updateSmtpSettings(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = "SMTP server host name") Optional<String> host,
            @ToolArg(description = "SMTP server port, such as 25, 465 (SSL) or 587 (STARTTLS)") Optional<@Min(1) @Max(65535) Integer> port,
            @ToolArg(description = "Sender email address") Optional<String> from,
            @ToolArg(description = "Sender name shown to recipients") Optional<String> fromDisplayName,
            @ToolArg(description = "Reply-to email address") Optional<String> replyTo,
            @ToolArg(description = "Reply-to name shown to recipients") Optional<String> replyToDisplayName,
            @ToolArg(description = "Envelope sender (bounce) address") Optional<String> envelopeFrom,
            @ToolArg(description = "Whether the connection uses SSL from the start") Optional<Boolean> ssl,
            @ToolArg(description = "Whether the connection upgrades with STARTTLS") Optional<Boolean> starttls,
            @ToolArg(description = "Whether addresses may hold UTF-8 characters; the server must support SMTPUTF8") Optional<Boolean> allowUtf8,
            @ToolArg(description = "Whether the server needs a login; false removes the user and password") Optional<Boolean> auth,
            @ToolArg(description = "Login user name, when auth is on") Optional<String> user,
            @ToolArg(description = "Login password, when auth is on; never returned") Optional<String> password,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        Map<String, String> given = new LinkedHashMap<>();
        host.ifPresent(value -> given.put("host", value));
        port.ifPresent(value -> given.put("port", value.toString()));
        from.ifPresent(value -> given.put("from", value));
        fromDisplayName.ifPresent(value -> given.put("fromDisplayName", value));
        replyTo.ifPresent(value -> given.put("replyTo", value));
        replyToDisplayName.ifPresent(value -> given.put("replyToDisplayName", value));
        envelopeFrom.ifPresent(value -> given.put("envelopeFrom", value));
        ssl.ifPresent(value -> given.put("ssl", value.toString()));
        starttls.ifPresent(value -> given.put("starttls", value.toString()));
        allowUtf8.ifPresent(value -> given.put("allowutf8", value.toString()));
        auth.ifPresent(value -> given.put("auth", value.toString()));
        user.ifPresent(value -> given.put("user", value));
        return extras.updateSmtp(realm, given, password.orElse(null),
                question -> require("updateSmtpSettings", question, confirm, elicitation));
    }

    @ToolGuardrails(input = ProtectMaster.class)
    @Tool(title = "Clear SMTP settings", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = true, idempotentHint = true, openWorldHint = false), description = "Remove a realm's SMTP settings, including the stored password. Keycloak then sends no email for the realm: password resets, email verification and action emails fail. A realm without SMTP settings changes nothing and asks nothing. A realm-level change: "
            + Confirmation.ASKS_LOWER + " Returns the realm as getRealm shows it. Refused for the master realm.")
    RealmDetail clearSmtpSettings(
            @ToolArg(description = "Realm name") @NotBlank String realm,
            @ToolArg(description = Confirmation.FLAG_ARG, defaultValue = "false") boolean confirm,
            Elicitation elicitation) {
        return extras.clearSmtp(realm, question -> require("clearSmtpSettings", question, confirm, elicitation));
    }

    @Tool(title = "Test SMTP settings", annotations = @Tool.Annotations(readOnlyHint = false, destructiveHint = false, idempotentHint = false, openWorldHint = true), description = "Have Keycloak send a test email with a realm's stored SMTP settings. The email goes to the address of the user this server acts as (the signed-in user over HTTP, the configured admin over stdio), which must have one. Keycloak does not say why a test failed, so a failure lists the likely causes.")
    String testSmtpSettings(@ToolArg(description = "Realm name") @NotBlank String realm) {
        return extras.testSmtp(realm);
    }
}
