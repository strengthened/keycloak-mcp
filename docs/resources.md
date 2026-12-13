# Resources

Besides [tools](tools.md), the server offers read-only realm data and the Keycloak documentation as MCP resources.
Reading a resource never writes to Keycloak. The realm and version resources return JSON in the same shape as the
matching tool.

| URI | Content |
|---|---|
| `keycloak://realms` | Every realm: id, name, display name, enabled flag (as `listRealms`) |
| `keycloak://realms/{realm}` | One realm's settings (as `getRealm`), grouped as the realm settings tools change them |
| `keycloak://server/version` | The Keycloak version and the release tag of its docs (as `getServerVersion`) |
| `keycloak://docs/{path}` | One documentation topic of the connected release, the whole file as `text/asciidoc` |

[Realms](tools.md#realms) under Tools describes the realm settings and their groups.

How a client offers resources differs; [MCP clients](clients.md#what-each-client-supports) shows which clients read
them. In Claude Code, type `@` and pick a resource, or type its URI with the server name, for example
`@keycloak:keycloak://realms/acme`. The server completes the realm name in the template for clients that ask. An
unknown realm fails with "Realm X not found".

The docs template takes a [`listDocs`](tools.md#keycloak-documentation) path with each `/` written as `%2F`, for
example `@keycloak:keycloak://docs/guides%2Fserver%2Fhostname.adoc`. The server completes the path for clients that
ask: in Claude Code, type `@keycloak:keycloak://docs/` and then any part of the path, such as `hostname`. It offers at
most 50 paths that contain the typed text, ignoring case, those starting with it first. A path outside the release's index
fails with "No doc X in Keycloak T; use listDocs to find one"; when GitHub cannot be reached the read fails with the
reason. With `MCP_DOCS_ENABLED=false` the template is gone, and `keycloak://server/version` has no `docsTag`.
