# Tools

† asks you to [confirm](configuration.md#confirmations); unless you accept, the call fails and Keycloak is unchanged.
Write tools refuse the `master` realm, because it holds the Keycloak administrators. List tools return one JSON array;
`searchUsers`, `getGroupMembers`, `listOrganizations`, `listOrganizationMembers` and `listOrganizationInvitations`
page with `first` and `max` (1 to
500, default 50); `getRole` pages the role's
users and groups the same way. `listRealmRoles` and `listClientRoles` take the same arguments but return every role
when none is given. Times in tool output are ISO-8601 UTC strings, such as `2026-12-12T10:15:30.123Z`; they
show milliseconds only where Keycloak stores them.

Every tool has a title and MCP behavior hints, which a client can use to decide which calls to ask you about. The Effect
column shows them: read-only tools change nothing, additive tools only add (a new user, a group membership), and
destructive tools change or remove what exists. Calling a tool again with the same arguments changes nothing more,
except for the create and copy tools, `addFlowExecution`, `addFlowSubFlow`, `addClientScopeMapper`, `addClientMapper`,
`addIdentityProviderMapper`, `addOrganizationMember`, `linkUserFederatedIdentity`,
`moveFlowExecution`, `moveRequiredAction`, `resetPassword`,
`regenerateClientSecret`, `sendActionsEmail`, `testSmtpSettings`, `inviteOrganizationMember`,
`resendOrganizationInvitation`, `logoutUser` and `logoutRealm`. Only the
[documentation tools](#keycloak-documentation) reach outside Keycloak, `sendActionsEmail`, `testSmtpSettings`,
`inviteOrganizationMember` and `resendOrganizationInvitation`, which have Keycloak send an email, and
`importIdentityProviderConfig` and `reloadIdentityProviderKeys`, which have Keycloak fetch a URL.

With `MCP_READ_ONLY=true` the server lists and runs only the read-only tools; see
[Read-only mode](configuration.md#read-only-mode).

## Realms

| Tool | Effect | Example prompt |
|---|---|---|
| `listRealms` | read-only | "Which realms exist?" |
| `getRealm` | read-only | "Show the token lifespans of realm acme." "Does acme lock accounts after failed sign-ins?" "Are refresh tokens revoked after use in acme?" |
| `getServerVersion` | read-only | "Which Keycloak version is running?" |
| `createRealm`† | additive | "Create a realm called staging with display name Staging." |
| `deleteRealm`† | destructive | "Delete the realm staging." |
| `updateRealmGeneral`† | destructive | "Require HTTPS for every request in acme." "Turn on organizations in acme." |
| `updateRealmLogin`† | destructive | "Let users of acme register themselves and verify their email." |
| `updateRealmSessions`† | destructive | "Sign acme users out after 15 minutes of inactivity." |
| `updateRealmTokens`† | destructive | "Shorten the access token lifespan of acme to 5 minutes." |
| `setPasswordPolicy`† | destructive | "Require 12 characters and no username in acme passwords." |
| `updateBruteForce`† | destructive | "Lock acme accounts for a while after 5 failed sign-ins." |
| `updateRealmThemes`† | destructive | "Offer English and German on the acme login page, German by default." |
| `setUnmanagedAttributePolicy`† | destructive | "Let only admins see undeclared user attributes in acme." |
| `listRealmKeys` | read-only | "Which keys sign tokens in acme, and when do they expire?" |
| `addDefaultGroup`† | additive | "Put every new acme user in /staff." |
| `removeDefaultGroup`† | destructive | "Stop adding new acme users to /staff/interns." |
| `updateSmtpSettings`† | destructive | "Send acme's email through smtp.example.com on port 587 with STARTTLS." |
| `clearSmtpSettings`† | destructive | "Remove the SMTP settings of realm staging." |
| `testSmtpSettings` | additive, sends an email | "Send a test email with acme's SMTP settings." |

`getRealm` and the [realm resource](resources.md) group a realm's settings the way the settings tools change them:
`general` (display name, HTML display name, enabled flag, `sslRequired`, user-managed access, organizations, admin
permissions), `login`, `sessions`, `tokens` (lifespans and timeouts in seconds; 0 means unset where Keycloak falls back
to another setting), `passwordPolicy` (Keycloak's raw string, such as `length(12) and notUsername`, or `null`),
`bruteForce` (on or off, strategy `MULTIPLE` or `LINEAR`, temporary and permanent lockout, the failures before a
lockout and the wait and reset times in seconds), `themes` (`null` is the server default), `localization`,
`adminEventsExpiration` (seconds, `null` when none is set) and `unmanagedAttributePolicy` (`ENABLED`, `ADMIN_EDIT`,
`ADMIN_VIEW`, or `null` when undeclared attributes are off), `defaultGroups` (paths) and `smtp` (`null` when none is
set; the password shows only as `passwordSet`).

Each settings tool changes one group, and only the settings you give. Every change asks you to confirm, listing each
setting as old → new; a call that changes nothing asks nothing and writes nothing. Before asking, the tools refuse
values Keycloak would accept and then fail on or drop: negative durations, email as username together with duplicate
emails, a default signature algorithm the realm has no active signing key for, a theme the server does not have, a
locale the login theme does not ship, and a default locale that is not supported. Keycloak's own checks, such as a
client session idle timeout above the SSO idle timeout or an unknown password policy, come back with Keycloak's
message. After the write the tool reads the realm back and fails, naming the setting, when Keycloak did not apply a
value. `setUnmanagedAttributePolicy` keeps the user profile's declared attributes. Turning admin permissions off keeps
their policies.

`listRealmKeys` shows each key's kid, algorithm, use (`SIG` or `ENC`), type, status (`ACTIVE`, `PASSIVE` or
`DISABLED`), priority, key provider and expiry, active keys first; it never returns key material. Managing key
providers stays in the admin console.

`addDefaultGroup` and `removeDefaultGroup` take a group path and ask you to confirm. Users created from then on join
every default group; existing users keep the groups they have. Adding a group that already is a default group, or
removing one that is not, asks nothing.

`updateSmtpSettings` changes only the fields you give; an empty text removes an optional field such as `replyTo`. The
question shows the password only as `(none)`, `(set)` or `(new)`, and no tool returns it. With authentication on,
changing `host`, `port`, `ssl`, `starttls`, `from` or `user` needs the password again, because Keycloak silently drops
the stored one when the destination changes; the tool refuses the change without it. Settings that use token
(XOAUTH2) authentication keep their destination and authentication; change those in the admin console. Keycloak checks
the sender and reply-to addresses and its message comes back as is. `clearSmtpSettings` removes the settings and the
stored password: Keycloak then sends no email for the realm.

`testSmtpSettings` has Keycloak send a test email with the stored settings to the address of the user the server acts
as: the signed-in user over HTTP, the configured admin over stdio. The master admin and service accounts have no
email address by default. Keycloak answers every failure the same way, so the tool lists the likely causes instead of
the one that happened.

## Users

Every tool that changes a user picked by id takes the username too, as `expectedUsername`: `updateUser`,
`resetPassword`, `deleteUser`, `deleteUserCredential`, `sendActionsEmail`, `clearUserLockout`, `logoutUser`,
`assignRealmRole`, `unassignRealmRole`, `assignClientRole`, `unassignClientRole`, `addUserToGroup`,
`removeUserFromGroup`, `linkUserFederatedIdentity`, `unlinkUserFederatedIdentity`, `revokeUserConsent`,
`setUserCredentialLabel` and `moveUserCredential`. The server reads the user first
and refuses the call, changing nothing, when the id names someone else; the comparison ignores case. Dialogs name
the user as `user jdoe (<id>)`.

| Tool | Effect | Example prompt |
|---|---|---|
| `searchUsers` | read-only | "List users in realm acme whose email ends with @corp.com." "Which disabled users of acme have an unverified email?" |
| `countUsers` | read-only | "How many users were created in realm acme since 1 January?" |
| `getUser` | read-only | "Show the attributes of user jdoe in realm acme." |
| `getUserGroups` | read-only | "Which groups is asmith in, in realm acme?" |
| `getUserRoles` | read-only | "Which roles does jdoe have in realm acme?" |
| `getUserEffectiveRoles` | read-only | "Which roles does jdoe really have in realm acme, and where do they come from?" |
| `createUser` | additive | "Create user cgreen in realm acme with email `cgreen@corp.com`." |
| `updateUser` | destructive | "Disable user bwhite in realm acme." |
| `resetPassword` | destructive | "Give jdoe in realm acme a temporary password." |
| `deleteUser`† | destructive | "Delete user cgreen from realm acme." |
| `listUserCredentials` | read-only | "Which credentials does asmith have in realm acme?" |
| `deleteUserCredential`† | destructive | "asmith lost her phone: remove her OTP device in realm acme." |
| `setUserCredentialLabel` | destructive | "Call asmith's OTP device in realm acme \"work phone\"." |
| `moveUserCredential` | destructive | "Make asmith's tablet the first OTP device in realm acme." |
| `listUserFederatedIdentities` | read-only | "Which external accounts is jdoe in realm acme linked to?" |
| `linkUserFederatedIdentity`† | additive | "Link jdoe in realm acme to user 4711 (j.doe) at the corp provider." |
| `unlinkUserFederatedIdentity`† | destructive | "Unlink jdoe in realm acme from the corp provider." |
| `listUserConsents` | read-only | "What did bwhite consent to in realm acme?" |
| `revokeUserConsent`† | destructive | "Revoke bwhite's consent for the mobile app in realm acme." |
| `sendActionsEmail` | additive, sends an email | "Email jdoe in realm acme a link to reset the password, valid for one hour." |
| `getUserLockout` | read-only | "Why can't bwhite log in to realm acme? Is he locked out?" |
| `clearUserLockout` | destructive | "Unlock bwhite in realm acme." |
| `clearAllLockouts`† | destructive | "The attack is over: clear every lockout in realm acme." |

`searchUsers` and `countUsers` take either `search` or field filters: `username`, `email`, `firstName`, `lastName`,
`exact`, `attributes` (all must match), `idpAlias` and `idpUserId`. `enabled`, `emailVerified`, `createdAfter` and
`createdBefore` (`yyyy-MM-dd`) combine with both. Keycloak includes service accounts in the results of the field
filters; a search by the other filters alone leaves them out. An attribute key cannot contain a colon or a backslash,
and a value cannot contain a backslash.

`createUser` and `updateUser` set `emailVerified` and `requiredActions`, which replaces the user's list; each new
action must be enabled in the realm, because Keycloak drops an unknown one silently. `updateUser` also renames a user,
when the realm allows editing usernames and does not use the email address as the username. An attribute given an
empty list is removed.

A link to an identity provider account lets whoever signs in with that account sign in as the user. The server refuses
a provider the realm does not have and an account that another user holds, both of which Keycloak accepts.
`revokeUserConsent` removes the consent and the client's offline tokens for the user, and the client's refresh tokens
stop working; the user's login sessions stay. `moveUserCredential` puts a credential after `afterCredentialId`, or
first when that is omitted.

`listUserCredentials` shows each credential's id, type, label and creation time, never its data.
`deleteUserCredential` names the credential in its dialog; deleting the password means the user cannot log in with
one until a new password is set. `sendActionsEmail` takes required action aliases (`UPDATE_PASSWORD`,
`CONFIGURE_TOTP`, `VERIFY_EMAIL` for a verification email and so on), an optional lifespan in seconds, and a
`clientId` with a `redirectUri` to return to. Before Keycloak sends anything it refuses actions that are unknown or
disabled in the realm, a user without email, and a `redirectUri` without `clientId`; the realm needs working SMTP
settings. `getUserLockout` says whether the realm counts failures at all (`bruteForceProtected`), so zero failures
in a realm without brute-force protection do not read as a clean record.

## Clients

| Tool | Effect | Example prompt |
|---|---|---|
| `listClients` | read-only | "List the clients of realm acme." |
| `getClient` | read-only | "Show the redirect URIs of client acme-web in realm acme." "Does acme-web allow the implicit flow or full scope?" |
| `getServiceAccount` | read-only | "Which roles and groups does the service account of reports-service have in realm acme?" |
| `createClient` | additive | "Create a confidential client billing-api in realm acme with service accounts enabled." |
| `updateClient` | destructive | "Add `https://app.acme.test/*` to the redirect URIs of acme-web in realm acme." |
| `deleteClient`† | destructive | "Delete the client billing-api from realm acme." |

## Client secrets

These tools exist only when the server runs with `MCP_CLIENT_SECRETS_ENABLED=true` (see
[Client secrets](configuration.md#client-secrets) under Configuration). Both refuse `master` and public or bearer-only
clients.

| Tool | Effect | Example prompt |
|---|---|---|
| `getClientSecret`† | read-only | "What is the secret of reports-service in realm acme?" |
| `regenerateClientSecret`† | destructive | "The billing-api secret leaked in realm acme; rotate it." |

## Client scopes

Scopes are addressed by name: `name` in the tools about the scope itself, `scope` in the tools about its mappers and
roles and about the clients that use it. The list and get tools show SAML scopes too; the write tools change OpenID
Connect scopes only and refuse a SAML scope. `deleteClientScope` refuses the scopes Keycloak creates in every realm,
such as `roles` and `profile`, because deleting one changes every token in the realm. Those scopes can still be updated
and assigned.

| Tool | Effect | Example prompt |
|---|---|---|
| `listClientScopes` | read-only | "Which client scopes does realm acme have, and which ones does every new client get?" |
| `getClientScope` | read-only | "Why is email_verified missing from the ID token in realm acme?" (shows each mapper's config) |
| `getClientClientScopes` | read-only | "Why doesn't reports-service get the roles claim in realm acme?" |
| `createClientScope` | additive | "Create a client scope billing:read in acme, shown on the consent screen as 'Read your invoices'." |
| `updateClientScope` | destructive | "Stop listing billing:read in the token's scope claim in realm acme." |
| `deleteClientScope`† | destructive | "Delete the client scope billing:read from realm acme." |
| `addClientScopeToClient` | additive | "Add billing:read to client acme-web as an optional scope in realm acme." |
| `removeClientScopeFromClient` | destructive | "Remove billing:read from client acme-web in realm acme." |
| `setRealmDefaultClientScope`† | destructive | "Make billing:read a default scope for every new client in acme." |
| `addClientScopeRole` | additive | "Limit the billing:read scope to the realm role viewer in acme." |
| `removeClientScopeRole` | destructive | "Remove the viewer role from the billing:read scope in acme." |

## Client scope mappers

Protocol mappers decide which claims a scope puts into tokens. They are addressed by name within their scope, on
OpenID Connect scopes only, built-in scopes included. Before a write, the tools check the mapper type id and every
supplied config key against the types the server reports, and refuse an unknown one with the valid keys. A new mapper
must have every key its type marks required. Updates change only the supplied keys.

| Tool | Effect | Example prompt |
|---|---|---|
| `listProtocolMapperTypes` | read-only | "Which mapper types can I use, and what config does a hardcoded claim need?" |
| `addClientScopeMapper` | additive | "Add a claim tenant with value acme to the access token of clients that use billing:read in acme." |
| `updateClientScopeMapper` | destructive | "Stop putting the client roles of the roles scope into the userinfo response in realm acme." |
| `deleteClientScopeMapper`† | destructive | "Remove the tenant claim from billing:read in realm acme." |

## Client mappers and scope mappings

These tools work on one OpenID Connect client and refuse a SAML client. A client's own protocol mappers put a claim
into that client's tokens only, where a client scope mapper reaches every client that uses the scope. They are
addressed by name and checked against the mapper types the server reports, like the client scope mappers. Scope
mappings list the realm roles and client roles a client may put into its tokens; they take effect only while the
client's `fullScopeAllowed` is false. `getClient` shows `fullScopeAllowed`, `scopeMappings` and `protocolMappers`.

| Tool | Effect | Example prompt |
|---|---|---|
| `addClientMapper` | additive | "Add a claim tenant with value acme to the access tokens of acme-web only, in realm acme." |
| `updateClientMapper` | destructive | "Change the tenant claim of acme-web to globex in realm acme." |
| `deleteClientMapper`† | destructive | "Remove the tenant claim from acme-web in realm acme." |
| `addScopeMapping` | additive | "Let reports-service put the realm role viewer into its tokens in realm acme." |
| `removeScopeMapping`† | destructive | "Stop reports-service from putting the admin role of billing-api into its tokens in realm acme." |
| `getExampleToken` | read-only | "Why is the roles claim missing from jdoe's access token for acme-web in realm acme?" |

`addScopeMapping` and `removeScopeMapping` take a role name, and `roleClientId` for a client role. They read the role
first and refuse an unknown one; adding a mapped role changes nothing, and removing an unmapped role is refused.
`getExampleToken` returns the claims of the access token (default), the ID token (`kind` `ID`) or the userinfo response
(`USERINFO`) that Keycloak would issue to the user for the client. `scope` adds client scopes to the request; each must
be `openid` or a default or optional scope of the client, since Keycloak would ignore any other name. The result is not
a signed or usable token and creates no session. Keycloak issues it for a disabled user too and skips required actions,
so it does not show whether the user can sign in.

## Identity providers

Identity providers are the external sign-ins of a realm (OpenID Connect, SAML, social). They are addressed by alias.
`createIdentityProvider` takes a type id that `listIdentityProviderTypes` shows and a config map, which Keycloak checks.
Updates change only the supplied fields and config keys. Disabling an enabled provider stops every sign-in through it,
so `updateIdentityProvider` asks you to [confirm](configuration.md#confirmations) that change only.

A `clientSecret` in the config is write-only. The create and update tools accept it without
`MCP_CLIENT_SECRETS_ENABLED`, and no tool returns it: results show `**********`. An update that leaves the secret out
keeps the stored one, unless it changes where the secret is sent (`tokenUrl`, `tokenIntrospectionUrl`, `clientId`,
`baseUrl` or `clientAuthMethod`). Keycloak then refuses with "Client secret must be re-entered ...", and the update must
supply `clientSecret` again. A config key given as an empty string is removed.

`importIdentityProviderConfig` has Keycloak fetch an OpenID Connect discovery document (`oidc`, `keycloak-oidc`,
`oauth2`) or SAML metadata (`saml`) and returns the config it reads from it. It creates nothing: pass the config, with
`clientId` and `clientSecret`, to `createIdentityProvider`, or the changed keys to `updateIdentityProvider`.
`reloadIdentityProviderKeys` has Keycloak fetch the signing keys again: for `oidc`, `keycloak-oidc` and `gitlab` from
`jwksUrl` when `useJwksUrl` is `true`, for `default-trust` from `jwksUrl` unless `useJwksUrl` is `false`, for `saml`
from `metadataDescriptorUrl` when `useMetadataDescriptorUrl` is `true` (a SAML import does not set it), and for `google`
and `linkedin-openid-connect` from their own URLs. Other types are refused. It reads the provider again after you
confirm and refuses if it changed meanwhile. Both tools ask you to [confirm](configuration.md#confirmations) and show
the URL, because Keycloak requests it from its own network. The URL must be `http` or `https` without user info;
Keycloak follows no redirect.

`exportIdentityProvider` returns the SAML service provider descriptor to hand to the other party; no other type has
one. Without a fixed Keycloak hostname, the URLs in it follow the URL the server uses to reach Keycloak, so check them
before you send it. `parseIdentityProviderCertificate` turns a certificate, public key or JWKS into `publicKey`,
`certificate` and `kid` and stores nothing. To use the result, set `signingCertificate` on a `saml` provider, or
`publicKeySignatureVerifier`, `publicKeySignatureVerifierKeyId` and `useJwksUrl` `false` on an OIDC one. The content
must be one certificate, one public key or a JWKS, as declared; a private key is refused, and only what was read, with
the public members of a JWKS, is sent to Keycloak.

`listIdentityProviders` also filters by `search` (alias and display name), `type` or `capability`, and `realmOnly`, and
pages with `first` and `max`. Without `max`, Keycloak returns at most 100 providers.

| Tool | Effect | Example prompt |
|---|---|---|
| `listIdentityProviderTypes` | read-only | "Which identity provider types does this Keycloak support?" |
| `listIdentityProviders` | read-only | "Which identity providers does acme have, and which are disabled?" |
| `getIdentityProvider` | read-only | "Why do users who sign in through corporate-oidc skip the review profile page in acme?" |
| `createIdentityProvider` | additive | "Add a Google sign-in to acme with client id X and secret Y." |
| `updateIdentityProvider` | destructive | "Point corporate-oidc in acme at the authorization URL `https://idp.corp/v2/auth`." |
| `updateIdentityProvider`† (disable) | destructive | "Turn off the github provider in realm acme." |
| `deleteIdentityProvider`† | destructive | "Remove the old-saml provider from realm acme." |
| `importIdentityProviderConfig`† | additive | "Set up an OIDC provider in acme for `https://idp.corp/realms/staff` from its discovery document." |
| `exportIdentityProvider` | read-only | "Give me the SAML metadata of partner-saml in acme so I can send it to the partner." |
| `reloadIdentityProviderKeys`† | additive | "The partner rotated their keys; make corporate-oidc in acme fetch them again." |
| `parseIdentityProviderCertificate` | read-only | "Here is the partner's new certificate. Use it for partner-saml in acme." |

`getIdentityProvider` also lists the provider's mappers, described next.

## Identity provider mappers

Identity provider mappers decide what Keycloak copies from an external sign-in into the local user: attributes, roles,
groups, the username, or session notes. They are addressed by name within their provider. Which mapper types a
provider can use depends on its type, so `listIdentityProviderMapperTypes` takes the provider's alias. Before a write,
the tools check the mapper type id against those types and every supplied config key against the type, and refuse an
unknown one with the valid ones. Keycloak itself stores a mapper of any type. Updates change only the supplied keys.

The sync mode decides on which sign-ins a mapper applies. It is the `syncMode` parameter, not a config key:

| Sync mode | Effect |
|---|---|
| `INHERIT` | Uses the provider's sync mode (its `syncMode` config key). The default for new mappers |
| `IMPORT` | Applies on the user's first sign-in through the provider only |
| `FORCE` | Applies on every sign-in, and overwrites what the user or an admin changed in between |
| `LEGACY` | Keycloak's earlier behavior; a mapper without a stored sync mode runs as `LEGACY` |

| Tool | Effect | Example prompt |
|---|---|---|
| `listIdentityProviderMapperTypes` | read-only | "Which mapper types can corporate-oidc use, and what config does a claim to attribute mapper need?" |
| `addIdentityProviderMapper` | additive | "Copy the department claim from corporate-oidc into the user attribute department in acme." |
| `updateIdentityProviderMapper` | destructive | "Make the email mapper of corporate-oidc in acme apply on every sign-in." |
| `deleteIdentityProviderMapper`† | destructive | "Remove the old group mapper from corporate-oidc in realm acme." |

## Authentication flows

Authentication flows decide how a realm signs users in: which steps run (password, OTP, an identity provider
redirect, ...), in which order, and which of them are required. Flows are addressed by alias. Steps and sub-flows of a
flow (executions) are addressed by the id that `getAuthenticationFlow` shows. `listAuthenticationFlows` shows what
uses each flow: realm slots such as `realm: BROWSER`, client overrides such as `client kiosk: BROWSER`, and identity
providers such as `identity provider corp: FIRST_BROKER_LOGIN`.

Built-in flows stay as Keycloak ships them, so a working sign-in is always there to bind back. The step and config
tools refuse a built-in flow. To change one, copy it, change the copy, then bind the copy:

1. `copyAuthenticationFlow` from `browser` to, say, `browser-otp`. A copy affects no sign-in yet.
2. Change the copy: `addFlowExecution`, `addFlowSubFlow`, `updateFlowExecution`, `moveFlowExecution` and
   `setExecutionConfig` need no confirmation.
3. `bindRealmFlow`† makes every sign-in of that kind in the realm run the copy at once; `setClientFlowOverride`† does
   that for one client. `bindRealmFlow` returns the flow it replaced, so you can bind it back.

Before each write the tools check what Keycloak does not: a requirement the step does not allow, a config key its
type does not declare, a config on a step that takes none, an execution id from another flow, and a move past the
first or last step. A flow in use cannot be deleted; the refusal names what uses it. A bind needs a top-level flow of
the right type: `CLIENT_AUTHENTICATION` takes a `client-flow`, every other slot and client override a `basic-flow`.

| Tool | Effect | Example prompt |
|---|---|---|
| `listAuthenticationFlows` | read-only | "Which flows does acme have, and which one runs for browser sign-in?" |
| `getAuthenticationFlow` | read-only | "Does acme's browser sign-in ask for OTP?" |
| `listAuthenticatorTypes` | read-only | "Which config does the Identity Provider Redirector step take?" |
| `createAuthenticationFlow` | additive | "Create an empty flow kiosk-login in acme." |
| `copyAuthenticationFlow` | additive | "Copy acme's browser flow to browser-otp." |
| `addFlowExecution` | additive | "Add an OTP step at the end of browser-otp's forms sub-flow." |
| `addFlowSubFlow` | additive | "Add a sub-flow step-up to kiosk-login." |
| `updateFlowExecution` | destructive | "Make OTP required in browser-otp." |
| `moveFlowExecution` | destructive | "Run Kerberos before Cookie in browser-otp." |
| `deleteFlowExecution`† | destructive | "Remove the WebAuthn step from browser-otp." |
| `setExecutionConfig` | destructive | "Send browser-otp's users straight to corporate-oidc." |
| `deleteExecutionConfig`† | destructive | "Remove the redirector config from browser-otp." |
| `bindRealmFlow`† | destructive | "Use browser-otp for browser sign-in in acme." |
| `setClientFlowOverride`† | destructive | "Let the kiosk client sign in with kiosk-login." |
| `deleteAuthenticationFlow`† | destructive | "Delete the old browser-2fa-test flow from acme." |

## Required actions

Required actions are steps Keycloak asks a user to finish at sign-in, such as `CONFIGURE_TOTP` (set up OTP),
`VERIFY_EMAIL` or `UPDATE_PASSWORD`. They are addressed by alias. A disabled action is never asked for, even when a
user has it pending; a default action is given to every new user. Keycloak asks for them in the order
`listRequiredActions` shows.

`updateRequiredAction` asks you to [confirm](configuration.md#confirmations) only two changes: disabling an enabled
action, and turning on a default action. When the action sets up a credential a flow can require (`CONFIGURE_TOTP` for
OTP, `webauthn-register` and `webauthn-register-passwordless` for WebAuthn), the dialog names every flow in use that
requires that step: with the setup action off, users without the credential cannot sign in through it. A step inside a
conditional sub-flow, as in the built-in `browser` flow, runs only for users who already have the credential and is not
named.

Keycloak replaces a whole required action, or a whole config, on every update, and drops config keys it does not
know without an error. The tools send the stored values back with your change, refuse undeclared config keys, and
refuse a move past the first or last action.

| Tool | Effect | Example prompt |
|---|---|---|
| `listRequiredActions` | read-only | "Is OTP setup enabled in acme, and do new users have to do it?" |
| `getRequiredAction` | read-only | "Which config does UPDATE_PASSWORD take in acme?" |
| `updateRequiredAction` | destructive | "Turn on Update Email in acme." |
| `updateRequiredAction`† (disable or default) | destructive | "Make every new acme user set up OTP." |
| `moveRequiredAction` | destructive | "Ask for email verification before profile update in acme." |
| `setRequiredActionConfig` | destructive | "Require re-authentication after 5 minutes before a password change in acme." |
| `deleteRequiredActionConfig` | destructive | "Reset the UPDATE_PASSWORD config in acme to its defaults." |

## Sessions

A session is a user's sign-in. A `REGULAR` session lasts while the user or app keeps using it; an `OFFLINE` session
belongs to an offline token, survives the regular session and has its own id. Sessions are addressed by the id the
list tools show, users by id, clients by `clientId`.

`deleteSession` ends one session without asking; the user can sign in again. Set `type=OFFLINE` for an offline session:
with the wrong type nothing ends, and the error says which type to use. `logoutUser` and `logoutRealm` ask you to
[confirm](configuration.md#confirmations), and the dialog says how many sessions will end. Both also make Keycloak
reject the tokens issued before the logout. Before 26.8.4, Keycloak's own user logout leaves offline sessions listed
with tokens that no longer work, so `logoutUser` deletes them too.

| Tool | Effect | Example prompt |
|---|---|---|
| `listUserSessions` | read-only | "Where is jdoe signed in, in realm acme?" |
| `listClientSessions` | read-only | "Who is using the portal client in acme right now?" |
| `getSessionStats` | read-only | "How many sessions does each acme client have?" |
| `deleteSession` | destructive | "End jdoe's session from 10.0.0.7 in acme." |
| `logoutUser`† | destructive | "Sign jdoe out everywhere in acme." |
| `logoutRealm`† | destructive | "Sign everyone out of realm staging." |

## Events

Keycloak records two kinds of events per realm, as the realm's event settings say: login events (sign-ins, sign-in
errors, logouts, token and account actions) and admin events (changes made through the admin API or console). New
realms record neither. Both lists come newest first, 50 at a time by default (up to 500), with filters that must all
match. Login events filter by type, `clientId`, user id, IP address and dates; admin events by operation and resource
type, resource path (`*` matches any part, as in `groups/*`), who acted (realm name, `clientId`, user id, IP address)
and dates. Unknown type names fail with a message naming them. Admin events show the JSON sent with each change only
when you ask for it, and only while the realm records it. The details of a login event come from Keycloak unchanged,
so a time among them, such as `not_before` in a lockout event, has no zone mark; it is UTC as well.

`updateEventSettings` changes only the settings you give, including `adminEventsExpiration`, the seconds admin events
are kept (0 keeps them forever). It asks you to [confirm](configuration.md#confirmations) when the change turns login
or admin events off, removes a listener, or sets or lowers the admin event expiry, which deletes older admin events.
`clearEvents` deletes every stored event of one kind and always asks.

| Tool | Effect | Example prompt |
|---|---|---|
| `getEventSettings` | read-only | "Which events does acme record?" |
| `updateEventSettings` | destructive | "Record login and admin events in acme and keep login events for 7 days." |
| `updateEventSettings`† (stop) | destructive | "Stop recording admin events in acme." |
| `updateEventSettings`† (admin expiry) | destructive | "Keep acme's admin events for 90 days." |
| `listEvents` | read-only | "Why can't jdoe sign in to acme? Show the recent sign-in errors." |
| `listAdminEvents` | read-only | "Who changed the groups in acme this week, and what did they send?" |
| `clearEvents`† | destructive | "Delete the login history of realm staging." |

## Roles

`assignRealmRole` asks you to [confirm](configuration.md#confirmations) when the role carries admin rights: roles of
the realm's `realm-management` client, held directly or through composite roles nested to any depth. The dialog names
those roles. When the Keycloak identity of the server may not read the realm's clients, the server cannot check, and
it asks for every role that reaches a client role. The same check guards `addCompositeRole`, `assignClientRole`,
`assignGroupRole` and `moveGroup`.

| Tool | Effect | Example prompt |
|---|---|---|
| `listRealmRoles` | read-only | "List the realm roles of acme." "Which roles of acme mention invoices?" |
| `listClientRoles` | read-only | "Which roles does client reports-service define in realm acme?" |
| `getRole` | read-only | "Who holds the viewer role in acme, and which roles does default-roles-acme contain?" "What attributes does the auditor role have?" |
| `createRealmRole` | additive | "Create a realm role auditor in acme." |
| `assignRealmRole` | additive | "Give jdoe the editor role in realm acme." |
| `assignRealmRole`† (admin rights) | additive | "Give jdoe the helpdesk role in realm acme." |
| `unassignRealmRole` | destructive | "Remove the editor role from jdoe in realm acme." |
| `deleteRealmRole`† | destructive | "Delete the realm role auditor from acme." |
| `updateRealmRole` | destructive | "Rename the realm role auditor to reviewer in acme." "Set the attribute cost-center to FIN-01 on auditor." |
| `addCompositeRole` | additive | "Make the auditor role include viewer in realm acme." |
| `addCompositeRole`† (admin rights) | additive | "Make the helpdesk role include manage-users of realm-management in acme." |
| `removeCompositeRole` | destructive | "Take viewer out of the auditor role in realm acme." |

`listRealmRoles` and `listClientRoles` take `search` (part of a name or description, any case; `%` and `_` are
wildcards). `getRole` shows a role's attributes, and `updateRealmRole` and `updateClientRole` set them: supplied keys
replace those keys, an empty list removes a key, and names and values take at most 255 characters.

`updateRealmRole` changes only what you give; holders keep the role under its new name. It refuses renaming the roles
Keycloak creates in every realm: `default-roles-<realm>`, `offline_access` and `uma_authorization`. The composite tools
take the role that changes (`role`, with `roleClientId` for a client role) and the role it gains or loses
(`composite`, with `compositeClientId`). `addCompositeRole` refuses a role that would contain itself, directly or
through a cycle, which Keycloak would accept. `removeCompositeRole` removes only a role contained directly, and refuses
any other.

## Client roles

These tools manage and grant the roles of one client. The create, update and delete tools refuse the clients Keycloak
creates in every realm (`realm-management`, `account`, `broker` and `admin-cli`), whose roles Keycloak itself relies
on; their roles can still be granted.

| Tool | Effect | Example prompt |
|---|---|---|
| `createClientRole` | additive | "Create a role invoices:write for client billing-api in realm acme." |
| `updateClientRole` | destructive | "Describe the invoices:write role of billing-api as 'Create and change invoices'." |
| `deleteClientRole`† | destructive | "Delete the role invoices:write of billing-api in realm acme." |
| `assignClientRole` | additive | "Give bob the invoices:write role of billing-api in realm acme." |
| `assignClientRole`† (admin rights) | additive | "Give bob the view-users role of realm-management in acme." |
| `unassignClientRole` | destructive | "Remove invoices:write of billing-api from bob in realm acme." |

`unassignClientRole` refuses a role the user does not hold directly; roles inherited through groups or composites stay.

## Groups

`getUserEffectiveRoles` and `getGroupEffectiveRoles` list every realm and client role that a user holds, or that a
group gives its members, through parent groups and composite roles too. Each role says whether it is mapped directly
(`direct`), which groups map it (`groups`) and which roles contain it (`containedIn`). They need `view-realm` and
`view-clients` of `realm-management`. Without `view-clients`, client roles can be missing with no error; when realm
roles are hidden, the call fails. A token can carry fewer roles (client scopes) or more (mappers).

`addUserToGroup` asks you to [confirm](configuration.md#confirmations) when the group or one of its parent groups
maps admin rights, since members inherit those roles. The check and the dialog are the same as for `assignRealmRole`.
`moveGroup` asks when the new parent groups map admin rights, and `assignGroupRole` when the role carries them: every
member, of the group and of its subgroups, gains them at once.

| Tool | Effect | Example prompt |
|---|---|---|
| `listGroups` | read-only | "Show the group tree of realm acme." |
| `getGroup` | read-only | "Which roles does group /finance grant in realm acme?" |
| `getGroupEffectiveRoles` | read-only | "Which roles does a member of /finance/payables get, and from where?" |
| `getGroupMembers` | read-only | "Who is in /finance/payables in realm acme?" |
| `createGroup` | additive | "Create a group audit under /finance in realm acme." |
| `addUserToGroup` | additive | "Add user jdoe to group finance in realm acme." |
| `addUserToGroup`† (admin rights) | additive | "Add jdoe to /it/admins in realm acme." |
| `removeUserFromGroup` | destructive | "Remove jdoe from /finance in realm acme." |
| `deleteGroup`† | destructive | "Delete the group /finance/audit in realm acme." |
| `updateGroup` | destructive | "Rename the group /finance to accounting in realm acme." |
| `moveGroup` | destructive | "Move /payables under /finance in realm acme." |
| `moveGroup`† (admin rights) | destructive | "Move /helpdesk under /it/admins in realm acme." |
| `assignGroupRole` | additive | "Give every member of /support the ticket-agent role in realm acme." |
| `assignGroupRole`† (admin rights) | additive | "Map view-users of realm-management to /support in realm acme." |
| `unassignGroupRole` | destructive | "Take the ticket-agent role off /support in realm acme." |

`updateGroup` sets the supplied attribute keys and keeps the others; subgroups follow a rename. `moveGroup` moves the
group with its subgroups and members, under `parentPath` or to the top level, and refuses a destination inside the
group itself. `assignGroupRole` and `unassignGroupRole` take a realm role, or a client role with `roleClientId`;
`unassignGroupRole` refuses a role that is not mapped to the group.

## Organizations

Organizations group the users of a customer or partner under a name, email domains and the identity providers they
sign in with. The realm must have them turned on: `updateRealmGeneralSettings` with `organizationsEnabled=true`. The
tools take an organization's id or its exact name; Keycloak finds no organization by its alias. `listOrganizations`,
`listOrganizationMembers`, `listOrganizationInvitations` and `getOrganizationGroupMembers` page with `first` and
`max`.

Members are `UNMANAGED` when an administrator added them and `MANAGED` when they joined by signing in through an
identity provider linked as `MANAGED`. Keycloak deletes the user account of a `MANAGED` member who leaves, and of
every `MANAGED` member when their organization is deleted, so `removeOrganizationMember` and `deleteOrganization`
always ask you to [confirm](configuration.md#confirmations) and say how many accounts go. `UNMANAGED` members stay
users. Disabling an organization makes Keycloak skip it at sign-in, leave it out of tokens and make its managed
members read-only, so `updateOrganization` asks for that change. `setOrganizationMembershipType` changes a member's
type; making a member `MANAGED` asks first, because a later removal or organization delete then deletes the account.

| Tool | Effect | Example prompt |
|---|---|---|
| `listOrganizations` | read-only | "Which organizations does acme have, and which domains do they own?" |
| `getOrganization` | read-only | "Show me Acme in realm acme: domains, member count and identity providers." |
| `listOrganizationMembers` | read-only | "Who are the members of Acme in realm acme, and which came in through its identity provider?" |
| `getUserOrganizations` | read-only | "Which organizations is jdoe in, in realm acme?" |
| `createOrganization` | additive | "Create the organization Acme with the domain acme.example in realm acme." |
| `updateOrganization` | destructive | "Add the domain acme.org to Acme in realm acme." |
| `updateOrganization`† (disable) | destructive | "Turn off the organization Acme in realm acme." |
| `deleteOrganization`† | destructive | "Delete the organization Acme in realm acme." |
| `addOrganizationMember` | additive | "Add jdoe to Acme in realm acme." |
| `removeOrganizationMember`† | destructive | "Remove jdoe from Acme in realm acme." |
| `linkOrganizationIdentityProvider` | destructive | "Let Acme's users sign in through acme-oidc and make them managed members." |
| `unlinkOrganizationIdentityProvider` | destructive | "Unlink acme-oidc from Acme in realm acme." |
| `listOrganizationInvitations` | read-only | "Which invitations to Acme in realm acme are still pending?" |
| `inviteOrganizationMember` | additive, sends an email | "Invite `dana@acme.example` to Acme in realm acme." |
| `resendOrganizationInvitation` | additive, sends an email | "Resend Dana's invitation to Acme in realm acme." |
| `revokeOrganizationInvitation`† | destructive | "Revoke the invitation for `dana@acme.example` to Acme in realm acme." |
| `setOrganizationMembershipType`† (to `MANAGED`) | destructive | "Make jdoe a managed member of Acme in realm acme." |
| `listOrganizationGroups` | read-only | "Which groups does Acme have in realm acme?" |
| `getOrganizationGroup` | read-only | "Show me Acme's group /eng/backend in realm acme." |
| `getOrganizationGroupMembers` | read-only | "Who is in Acme's group /eng in realm acme?" |
| `createOrganizationGroup` | additive | "Create the group eng in Acme, with backend under it, in realm acme." |
| `updateOrganizationGroup` | destructive | "Rename Acme's group /eng to engineering in realm acme." |
| `moveOrganizationGroup`† | destructive | "Move /eng/frontend to the top level of Acme in realm acme." |
| `deleteOrganizationGroup`† | destructive | "Delete Acme's group /eng in realm acme." |
| `addOrganizationGroupMember` | additive | "Add jdoe to Acme's group /eng in realm acme." |
| `removeOrganizationGroupMember` | destructive | "Remove jdoe from Acme's group /eng in realm acme." |

`updateOrganization` sets the supplied attribute keys and keeps the others; a supplied domain list replaces every
domain. Each domain has `verified`, `autoRedirect` and `identityProviderAlias`, the linked provider that users of the
domain are sent to. A name, alias or domain that another organization uses fails with Keycloak's message, and the alias
cannot change. `linkOrganizationIdentityProvider` sets `autoMembership` and `membershipType` on a new link, or changes
them on an existing one; `MANAGED` needs `autoMembership`, and only one organization per provider may use it. When the
settings of a new link fail, the link is removed again. Unlinking keeps the provider.

Invitations need the realm's SMTP settings: `inviteOrganizationMember` and `resendOrganizationInvitation` have
Keycloak email the address at once, and a failed send points at `testSmtpSettings`. An invitation names an email or
an existing user (`userId` with `expectedUsername`); a user of that email gets a link to join, anyone else a link to
register and join. `firstName` and `lastName` go together, because Keycloak drops one sent alone. `clientId` picks
the client whose home URL the user lands on after joining; without it, the account client sends the user to the
organization's redirect URL when set. Keycloak refuses an email that is already a member or has a pending
invitation, and a disabled organization. An invitation is `PENDING` until it expires (12 hours by default, the
realm's admin action token lifespan), then `EXPIRED`; joining or revoking deletes it. Resend and revoke name an
invitation by id or email. Resending replaces the invitation: a new id and expiry, and the old link stops working.
Revoking stops the emailed link.

Organization groups form their own tree, separate from realm groups: the [group tools](#groups) do not see
them, and these tools name them by a path inside the organization, such as `/eng/backend`. Only members of the
organization can join its groups; leaving a group keeps the organization membership, and leaving the organization
leaves its groups. `updateOrganizationGroup` renames a group or sets attribute keys and keeps its description.
`moveOrganizationGroup` refuses a move under the group itself or one of its subgroups. Deleting a group deletes its
subgroups; its members stay users. Keycloak 26.8.4 accepts role mappings on organization groups but grants them to
no member, so no tool sets them.

## Keycloak documentation

These tools read the AsciiDoc sources of the Keycloak documentation from GitHub (`keycloak/keycloak`, `docs/`
directory) at the release tag of the connected server, or of another version you name. They exist unless the server
runs with `MCP_DOCS_ENABLED=false`; see [Keycloak documentation](configuration.md#keycloak-documentation) under
Configuration.

| Tool | Effect | Example prompt |
|---|---|---|
| `listDocs` | read-only | "Which Keycloak docs cover authentication flows?" |
| `getDoc` | read-only | "How do I add OTP to the browser flow, according to our Keycloak's docs?" |
| `getReleaseNotes` | read-only | "What changed in our Keycloak release?" "What changed in 26.4?" |

Every answer names `version` (the one asked for, or the connected server's), `docsTag` (the release tag the docs come
from) and `exactMatch` (false when the version has no tag of its own, so the newest tag of its minor serves it).
`getServerVersion` returns the same `docsTag` and `exactMatch`, or `null` when docs are off or GitHub cannot be
reached; the version itself never depends on GitHub.

- `listDocs` lists the topics of the release: path, set (such as `server_admin` or a guide directory) and size. A
  query keeps the paths that hold every word, ignoring case. It matches paths only, not the text of the topics.
- `getDoc` reads one topic from `listDocs` as raw AsciiDoc, 40,000 characters at a time: `nextOffset` names the
  offset of the next page. It also returns the title, the topic's source URL on github.com, and the index paths of the
  files the topic includes, which `getDoc` reads separately. A path that is not in the release's index fails without
  a request to GitHub.
- `getReleaseNotes` returns every release note file of the version's minor up to the version, newest first: 26.4.6
  gives the notes of 26.4.6 and of 26.4.0.

The text comes from the Keycloak project as written for that release, with its attributes (such as
`{project_name}`) and `include::` lines left as they are.
