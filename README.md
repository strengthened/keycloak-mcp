<div align="center">

<img src="docs/assets/icon.svg" alt="keycloak-mcp icon" width="120">

# keycloak-mcp

An MCP server for the Keycloak Admin REST API. It lets an MCP client such as Claude Code, Codex, Gemini CLI, opencode
or pi inspect and administer a Keycloak server in plain language, over stdio for one user or over HTTP for a team.

**[Homepage](https://strengthened.github.io/projects/keycloak-mcp/)** ·
[Documentation](#documentation) ·
[Releases](https://github.com/strengthened/keycloak-mcp/releases) ·
[Changelog](CHANGELOG.md)

[![Release](https://img.shields.io/github/v/release/strengthened/keycloak-mcp)](https://github.com/strengthened/keycloak-mcp/releases)
[![CI](https://img.shields.io/github/actions/workflow/status/strengthened/keycloak-mcp/ci.yml?branch=main&label=CI&logo=githubactions&logoColor=white)](https://github.com/strengthened/keycloak-mcp/actions/workflows/ci.yml)
[![License](https://img.shields.io/github/license/strengthened/keycloak-mcp)](LICENSE)
[![OpenSSF Scorecard](https://api.scorecard.dev/projects/github.com/strengthened/keycloak-mcp/badge)](https://scorecard.dev/viewer/?uri=github.com/strengthened/keycloak-mcp)
[![OpenSSF Best Practices](https://www.bestpractices.dev/projects/18150/badge)](https://www.bestpractices.dev/projects/18150)
[![Image](https://img.shields.io/badge/image-ghcr.io-2496ED?logo=docker&logoColor=white)](https://github.com/strengthened/keycloak-mcp/pkgs/container/keycloak-mcp)
[![Helm chart](https://img.shields.io/badge/Helm-chart-0F1689?logo=helm&logoColor=white)](charts/keycloak-mcp/README.md)
<br>
[![MCP](https://img.shields.io/badge/MCP-server-000000?logo=modelcontextprotocol&logoColor=white)](https://modelcontextprotocol.io)
[![Keycloak](https://img.shields.io/badge/Keycloak-26-4D4D4D?logo=keycloak&logoColor=white)](https://www.keycloak.org)
[![Quarkus](https://img.shields.io/badge/Quarkus-3.40-4695EB?logo=quarkus&logoColor=white)](https://quarkus.io)
[![Java](https://img.shields.io/badge/Java-25-ED8B00?logo=openjdk&logoColor=white)](https://openjdk.org)

</div>

```bash
claude mcp add keycloak \
  -e KEYCLOAK_URL=https://keycloak.example.com \
  -e KEYCLOAK_GRANT_TYPE=CLIENT_CREDENTIALS \
  -e KEYCLOAK_CLIENT_ID=keycloak-mcp-admin \
  -e KEYCLOAK_CLIENT_SECRET=<secret> \
  -- docker run -i --rm --read-only \
  -e KEYCLOAK_URL -e KEYCLOAK_GRANT_TYPE -e KEYCLOAK_CLIENT_ID -e KEYCLOAK_CLIENT_SECRET \
  ghcr.io/strengthened/keycloak-mcp:latest -Dquarkus.profile=stdio
```

This adds the server to Claude Code and runs the native image over stdio with a service account of `master`.
[Admin identity](docs/connect.md#admin-identity) shows how to create one with only the roles you need, and
[MCP clients](docs/clients.md) shows the same setup for Codex, Gemini CLI, opencode, pi, GitHub Copilot, Cursor, Cline
and Goose.

> [!WARNING]
> The write tools change a live Keycloak server, and the MCP client chooses which tool to call and with which
> arguments. Try the server against a test Keycloak first. [Before you use it](docs/risks.md) lists the risks.

## What you get

| Surface | What it offers |
| :- | :- |
| [166 tools](docs/tools.md) | Realms, users, clients, client secrets, client scopes and their mappers, identity providers and their mappers, organizations, authentication flows, required actions, sessions, events, roles, groups, and the Keycloak documentation of the connected release |
| [4 resources](docs/resources.md) | Read-only realm data (`keycloak://realms`, `keycloak://realms/{realm}`), the server version and the documentation topics (`keycloak://docs/{path}`) |
| [4 prompts](docs/prompts.md) | `audit-realm`, `troubleshoot-login`, `setup-client` and `review-upgrade` |
| [4 skills](docs/skills.md) | `safe-changes`, `login-troubleshooting`, `flow-change` and `security-audit`, through the MCP Skills extension |

## Guardrails

- Every write tool refuses the `master` realm.
- Deletes and realm-level changes run only after you accept a confirmation dialog that the server sends through the
  MCP client. Clients without dialogs can use `MCP_CONFIRM_MODE=flag` instead, where the call needs `confirm=true`.
- Tools that return client secrets exist only with `MCP_CLIENT_SECRETS_ENABLED=true`.
- `MCP_READ_ONLY=true` leaves only the read-only tools; see [Read-only mode](docs/configuration.md#read-only-mode).
- Over HTTP the server has no Keycloak identity of its own: it exchanges each user's token and calls Keycloak as that
  user, so Keycloak checks the user's own admin roles.

## Run it

| Setup | Who signs in | Guide |
| :- | :- | :- |
| stdio, started by the MCP client for each session | Nobody; the server uses its admin identity | [stdio](docs/connect.md#stdio) |
| Shared HTTP server behind your reverse proxy | Each user, through the browser | [Shared HTTP server](docs/connect.md#shared-http-server) |
| Shared HTTP server on Kubernetes, from the Helm chart | Each user, through the browser | [On Kubernetes](docs/connect.md#on-kubernetes) |

Each release publishes the images `ghcr.io/strengthened/keycloak-mcp:<version>` (Java runtime) and
`:<version>-native` (native build, also `latest`) for `linux/amd64` and `linux/arm64`, both distroless and running as
user 65532. The [releases page](https://github.com/strengthened/keycloak-mcp/releases) also has the JVM application
for Java 25 and native Linux binaries. The target is Keycloak 26.

## Try asking

- "Which groups is jdoe in, in realm acme?"
- "Create a confidential client `reports` in realm acme with the service account on."
- "Why can't asmith sign in to realm acme?"
- "Audit realm acme and list what you would change, without changing anything."

[Tools](docs/tools.md) has an example prompt for every tool.

## Documentation

| Document | Contents |
| :- | :- |
| [Before you use it](docs/risks.md) | The risks of letting an MCP client change a Keycloak server, and how to limit them |
| [Connect a client](docs/connect.md) | The images, the admin service account for stdio, and a shared HTTP server that acts as each signed-in user, on its own or on Kubernetes |
| [MCP clients](docs/clients.md) | The client side of each setup for Claude Code, Codex, Gemini CLI, opencode, pi, GitHub Copilot, Cursor, Cline and Goose, and the MCP features each supports |
| [Configuration](docs/configuration.md) | Target Keycloak and grant types, HTTP authentication, CORS, OAuth sign-in, health, metrics, traces and audit logs, confirmations, client secrets |
| [Tools](docs/tools.md) | Every tool with an example prompt |
| [Resources](docs/resources.md) | The read-only realm data and documentation offered as MCP resources |
| [Prompts](docs/prompts.md) | The prompts for auditing a realm, troubleshooting a sign-in, setting up a client and reviewing an upgrade |
| [Skills](docs/skills.md) | The Agent Skills for longer jobs |
| [Helm chart](charts/keycloak-mcp/README.md) | Values, secret options, exposure and replicas for the Kubernetes deployment |
| [Versioning](docs/versioning.md) | What the public surface is, which changes are breaking, and the Keycloak version the tests run against |
| [Development](docs/development.md) | Building from source, the local Keycloak, tests, native and distroless builds, quality checks, CI and releases |

## Development

You need Java 25 and Docker. The repository's compose file starts a local Keycloak with sample data, and the tests use
Dev Services, so no Keycloak setup is needed:

```bash
./mvnw verify
```

[Development](docs/development.md) covers the local Keycloak, dev mode, connecting a client to a build from source,
and the release process. Contributions are welcome under [CONTRIBUTING.md](CONTRIBUTING.md), which requires a
Developer Certificate of Origin sign-off on every commit.

## License

Copyright 2026 Filippo Buletto. keycloak-mcp is licensed under the
[European Union Public Licence v. 1.2](LICENSE) (EUPL-1.2). You may use it for any purpose, personal or commercial. If
you distribute a modified version, or let others use one over a network, you must publish its source code under the
EUPL-1.2 and keep the copyright and licence notices.

**Non-commercial project.** The author supplies keycloak-mcp free of charge and does not sell it, offer paid support
or paid features, or otherwise monetise it. This describes how the author supplies the project; it does not restrict
your use, which the licence governs. The project comes with no commitment to support, maintenance, fixes, security
updates or releases, and issues and pull requests may be answered, or not, at the maintainer's discretion. Nothing in
this repository, its issues or its discussions is a promise about the software's fitness for any purpose.

**Disclaimer.** This project is not affiliated with, endorsed by or sponsored by the Keycloak project or the Cloud
Native Computing Foundation (CNCF). Keycloak is a CNCF project, licensed separately under the Apache License 2.0;
"Keycloak" is a trademark of its owners and is used here only to describe what this project works with. The software
is provided "as is", without warranty of any kind. To the fullest extent permitted by applicable law, neither the
original author nor any current owner or contributor of this project is liable for any damage, loss or
misconfiguration caused by using it, including changes it makes to a Keycloak server. See Articles 7 and 8 of the
licence for the full terms.
