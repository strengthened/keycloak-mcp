# MCP clients

keycloak-mcp works with any MCP client that speaks stdio or Streamable HTTP. This page shows the client side of the
two setups in [Connect a client](connect.md) for the common coding agents:

- **stdio:** the client starts the server image for each session, and the server signs in with its
  [admin identity](connect.md#admin-identity).
- **Shared HTTP server:** each user signs in through the browser with the public client `keycloak-mcp` of the
  [issuer realm](connect.md#issuer-realm), and the server calls Keycloak as that user.
- **Without a browser:** for CI and scripts, the client sends a token that a script fetched.

> [!NOTE]
> The project checks only the Claude Code setup. Every other section follows that client's own MCP documentation,
> links the page and gives the date it was read. Clients change often: when a key or a command here no longer matches
> the client's documentation, the client's documentation is right.

The examples use the server at `https://mcp.example.com/mcp`, Keycloak at `https://keycloak.example.com`, and the
`master` service account `keycloak-mcp-admin` from [Admin identity](connect.md#admin-identity). Each example names the
server `keycloak`.

## What each client supports

The server uses these MCP features. A client that lacks one still gets the tools.

| Client | Sign-in with `keycloak-mcp` | Confirmation dialogs (elicitation) | [Prompts](prompts.md) | [Resources](resources.md) | [Skills](skills.md) |
|---|---|---|---|---|---|
| [Claude Code](#claude-code) | yes | yes | yes | yes | yes |
| [Codex](#codex) | yes | not documented | not documented | not documented | not documented |
| [Gemini CLI](#gemini-cli) | yes | not documented | yes | yes | not documented |
| [opencode](#opencode) | yes | yes | yes | as tools | not documented |
| [pi](#pi) | yes, with `pi-mcp-adapter` | yes, with `pi-mcp-adapter` | yes, with `pi-mcp-adapter` | as tools | not documented |
| [VS Code with GitHub Copilot](#vs-code-with-github-copilot) | yes | yes | no | only for MCP Apps | not documented |
| [GitHub Copilot CLI](#github-copilot-cli) | not documented | not documented | not documented | not documented | not documented |
| [Cursor](#cursor) | yes | yes | yes | yes | not documented |
| [Cline](#cline) | not documented | not documented | not documented | not documented | not documented |
| [Goose](#goose) | yes | not documented | not documented | not documented | not documented |

"Not documented" means the client's MCP documentation does not say; the feature may still work.

Confirmation dialogs matter for writes. By default (`MCP_CONFIRM_MODE=elicit`) a tool that changes or deletes
something asks through the client, and a client without form elicitation gets an error and nothing runs. For such a
client, start the server with `MCP_CONFIRM_MODE=flag`; see [Confirmations](configuration.md#confirmations) and
[Before you use it](risks.md).

### Sign-in callbacks

Each client receives the sign-in result on its own local callback URL, for example `http://localhost:33418/callback`
for Claude Code with `--callback-port 33418`, or `http://localhost:<random port>/oauth/callback` for Gemini CLI.
Keycloak accepts a loopback redirect URI on any port, so the two redirect URIs `http://localhost/*` and
`http://127.0.0.1/*` on the `keycloak-mcp` client cover every desktop client on this page. PKCE ties each sign-in to
the client that started it.

Two clients can also sign in from a web page, which needs one more redirect URI on `keycloak-mcp`:

| Client | Web redirect URI |
|---|---|
| Cursor web and Cloud Agents | `https://www.cursor.com/agents/mcp/oauth/callback` |
| VS Code for the Web | `https://vscode.dev/redirect` |

Add them only if your users sign in from there.

### A token without a browser

For the setups without a browser, [`docker/mcp-token.sh`](../docker/mcp-token.sh) gets a token for a user of the
issuer realm with the password grant and prints it as a header object:

```json
{"Authorization":"Bearer eyJhbGciOi..."}
```

Clients that run a header command on each connection can call the script directly. For clients that read a token from
an environment variable, set it from the script:

```bash
export KEYCLOAK_MCP_TOKEN=$(sh docker/mcp-token.sh | jq -r '.Authorization | sub("^Bearer "; "")')
```

A token from a variable stops working when it expires, after the access token lifespan of the issuer realm, so this
suits only short jobs.

The password grant needs Direct access grants on the `keycloak-mcp` client, and the machine holds a user's password.
Use a dedicated user with the `mcp-admin` role and only the admin roles the job needs. The script reads
`MCP_ISSUER_URL`, `MCP_USER` and `MCP_PASS`.

## Claude Code

Checked by the project. Documentation: <https://code.claude.com/docs/en/mcp>.

stdio:

```bash
claude mcp add keycloak \
  -e KEYCLOAK_URL=https://keycloak.example.com \
  -e KEYCLOAK_GRANT_TYPE=CLIENT_CREDENTIALS \
  -e KEYCLOAK_CLIENT_ID=keycloak-mcp-admin \
  -e KEYCLOAK_CLIENT_SECRET=<secret> \
  -- docker run -i --rm --read-only \
  -e KEYCLOAK_URL -e KEYCLOAK_GRANT_TYPE -e KEYCLOAK_CLIENT_ID -e KEYCLOAK_CLIENT_SECRET \
  ghcr.io/strengthened/keycloak-mcp:<version>-native -Dquarkus.profile=stdio
```

Claude Code stores the `-e` values in its configuration in plain text; add `--scope user` to make the server available
in every project.

Shared HTTP server:

```bash
claude mcp add --transport http --client-id keycloak-mcp --callback-port 33418 \
  keycloak https://mcp.example.com/mcp
claude mcp login keycloak
```

Without a browser, Claude Code runs the token script as a `headersHelper` on every connection and after a `401`:

```bash
claude mcp add-json keycloak \
  '{"type":"http","url":"https://mcp.example.com/mcp","headersHelper":"/path/to/mcp-token.sh"}'
```

In a session, prompts are slash commands such as `/mcp__keycloak__audit-realm acme`, skills are slash commands such
as `/keycloak:security-audit acme`, and resources are picked with `@`, for example
`@keycloak:keycloak://realms/acme`.

## Codex

OpenAI's coding agent. Documentation, read 2026-12-13:
<https://developers.openai.com/codex/mcp> and <https://developers.openai.com/codex/config-reference>.

Servers live in `~/.codex/config.toml`, or in `.codex/config.toml` of a trusted project.

stdio:

```toml
[mcp_servers.keycloak]
command = "docker"
args = ["run", "-i", "--rm", "--read-only",
  "-e", "KEYCLOAK_URL", "-e", "KEYCLOAK_GRANT_TYPE", "-e", "KEYCLOAK_CLIENT_ID", "-e", "KEYCLOAK_CLIENT_SECRET",
  "ghcr.io/strengthened/keycloak-mcp:<version>-native", "-Dquarkus.profile=stdio"]
env = { KEYCLOAK_URL = "https://keycloak.example.com", KEYCLOAK_GRANT_TYPE = "CLIENT_CREDENTIALS", KEYCLOAK_CLIENT_ID = "keycloak-mcp-admin" }
env_vars = ["KEYCLOAK_CLIENT_SECRET"]
```

`env` sets values; `env_vars` forwards variables from the environment Codex runs in, so the secret stays out of the
file.

Shared HTTP server:

```bash
codex mcp add keycloak --url https://mcp.example.com/mcp --oauth-client-id keycloak-mcp
codex mcp login keycloak
```

Codex requests the scopes the server advertises, and listens for the callback on `http://127.0.0.1` with a port it
picks, unless `mcp_servers.keycloak.oauth.callback_port` or the global `mcp_oauth_callback_port` sets one. The path is
`/callback`, or `/callback/<id>` with an ID derived from the server URL; `http://127.0.0.1/*` covers both.

On a machine without a local browser, `codex mcp login keycloak --no-browser` prints the sign-in URL. Open it in a
browser elsewhere, sign in, and paste the full URL the browser lands on back into the terminal, even if the page does
not load.

Without a browser, `http_headers_helper` runs a command that prints a JSON object of headers, which is what the token
script prints:

```toml
[mcp_servers.keycloak]
url = "https://mcp.example.com/mcp"
http_headers_helper = "/path/to/mcp-token.sh"
```

`bearer_token_env_var = "KEYCLOAK_MCP_TOKEN"` reads a token from a variable instead.

## Gemini CLI

Google's coding agent. Documentation, read 2026-12-13: <https://geminicli.com/docs/tools/mcp-server/>. Its site says
that Antigravity CLI replaced it on 2026-06-18 for unpaid and Google One users.

Servers live under `mcpServers` in `~/.gemini/settings.json`, or in `.gemini/settings.json` of the project.

stdio:

```json
{
  "mcpServers": {
    "keycloak": {
      "command": "docker",
      "args": ["run", "-i", "--rm", "--read-only",
        "-e", "KEYCLOAK_URL", "-e", "KEYCLOAK_GRANT_TYPE", "-e", "KEYCLOAK_CLIENT_ID", "-e", "KEYCLOAK_CLIENT_SECRET",
        "ghcr.io/strengthened/keycloak-mcp:<version>-native", "-Dquarkus.profile=stdio"],
      "env": {
        "KEYCLOAK_URL": "https://keycloak.example.com",
        "KEYCLOAK_GRANT_TYPE": "CLIENT_CREDENTIALS",
        "KEYCLOAK_CLIENT_ID": "keycloak-mcp-admin",
        "KEYCLOAK_CLIENT_SECRET": "$KEYCLOAK_CLIENT_SECRET"
      }
    }
  }
}
```

Gemini CLI removes variables that match `*TOKEN*`, `*SECRET*`, `*PASSWORD*`, `*KEY*`, `*AUTH*` or `*CREDENTIAL*`
from the environment it passes on, unless `env` names them. Every `KEYCLOAK_*` variable matches `*KEY*`, so all four
must be listed in `env`.

Shared HTTP server: `httpUrl` is the Streamable HTTP endpoint (`url` is for SSE).

```json
{
  "mcpServers": {
    "keycloak": {
      "httpUrl": "https://mcp.example.com/mcp",
      "oauth": {
        "enabled": true,
        "clientId": "keycloak-mcp"
      }
    }
  }
}
```

Sign in with `/mcp auth keycloak` in a session. The sign-in needs a local browser.

Without a browser, the documentation shows only fixed `headers`, such as `"Authorization": "Bearer <token>"`. It does
not say whether variables are expanded there.

Prompts are slash commands, and resources are referenced with `@`.

## opencode

Documentation, read 2026-12-13: <https://opencode.ai/docs/mcp-servers/>. It describes the configuration with servers
under `mcp.servers`; older versions may use another shape.

stdio, in `opencode.jsonc`:

```jsonc
{
  "$schema": "https://opencode.ai/config.json",
  "mcp": {
    "servers": {
      "keycloak": {
        "type": "local",
        "command": ["docker", "run", "-i", "--rm", "--read-only",
          "-e", "KEYCLOAK_URL", "-e", "KEYCLOAK_GRANT_TYPE", "-e", "KEYCLOAK_CLIENT_ID", "-e", "KEYCLOAK_CLIENT_SECRET",
          "ghcr.io/strengthened/keycloak-mcp:<version>-native", "-Dquarkus.profile=stdio"],
        "environment": {
          "KEYCLOAK_URL": "https://keycloak.example.com",
          "KEYCLOAK_GRANT_TYPE": "CLIENT_CREDENTIALS",
          "KEYCLOAK_CLIENT_ID": "keycloak-mcp-admin",
          "KEYCLOAK_CLIENT_SECRET": "{env:KEYCLOAK_CLIENT_SECRET}"
        }
      }
    }
  }
}
```

Shared HTTP server:

```jsonc
{
  "mcp": {
    "servers": {
      "keycloak": {
        "type": "remote",
        "url": "https://mcp.example.com/mcp",
        "oauth": { "client_id": "keycloak-mcp" }
      }
    }
  }
}
```

Sign in with `opencode mcp auth keycloak`, or `/mcps` in the TUI.

Without a browser, turn OAuth off and send the token from a variable:

```jsonc
{
  "mcp": {
    "servers": {
      "keycloak": {
        "type": "remote",
        "url": "https://mcp.example.com/mcp",
        "oauth": false,
        "headers": { "Authorization": "Bearer {env:KEYCLOAK_MCP_TOKEN}" }
      }
    }
  }
}
```

Prompts are commands named `keycloak:<prompt>`. Resources are read through opencode's `list_mcp_resources` and
`read_mcp_resource` tools.

## pi

Documentation, read 2026-12-13: <https://pi.dev> and <https://github.com/nicobailon/pi-mcp-adapter>.

pi has MCP built in since 0.99 (`pi mcp add`). The community extension `pi-mcp-adapter` replaces it and adds OAuth
sign-in, prompts and elicitation; this section follows the adapter. Install it with `pi install npm:pi-mcp-adapter`
and restart pi. It reads `.mcp.json` in the project, `~/.config/mcp/mcp.json`, and pi's own `~/.pi/agent/mcp.json`.

stdio:

```json
{
  "mcpServers": {
    "keycloak": {
      "command": "docker",
      "args": ["run", "-i", "--rm", "--read-only",
        "-e", "KEYCLOAK_URL", "-e", "KEYCLOAK_GRANT_TYPE", "-e", "KEYCLOAK_CLIENT_ID", "-e", "KEYCLOAK_CLIENT_SECRET",
        "ghcr.io/strengthened/keycloak-mcp:<version>-native", "-Dquarkus.profile=stdio"],
      "env": {
        "KEYCLOAK_URL": "https://keycloak.example.com",
        "KEYCLOAK_GRANT_TYPE": "CLIENT_CREDENTIALS",
        "KEYCLOAK_CLIENT_ID": "keycloak-mcp-admin",
        "KEYCLOAK_CLIENT_SECRET": "${KEYCLOAK_CLIENT_SECRET}"
      }
    }
  }
}
```

Shared HTTP server:

```json
{
  "mcpServers": {
    "keycloak": {
      "url": "https://mcp.example.com/mcp",
      "auth": "oauth",
      "oauth": { "clientId": "keycloak-mcp" }
    }
  }
}
```

Sign in with `/mcp-auth keycloak`. With a `clientId` and no `redirectUri`, the adapter listens on
`http://127.0.0.1:19876/callback`, or on the port in `MCP_OAUTH_CALLBACK_PORT`.

Without a browser, `"bearerTokenEnv": "KEYCLOAK_MCP_TOKEN"` sends the token from that variable.

Prompts are slash commands (`/mcp-adapter prompts` lists them), and resources are exposed as tools.

## VS Code with GitHub Copilot

Documentation, read 2026-12-13: <https://code.visualstudio.com/docs/copilot/customization/mcp-servers>,
<https://code.visualstudio.com/docs/agents/reference/mcp-configuration> and
<https://code.visualstudio.com/api/extension-guides/ai/mcp>.

Servers live under `mcpServers` in `.mcp.json` at the workspace root, or in `~/.copilot/mcp-config.json` for the user.
The older `.vscode/mcp.json` format with `servers` is deprecated.

stdio:

```json
{
  "mcpServers": {
    "keycloak": {
      "type": "stdio",
      "command": "docker",
      "args": ["run", "-i", "--rm", "--read-only",
        "-e", "KEYCLOAK_URL", "-e", "KEYCLOAK_GRANT_TYPE", "-e", "KEYCLOAK_CLIENT_ID", "-e", "KEYCLOAK_CLIENT_SECRET",
        "ghcr.io/strengthened/keycloak-mcp:<version>-native", "-Dquarkus.profile=stdio"],
      "env": {
        "KEYCLOAK_URL": "https://keycloak.example.com",
        "KEYCLOAK_GRANT_TYPE": "CLIENT_CREDENTIALS",
        "KEYCLOAK_CLIENT_ID": "keycloak-mcp-admin",
        "KEYCLOAK_CLIENT_SECRET": "${KEYCLOAK_CLIENT_SECRET}"
      }
    }
  }
}
```

Shared HTTP server:

```json
{
  "mcpServers": {
    "keycloak": {
      "type": "http",
      "url": "https://mcp.example.com/mcp",
      "oauthClientId": "keycloak-mcp"
    }
  }
}
```

VS Code opens the browser on the first connection. Its desktop callback is `http://127.0.0.1:33418/`.

Without a browser, `"headers": { "Authorization": "Bearer ${KEYCLOAK_MCP_TOKEN}" }` sends the token from a variable.

Copilot shows confirmation dialogs as form elicitation during an active turn; in Autopilot they are cancelled, so the
call fails and nothing changes. MCP prompts are not offered in Copilot sessions.

## GitHub Copilot CLI

Documentation, read 2026-12-13:
<https://docs.github.com/en/copilot/how-tos/copilot-cli/customize-copilot/add-mcp-servers>.

Servers live under `mcpServers` in `~/.copilot/mcp-config.json`, the file VS Code also reads, or in `.mcp.json` of a
trusted project. Its documentation writes stdio servers with `"type": "local"`:

```bash
copilot mcp add keycloak \
  --env KEYCLOAK_URL=https://keycloak.example.com \
  --env KEYCLOAK_GRANT_TYPE=CLIENT_CREDENTIALS \
  --env KEYCLOAK_CLIENT_ID=keycloak-mcp-admin \
  --env KEYCLOAK_CLIENT_SECRET=<secret> \
  -- docker run -i --rm --read-only \
  -e KEYCLOAK_URL -e KEYCLOAK_GRANT_TYPE -e KEYCLOAK_CLIENT_ID -e KEYCLOAK_CLIENT_SECRET \
  ghcr.io/strengthened/keycloak-mcp:<version>-native -Dquarkus.profile=stdio
```

The documentation suggests keeping credentials in environment variables and referencing them as `${VAR}` in the
configuration, but shows no example.

The documentation does not cover OAuth sign-in or a pre-registered client ID. To reach a shared HTTP server, send a
token:

```bash
copilot mcp add --transport http keycloak https://mcp.example.com/mcp \
  --header "Authorization: Bearer <token>"
```

## Cursor

Cursor's documentation now calls the product Grok Build. Documentation, read 2026-12-13:
<https://docs.grok.com/build/agents-window/mcp>.

Servers live under `mcpServers` in `.cursor/mcp.json` of the project or `~/.cursor/mcp.json`.

stdio:

```json
{
  "mcpServers": {
    "keycloak": {
      "type": "stdio",
      "command": "docker",
      "args": ["run", "-i", "--rm", "--read-only",
        "-e", "KEYCLOAK_URL", "-e", "KEYCLOAK_GRANT_TYPE", "-e", "KEYCLOAK_CLIENT_ID", "-e", "KEYCLOAK_CLIENT_SECRET",
        "ghcr.io/strengthened/keycloak-mcp:<version>-native", "-Dquarkus.profile=stdio"],
      "env": {
        "KEYCLOAK_URL": "https://keycloak.example.com",
        "KEYCLOAK_GRANT_TYPE": "CLIENT_CREDENTIALS",
        "KEYCLOAK_CLIENT_ID": "keycloak-mcp-admin",
        "KEYCLOAK_CLIENT_SECRET": "${env:KEYCLOAK_CLIENT_SECRET}"
      }
    }
  }
}
```

Shared HTTP server:

```json
{
  "mcpServers": {
    "keycloak": {
      "url": "https://mcp.example.com/mcp",
      "auth": { "CLIENT_ID": "keycloak-mcp" }
    }
  }
}
```

The desktop app's callback is `http://localhost:8787/callback`. Sign-in from the web needs the web redirect URI in
[Sign-in callbacks](#sign-in-callbacks). Hosted Cloud Agents do not read `~/.cursor/mcp.json`.

Without a browser, `"headers": { "Authorization": "Bearer ${env:KEYCLOAK_MCP_TOKEN}" }` sends the token from a
variable.

## Cline

Documentation, read 2026-12-13: <https://docs.cline.bot/mcp/configuring-mcp-servers>.

Servers live under `mcpServers` in `cline_mcp_settings.json`, which the "Configure MCP Servers" button opens, or in
`~/.cline/data/settings/cline_mcp_settings.json` for the CLI.

stdio:

```json
{
  "mcpServers": {
    "keycloak": {
      "command": "docker",
      "args": ["run", "-i", "--rm", "--read-only",
        "-e", "KEYCLOAK_URL", "-e", "KEYCLOAK_GRANT_TYPE", "-e", "KEYCLOAK_CLIENT_ID", "-e", "KEYCLOAK_CLIENT_SECRET",
        "ghcr.io/strengthened/keycloak-mcp:<version>-native", "-Dquarkus.profile=stdio"],
      "env": {
        "KEYCLOAK_URL": "https://keycloak.example.com",
        "KEYCLOAK_GRANT_TYPE": "CLIENT_CREDENTIALS",
        "KEYCLOAK_CLIENT_ID": "keycloak-mcp-admin",
        "KEYCLOAK_CLIENT_SECRET": "<secret>"
      }
    }
  }
}
```

The documentation shows no variable syntax, so the secret is in the file in plain text.

Shared HTTP server: set `"type": "streamableHttp"`; without it Cline uses the older SSE transport. The documentation
mentions an "Authorize OAuth" action but not a pre-registered client ID, so send a token:

```json
{
  "mcpServers": {
    "keycloak": {
      "type": "streamableHttp",
      "url": "https://mcp.example.com/mcp",
      "headers": { "Authorization": "Bearer <token>" }
    }
  }
}
```

## Goose

Documentation, read 2026-12-13: <https://goose-docs.ai/docs/getting-started/using-extensions>.

Goose calls MCP servers extensions and keeps them under `extensions` in `~/.config/goose/config.yaml`.

stdio:

```yaml
extensions:
  keycloak:
    name: Keycloak
    type: stdio
    cmd: docker
    args: [run, -i, --rm, --read-only,
      -e, KEYCLOAK_URL, -e, KEYCLOAK_GRANT_TYPE, -e, KEYCLOAK_CLIENT_ID, -e, KEYCLOAK_CLIENT_SECRET,
      "ghcr.io/strengthened/keycloak-mcp:<version>-native", -Dquarkus.profile=stdio]
    envs:
      KEYCLOAK_URL: https://keycloak.example.com
      KEYCLOAK_GRANT_TYPE: CLIENT_CREDENTIALS
      KEYCLOAK_CLIENT_ID: keycloak-mcp-admin
      KEYCLOAK_CLIENT_SECRET: <secret>
    enabled: true
    timeout: 300
```

Shared HTTP server:

```yaml
extensions:
  keycloak:
    name: Keycloak
    type: streamable_http
    uri: https://mcp.example.com/mcp
    client_id: keycloak-mcp
    enabled: true
    timeout: 300
```

Goose listens for the callback on `127.0.0.1` with a port it picks, unless `GOOSE_OAUTH_CALLBACK_PORT` sets one. The
page read does not cover headers for a setup without a browser.
