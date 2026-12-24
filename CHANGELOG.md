# Changelog

All notable changes to keycloak-mcp are listed here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.5.0] - 2026-12-24

### Added

- Organization tools: `listOrganizations`, `getOrganization`, `listOrganizationMembers`, `getUserOrganizations`,
  `createOrganization`, `updateOrganization`, `deleteOrganization`, `addOrganizationMember`,
  `removeOrganizationMember`, `linkOrganizationIdentityProvider` and `unlinkOrganizationIdentityProvider`. They take
  an organization's id or exact name. Removing a member, deleting an organization and disabling one ask for
  confirmation; the questions say when Keycloak deletes `MANAGED` members' accounts.
- Organization invitation tools: `listOrganizationInvitations`, `inviteOrganizationMember` (by email, or an existing
  user by id, with an optional `clientId` for where the user lands), `resendOrganizationInvitation` and
  `revokeOrganizationInvitation`, which asks for confirmation. Invite and resend have Keycloak send an email, so they
  need the realm's SMTP settings.
- `setOrganizationMembershipType`, which asks for confirmation when it makes a member `MANAGED`.
- Organization group tools: `listOrganizationGroups`, `getOrganizationGroup`, `getOrganizationGroupMembers`,
  `createOrganizationGroup`, `updateOrganizationGroup`, `moveOrganizationGroup`, `deleteOrganizationGroup`,
  `addOrganizationGroupMember` and `removeOrganizationGroupMember`. They name groups by a path inside the
  organization; moving and deleting a group ask for confirmation.
- User identity tools: `listUserFederatedIdentities`, `linkUserFederatedIdentity`, `unlinkUserFederatedIdentity`,
  `listUserConsents` and `revokeUserConsent`. Linking, unlinking and revoking ask for confirmation. A link to a
  provider the realm does not have, or to an account another user holds, is refused.
- `countUsers`, `setUserCredentialLabel` and `moveUserCredential`.
- `searchUsers` filters by username, email, first and last name, exact match, enabled, email verified, attributes,
  identity provider link and creation date.
- `updateUser` changes the username, the email verification flag and the required actions; `createUser` takes the
  last two.
- `getUserEffectiveRoles` and `getGroupEffectiveRoles`: every realm and client role through groups, parent groups and
  composite roles, with where each comes from. Without `view-clients`, client roles can be missing.
- `search`, `first` and `max` on `listRealmRoles` and `listClientRoles`.
- Role attributes: `getRole` shows them, and `updateRealmRole` and `updateClientRole` set them.
- Identity provider tools: `importIdentityProviderConfig` (from an OpenID Connect discovery or SAML metadata URL),
  `exportIdentityProvider` (the SAML service provider descriptor), `reloadIdentityProviderKeys` and
  `parseIdentityProviderCertificate`. The import and the key reload have Keycloak fetch a URL, so both ask for
  confirmation that shows it. The reload takes the provider types whose keys URL is known, and the certificate tool
  sends Keycloak only a public certificate, key or JWKS that it has read itself.
- `listIdentityProviders` takes `search`, `type`, `capability`, `realmOnly`, `first` and `max`, and states that
  Keycloak returns at most 100 providers without `max`. `createIdentityProvider` and `updateIdentityProvider` take
  `addReadTokenRoleOnCreate`, and `getIdentityProvider` shows it.

### Changed

- The tests and the compose setup run against Keycloak 26.8.4 (was 26.8.2). Since 26.8.3, Keycloak requires
  `manage-realm` to add or remove a realm default client scope, so `setRealmDefaultClientScope` fails without it on
  that version; `manage-clients` was enough before.
- The server calls Keycloak through the admin client 26.0.13 (was 26.0.12), whose types match the Keycloak 26.8
  representations.

### Fixed

- The error for a realm with organizations off names `updateRealmGeneral`; it named a tool that does not exist.
- The `safe-changes` skill lists every tool that asks for confirmation, and `security-audit` counts the implicit flow.
- On Keycloak 26.8.4, `logoutUser` reported 0 offline sessions ended. Since 26.8.4, Keycloak's user logout ends the
  offline sessions itself, so the delete that follows found none; the reply now counts them.
- A cancelled confirmation no longer says "the user dismissed the dialog". A client also cancels a question it could
  not show, so the refusal now says the request was cancelled and the question may not have been shown.

### Security

- Quarkus 3.40.2.1 (was 3.40.2), which fixes CVE-2026-121844 and CVE-2026-121840, two authorization bypasses in
  path-based HTTP security. keycloak-mcp's default configuration does not meet the conditions for either. Request
  paths that are ambiguous after decoding, such as `%2F` with matrix parameters or a backslash, now get HTTP 400.

## [1.4.0] - 2026-12-14

### Added

- `MCP_DOCS_DIR`: a directory of docs, one folder per release tag (`<dir>/26.8.2/docs/...`), that the doc tools, the
  docs resource and `getServerVersion` read before GitHub. A version whose tag is not in the directory goes to GitHub,
  or, when GitHub cannot be reached, to the newest tag of its minor in the directory.
- `MCP_DOCS_NETWORK=false` serves `MCP_DOCS_DIR` only, so no docs request leaves the server. Startup fails when it is
  set without `MCP_DOCS_DIR`, and when `MCP_DOCS_DIR` is not a readable directory.
- The image `ghcr.io/strengthened/keycloak-mcp-docs` holds the Keycloak docs of the latest patch of the newest three
  Keycloak minors for `linux/amd64` and `linux/arm64`, in the layout of `MCP_DOCS_DIR`. A monthly workflow rebuilds
  it, with a build provenance attestation and an SBOM attestation. It is meant for the chart's
  `docs.dir.image.reference` in air-gapped clusters and is best-effort.
- Each GitHub Release carries `keycloak-mcp-<version>.sigstore.json`, the Sigstore bundle of the build provenance of
  its assets, for `gh attestation verify --bundle`.

### Changed

- After a docs request fails with a timeout, a refused connection, a reset or a TLS error, the client stops calling that
  host for 60 seconds, and calls fail at once with the same message and `(not retried until <time>)`. A GitHub API
  rate limit holds the host until its reset time. These calls are recorded with the status `down`.
- A docs request that ends in a connection reset is retried once after 200 ms. Timeouts, refused connections and TLS
  errors are not retried.
- When the hourly refresh of a Keycloak release tag list fails, the server keeps using the expired list and tries the
  refresh again on the next call. A minor version with no list still fails.
- With docs on, the server checks at startup, in the background, that the docs API answers. If it does not, it logs one
  warning with the error and the hint, and calls to the docs host fail at once for 60 seconds.

- A docs request that ends in a connection reset now fails with `connection was reset` and the status `reset` on
  `keycloak.mcp.docs.requests` and on the span, instead of `failed: IOException`. Other network errors keep the
  message of their cause.
- A docs request that times out, cannot connect, is reset or fails the TLS handshake now ends its error with a hint:
  set `MCP_DOCS_ENABLED=false`, set `MCP_DOCS_DIR` to a directory of docs, or set `MCP_DOCS_API_URL` and
  `MCP_DOCS_RAW_URL` to a mirror.

## [1.3.0] - 2026-12-13

### Added

- A project icon. The server sends it in its `initialize` result, as SVG and as a 64x64 PNG embedded in `data:` URIs,
  so MCP clients that show server icons need no network access to load it.
- [MCP clients](docs/clients.md): the client side of the stdio, shared HTTP and browserless setups for Claude Code,
  Codex, Gemini CLI, opencode, pi, VS Code with GitHub Copilot, Copilot CLI, Cursor, Cline and Goose, and the MCP
  features each supports. Only the Claude Code setup is checked by the project; the other sections follow each
  client's own documentation.

### Changed

- [Issuer realm](docs/connect.md#issuer-realm): the public client `keycloak-mcp` registers the redirect URIs
  `http://localhost/*` and `http://127.0.0.1/*` instead of `http://localhost:33418/callback`, so every desktop client
  can sign in with its own callback. A realm set up with the old URI keeps working for Claude Code; add the two URIs
  for other clients.

## [1.2.0] - 2026-12-13

### Added

- [Read-only mode](docs/configuration.md#read-only-mode): `MCP_READ_ONLY=true` lists and runs only the tools whose
  `readOnlyHint` is true, and hides the `setup-client` prompt. The Helm chart sets it with `readOnly`.

## [1.1.0] - 2026-12-13

### Added

- Every release asset and image carries a signed build provenance attestation, checked with
  `gh attestation verify`; see [Get the server](docs/connect.md#get-the-server).
- CycloneDX SBOMs: one release asset per binary and for the JVM application, a signed SBOM attestation per image, and
  the binary's SBOM in the native images as `/work/application.cdx.json`, so image scanners see the Java libraries
  compiled into it.

## [1.0.0] - 2026-12-12

### Added

- [Versioning](docs/versioning.md) describes the public surface, which changes are breaking, and the Keycloak
  version the tests run against.
- Realm settings tools, one per group of `getRealm`: `updateRealmGeneral`, `updateRealmLogin`,
  `updateRealmSessions`, `updateRealmTokens`, `setPasswordPolicy`, `updateBruteForce`, `updateRealmThemes` and
  `setUnmanagedAttributePolicy`. They change only the settings given, ask for a
  [confirmation](docs/configuration.md#confirmations) that lists each change as old → new, refuse values Keycloak
  would accept and then fail on or drop (unknown themes and locales, a signature algorithm without a key, email as
  username with duplicate emails, negative durations), and read the realm back. See [Realms](docs/tools.md#realms).
- `getEventSettings` shows and `updateEventSettings` changes `adminEventsExpiration`, the seconds admin events are
  kept. Setting or lowering it asks for a confirmation, because Keycloak then deletes older admin events.
- `KEYCLOAK_CA_FILE` names a PEM file with the CA certificates of a Keycloak whose certificate comes from a private
  CA. The server trusts that file for every Keycloak connection, over stdio and HTTP, instead of the JDK's trust
  store; the docs client keeps its own. See [Private CA](docs/configuration.md#private-ca).
- User helpdesk tools: `listUserCredentials` and `deleteUserCredential` (asks) for a lost OTP device or passkey,
  `sendActionsEmail` for an email with required actions such as `UPDATE_PASSWORD` or `VERIFY_EMAIL`, and
  `getUserLockout`, `clearUserLockout` and `clearAllLockouts` (asks) for brute-force lockouts. See
  [Users](docs/tools.md#users).
- Client mapper tools: `addClientMapper`, `updateClientMapper` and `deleteClientMapper` (asks) for a claim in one
  client's tokens, `addScopeMapping` and `removeScopeMapping` (asks) for the roles a client may put into its tokens,
  and `getExampleToken` for the claims a user's access token, ID token or userinfo response would carry. See
  [Client mappers and scope mappings](docs/tools.md#client-mappers-and-scope-mappings).
- Group and role tools: `updateGroup` and `moveGroup` (asks for admin rights) to rename, set attributes on and move a
  group; `assignGroupRole` (asks for admin rights) and `unassignGroupRole` for group role mappings; `updateRealmRole`,
  `addCompositeRole` (asks for admin rights) and `removeCompositeRole`; and `createClientRole`, `updateClientRole`,
  `deleteClientRole` (asks), `assignClientRole` (asks for admin rights) and `unassignClientRole` for client roles. See
  [Roles](docs/tools.md#roles), [Client roles](docs/tools.md#client-roles) and [Groups](docs/tools.md#groups).
- Realm keys, default groups and SMTP: `listRealmKeys` shows a realm's keys without key material; `addDefaultGroup`
  and `removeDefaultGroup` (ask) choose the groups new users join; `updateSmtpSettings` (asks) changes the SMTP
  settings, merging the given fields and asking for the password again when the destination changes, so Keycloak never
  drops it silently; `clearSmtpSettings` (asks) removes them; `testSmtpSettings` sends Keycloak's test email.
  `getRealm` and the realm resource show `defaultGroups` and `smtp`, with the password only as `passwordSet`. See
  [Realms](docs/tools.md#realms).

### Changed

- **Breaking:** `getRealm` and the `keycloak://realms/{realm}` resource group the settings like the new tools:
  `displayName` and `enabled` move under `general`, `sslRequired` moves from `login` to `general`, and the session
  timeouts move from `tokens` to `sessions`. New fields: the HTML display name, user-managed access, organizations,
  admin permissions, editable usernames, remember-me and client offline session lifespans, login and action token
  lifespans, the signature algorithm, device code settings, `themes` and `localization`.
- **Breaking:** `addClientScopeToClient`, `removeClientScopeFromClient`, `addClientScopeRole` and
  `removeClientScopeRole` take the client scope as `scope` instead of `name`, as the scope mapper tools do.
  `addClientScopeRole` and `removeClientScopeRole` also take a client role's client as `roleClientId` instead of
  `clientId`, as `addScopeMapping` and `assignGroupRole` do.
- **Breaking:** `getRealmRole` is now `getRole`, since it returns client roles too; its arguments are unchanged.
- **Breaking:** the client scope type is uppercase, like every other value list: `addClientScopeToClient` takes
  `type` `DEFAULT` or `OPTIONAL`, `setRealmDefaultClientScope` takes `DEFAULT`, `OPTIONAL` or `NONE`, and
  `listClientScopes` shows `realmDefault` as `DEFAULT`, `OPTIONAL` or `NONE`. The tool schemas now list the values.
- **Breaking:** `deleteSession` takes `type` (`REGULAR`, the default, or `OFFLINE`) instead of the `offline` flag,
  as `listClientSessions` does and as `listUserSessions` shows it.
- **Breaking:** times in tool output are ISO-8601 UTC strings, such as `2026-12-12T10:15:30.123Z`, instead of epoch
  milliseconds: `time` in `listEvents` and `listAdminEvents`, `start` and `lastAccess` in the session lists,
  `createdDate` in `listUserCredentials`, `createdTimestamp` in `getUser`, and `lastFailure` and `lockedUntil` in
  `getUserLockout`. `listRealmKeys` already showed `validTo` this way. `dateFrom` and `dateTo` still accept
  `yyyy-MM-dd` or epoch milliseconds.
- Quarkus 3.40.2 (was 3.40.1.2) and quarkus-mcp-server 2.1.1 (was 2.1.0).

### Fixed

- Write tools refuse the `master` realm in any case and with surrounding spaces, such as `MASTER`, or `master`
  with a trailing space. On a Keycloak whose database compares realm names without case or trailing spaces (MySQL
  and MariaDB with their default collations), those names could reach the master realm.

## [0.6.0] - 2026-12-08

### Added

- Every tool has a title and the MCP behavior hints `readOnlyHint`, `destructiveHint`, `idempotentHint` and
  `openWorldHint`, so clients can tell reads from changes. The [Tools](docs/tools.md) page shows each tool's effect.
- The HTTP server can limit tool calls per user: `MCP_RATE_LIMIT_CALLS` calls per `MCP_RATE_LIMIT_PERIOD` (default
  `1m`), counted on each replica. A call over the limit fails as a tool error before it reaches Keycloak, and the
  audit line and `keycloak_mcp_tool_calls_total` show `outcome="limited"`. Off by default. See
  [Rate limit](docs/configuration.md#rate-limit).

### Changed

- `assignRealmRole` and `addUserToGroup` ask for a [confirmation](docs/configuration.md#confirmations) when the grant
  carries roles of the realm's `realm-management` client (admin rights), directly, through nested composite roles or
  through a parent group, and the dialog names those roles. With `MCP_CONFIRM_MODE=flag` they then need
  `confirm=true`. When the server may not read the realm's clients, they ask for every grant that reaches a client
  role.
- **Breaking:** `updateUser`, `resetPassword`, `deleteUser`, `logoutUser`, `assignRealmRole`, `unassignRealmRole`,
  `addUserToGroup` and `removeUserFromGroup` require `expectedUsername`, the username of the user named by `userId`.
  The server refuses the call, changing nothing, when the id names someone else. Dialogs name the user as
  `user <username> (<id>)` instead of the id alone.

## [0.5.0] - 2026-12-02

### Added

- `listDocs`, `getDoc` and `getReleaseNotes` read the Keycloak documentation (the AsciiDoc sources on GitHub) of the
  connected release, or of another version, and name the release tag they read. `getServerVersion` gains `docsTag`
  and `exactMatch`.
- Resources `keycloak://server/version` and `keycloak://docs/{path}` (a percent-encoded topic path, with completion).
- The `review-upgrade` prompt lists the changes between the connected release and a target version, and the realms
  they affect, without changing anything.
- `login-troubleshooting`, `flow-change` and `security-audit` read the docs of the connected release before
  advising.
- `MCP_DOCS_ENABLED` (default `true`), `MCP_DOCS_API_URL` and `MCP_DOCS_RAW_URL` for a mirror,
  `MCP_DOCS_TLS_CONFIGURATION`, `MCP_DOCS_PROXY` and `MCP_DOCS_NO_PROXY` for the docs client, and the request timer
  `keycloak.mcp.docs.requests`.

### Changed

- Quarkus 3.40.1.2 (was 3.40.1) and Guava 33.8.0-jre (was 33.7.2-jre); the base image
  `quarkus-distroless-image:2.0` moves to a newer digest.

## [0.4.0] - 2026-11-30

### Added

- Prometheus metrics at `/q/metrics` on the management port 9000, next to health: tool calls by tool and outcome,
  Keycloak Admin API calls by route template and status, the MCP request timers of quarkus-mcp-server, HTTP and JVM
  metrics. Tag values hold no realm names or ids.
- OpenTelemetry traces, off until `QUARKUS_OTEL_SDK_DISABLED=false` and an OTLP endpoint are set. Spans lose query
  strings, the MCP session id, error messages and, unless `MCP_TRACING_KEEP_PATH_IDS=true`, the ids in Admin API URLs
  before export.
- One audit line per tool call (tool, realm, the caller's token `sub`, outcome, duration, a session hash unless the
  request is stateless), and `MCP_LOG_FORMAT=json` for JSON console and file logs. `MCP_AUDIT_CALLER=username` adds
  the caller's username.
- Chart values `metrics.monitor` (a `PodMonitor`, or a `ServiceMonitor` with a headless metrics Service),
  `networkPolicy.metricsFrom`, `tracing.otlpEndpoint`, `tracing.headersSecret` and `logs.format` (default `json`).

## [0.3.0] - 2026-11-28

### Added

- Health endpoints for the HTTP server on the management port 9000: `/q/health/live`, `/q/health/ready` (down while
  the issuer realm is unreachable) and `/q/health/started`, without a token. Port 8080 doesn't serve them, and the
  stdio server opens no management port. The images expose port 9000.
- A Helm chart for the shared HTTP server in `charts/keycloak-mcp`, versioned on its own and published to
  `oci://ghcr.io/strengthened/charts/keycloak-mcp` on `chart-v<version>` tags.

## [0.2.0] - 2026-11-28

First release. It has the features of the withdrawn 0.1.0, published from the repository's new home in the
`strengthened` organization.

### Added

- 92 tools for the Keycloak Admin REST API in these families: realms, users, clients, client secrets, client scopes,
  client scope mappers, identity providers, identity provider mappers, authentication flows, required actions,
  sessions, events, roles and groups. See [Tools](https://github.com/strengthened/keycloak-mcp/blob/v0.2.0/docs/tools.md).
- Write tools refuse the `master` realm. Destructive tools and realm-level changes ask for confirmation through an MCP
  elicitation, or, with `MCP_CONFIRM_MODE=flag` for clients without elicitation, need a `confirm=true` argument.
- Client secret tools, present only with `MCP_CLIENT_SECRETS_ENABLED=true`.
- Two read-only MCP resources, `keycloak://realms` and `keycloak://realms/{realm}`.
- Three MCP prompts: `audit-realm`, `troubleshoot-login` and `setup-client`.
- Four Agent Skills through the MCP Skills extension: `safe-changes`, `login-troubleshooting`, `flow-change` and
  `security-audit`.
- Two transports in one build: stdio, with an admin identity (password or client credentials grant), and Streamable
  HTTP, which accepts bearer tokens with the `mcp-admin` role, exchanges each user's token for an Admin API token and
  publishes OAuth protected resource metadata for browser sign-in. CORS for browser clients is configurable.
- Container images on GHCR for `linux/amd64` and `linux/arm64`, both distroless and running as user 65532:
  `ghcr.io/strengthened/keycloak-mcp:0.2.0` (Java runtime made with `jlink`) and `:0.2.0-native` (native build,
  also tagged `latest`).
- Release assets: the JVM application `keycloak-mcp-0.2.0.zip` (Java 25), the native binaries
  `keycloak-mcp-0.2.0-linux-amd64` and `keycloak-mcp-0.2.0-linux-arm64`, and `SHA256SUMS`.

### Changed

- Compared with 0.1.0, the repository moved to <https://github.com/strengthened/keycloak-mcp>, the images to
  `ghcr.io/strengthened/keycloak-mcp`, and the Maven groupId and Java package to `io.github.strengthened`.

## [0.1.0] - 2026-11-27 [YANKED]

Withdrawn on 2026-11-28. This release served as a release candidate: its GitHub Release and its images under
`ghcr.io/filippobuletto/keycloak-mcp` were deleted when the repository moved to the `strengthened` organization.
0.2.0 is the first release.

### Added

- 92 tools for the Keycloak Admin REST API in these families: realms, users, clients, client secrets, client scopes,
  client scope mappers, identity providers, identity provider mappers, authentication flows, required actions,
  sessions, events, roles and groups. See [Tools](https://github.com/strengthened/keycloak-mcp/blob/v0.1.0/docs/tools.md).
- Write tools refuse the `master` realm. Destructive tools and realm-level changes ask for confirmation through an MCP
  elicitation, or, with `MCP_CONFIRM_MODE=flag` for clients without elicitation, need a `confirm=true` argument.
- Client secret tools, present only with `MCP_CLIENT_SECRETS_ENABLED=true`.
- Two read-only MCP resources, `keycloak://realms` and `keycloak://realms/{realm}`.
- Three MCP prompts: `audit-realm`, `troubleshoot-login` and `setup-client`.
- Four Agent Skills through the MCP Skills extension: `safe-changes`, `login-troubleshooting`, `flow-change` and
  `security-audit`.
- Two transports in one build: stdio, with an admin identity (password or client credentials grant), and Streamable
  HTTP, which accepts bearer tokens with the `mcp-admin` role, exchanges each user's token for an Admin API token and
  publishes OAuth protected resource metadata for browser sign-in. CORS for browser clients is configurable.
- Container images on GHCR for `linux/amd64` and `linux/arm64`, both distroless and running as user 65532:
  `ghcr.io/filippobuletto/keycloak-mcp:0.1.0` (Java runtime made with `jlink`) and `:0.1.0-native` (native build,
  also tagged `latest`).
- Release assets: the JVM application `keycloak-mcp-0.1.0.zip` (Java 25), the native binaries
  `keycloak-mcp-0.1.0-linux-amd64` and `keycloak-mcp-0.1.0-linux-arm64`, and `SHA256SUMS`.

[Unreleased]: https://github.com/strengthened/keycloak-mcp/compare/v1.4.0...HEAD
[1.4.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/v1.4.0
[1.3.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/v1.3.0
[1.2.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/v1.2.0
[1.1.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/v1.1.0
[1.0.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/v1.0.0
[0.6.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/v0.6.0
[0.5.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/v0.5.0
[0.4.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/v0.4.0
[0.3.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/v0.3.0
[0.2.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/v0.2.0
[0.1.0]: https://github.com/strengthened/keycloak-mcp/tree/v0.1.0
