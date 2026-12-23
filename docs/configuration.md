# Configuration

Set these as environment variables. They apply to the `stdio` and `http` profiles and to the default production
profile.

## Target Keycloak

| Variable | Default | Meaning |
|---|---|---|
| `KEYCLOAK_URL` | none, required | Base URL of the Keycloak the tools administer |
| `KEYCLOAK_CA_FILE` | unset | PEM file with the CA certificates of a Keycloak with a private CA; see [Private CA](#private-ca) |
| `KEYCLOAK_AUTH_REALM` | `master` | Realm the server authenticates against |
| `KEYCLOAK_CLIENT_ID` | `admin-cli` | Client used to get the admin token |
| `KEYCLOAK_GRANT_TYPE` | `PASSWORD` | `PASSWORD` or `CLIENT_CREDENTIALS` |
| `KEYCLOAK_USERNAME` | empty | Admin user, for `PASSWORD` |
| `KEYCLOAK_PASSWORD` | empty | Admin password, for `PASSWORD` |
| `KEYCLOAK_CLIENT_SECRET` | empty | Client secret, for `CLIENT_CREDENTIALS` |

Every variable but `KEYCLOAK_URL` and `KEYCLOAK_CA_FILE` sets the server's admin identity, which only the `stdio`
profile has. Over stdio the tools act with the permissions of this identity, so give it only the roles the tools you
use need. The HTTP server (the `http` and default production profiles) ignores these variables: it acts as the
signed-in user, see [HTTP authentication](#http-authentication).

### Private CA

When Keycloak's certificate comes from a private CA, set `KEYCLOAK_CA_FILE` to a PEM file with that CA's
certificates. The server then trusts that file, and only that file, for every Keycloak connection: the admin calls,
and over HTTP also the token checks against the issuer realm and the token exchange. The file replaces the JDK's
trust store for these connections, so it must hold every CA they need, including the issuer's when `MCP_OIDC_URL`
points to another host. Hostname verification stays on.

A file that is missing or unreadable stops startup with an error that names the path. Unset, the server trusts the
JDK's trust store, as before. The docs client keeps its own trust store, set with `MCP_DOCS_TLS_CONFIGURATION`; see
[Keycloak documentation](#keycloak-documentation). [Connect a client](connect.md#private-ca) shows the file
mounted into the container and the chart's `keycloakCaBundle` value.

## Grant types

These apply to the `stdio` profile. `PASSWORD` is the default and logs in as an admin user through `admin-cli`.

`CLIENT_CREDENTIALS` logs in as a confidential client's service account, so no user password is needed. Since
Keycloak 26.8, that client needs the `kc-admin-api` client scope, or every tool call fails with
`Keycloak returned 401 Unauthorized`. [Admin identity](connect.md#admin-identity) shows how to set up such a client on
your Keycloak, and [Service account](development.md#service-account) does the same against the compose Keycloak.

## HTTP authentication

| Variable | Default | Meaning |
|---|---|---|
| `MCP_OIDC_URL` | `${KEYCLOAK_URL}/realms/master` | Issuer of the bearer tokens that clients send to `/mcp`; a realm of the Keycloak at `KEYCLOAK_URL` |
| `MCP_OIDC_AUDIENCE` | `keycloak-mcp-server` | Audience every token must carry |
| `MCP_OIDC_CLIENT_ID` | `keycloak-mcp-server` | Confidential client of the issuer realm that exchanges the users' tokens |
| `MCP_OIDC_CLIENT_SECRET` | none, required | That client's secret |
| `MCP_OIDC_ROLE` | `mcp-admin` | Realm role every token must carry |
| `MCP_OIDC_SCOPE` | `mcp:tools` | Client scope that clients request at sign-in; it must exist in the issuer realm |
| `MCP_PUBLIC_URL` | unset | The `/mcp` URL as clients reach it, reported in the OAuth metadata |

Requests to `/mcp` get these answers:

| Request | Answer |
|---|---|
| No token or an invalid token | `401 Unauthorized` |
| Valid token without the role | `403 Forbidden` with `WWW-Authenticate: Bearer error="insufficient_scope", scope="mcp:tools", ...` |
| Valid token with the role | The MCP response |

For each request that calls Keycloak, the server exchanges the user's token at the issuer realm (standard token
exchange, with `scope=kc-admin-api`) and calls the Admin REST API with the result, so Keycloak checks the user's own
admin roles. A failed exchange, for example after the user's session ended, fails the tool call with
`Token exchange at the issuer failed:` and Keycloak's error; the server never falls back to another identity. The
exchange works only inside one Keycloak, so the issuer must be a realm of the Keycloak at `KEYCLOAK_URL`:

| Setup | Configuration |
|---|---|
| Users of `master` manage the realms their admin roles allow (default) | Set only `KEYCLOAK_URL` |
| Users of one realm manage only that realm, with roles of its `realm-management` client | `MCP_OIDC_URL=${KEYCLOAK_URL}/realms/<realm>` |

[Issuer realm](connect.md#issuer-realm) lists the clients, scope and role the issuer realm needs.

## Browser clients (CORS)

Clients that run outside a browser, such as coding agents in a terminal or an editor, send no `Origin` header and
need no CORS setup. A web page can call `/mcp` only from an origin listed in `MCP_CORS_ORIGINS`:

| Variable | Default | Meaning |
|---|---|---|
| `MCP_CORS_ORIGINS` | empty: same-origin requests only | Comma-separated browser origins trusted to call `/mcp` |

```shell
MCP_CORS_ORIGINS=https://console.example.com,https://admin.example.com
```

- The server refuses to start when the list contains a bare `*`, because that would let any website call `/mcp`.
- A value enclosed in `/` is a regular expression, and the server logs a warning for each one at startup. The list
  treats a backslash as an escape character, so write `\\.` for a literal dot. A single `\.` becomes `.`, which
  matches any character and trusts more origins than intended. In a properties file, write four backslashes.

```shell
MCP_CORS_ORIGINS='/https://[a-z0-9-]+\\.corp\\.example\\.com/'
```

- Browsers never send cookies: the server allows no credentials, and clients authenticate with the bearer token.
- A request from an origin that isn't listed gets `403`. The token check still applies to listed origins.

## OAuth sign-in

The `401` answer points MCP clients at the server's OAuth protected resource metadata (RFC 9728), which names the
issuer realm and the scope to request:

| `MCP_PUBLIC_URL` | Metadata URL | `resource` in it |
|---|---|---|
| `https://mcp.example.com/mcp` | `https://mcp.example.com/.well-known/oauth-protected-resource/mcp` | `https://mcp.example.com/mcp` |
| unset | `https://<request host>/.well-known/oauth-protected-resource` | `https://<request host>` |

Set `MCP_PUBLIC_URL` whenever clients sign in with OAuth. Clients such as Claude Code check that the advertised
resource is the URL they connected to. Behind a proxy, use the public URL. Run the HTTP transport behind TLS whenever
it is reachable from other machines.

The scope only makes the sign-in request valid; access still needs the `MCP_OIDC_ROLE` role. Create the
`MCP_OIDC_SCOPE` client scope in the issuer realm, and a public client for the MCP clients with the redirect URIs
`http://localhost/*` and `http://127.0.0.1/*` and an audience mapper for `MCP_OIDC_AUDIENCE`; see
[Sign-in callbacks](clients.md#sign-in-callbacks).

## Health

The HTTP server (the `http` and default production profiles) serves health endpoints on a separate management port,
for health checkers such as the kubelet. They answer without a token. Port 8080 doesn't serve them, and the `stdio`
profile opens no management port.

| Path on port 9000 | Answer |
|---|---|
| `/q/health/live` | `200` with `"status": "UP"` while the server runs |
| `/q/health/ready` | `200` with `"status": "UP"`; `503` with `"status": "DOWN"` while the issuer realm is unreachable (check `OIDC Provider Health Check`) |
| `/q/health/started` | `200` once startup has finished |

`QUARKUS_MANAGEMENT_PORT` changes the port, and `QUARKUS_MANAGEMENT_HOST` the address it listens on (default all
addresses). Keep the port off the public proxy.

## Observability

The server reports what it does through three signals. None of them holds tool arguments, tool results or tokens.

```mermaid
flowchart LR
  server[keycloak-mcp] -- "/q/metrics on port 9000, scraped" --> prom[Prometheus]
  server -- "OTLP, only when an endpoint is set" --> otel[Trace collector]
  server -- "console: stdout over HTTP, stderr over stdio" --> logs[Log store]
```

### Metrics

The HTTP server always serves Prometheus metrics at `/q/metrics` on the management port, next to [health](#health),
without a token. Port 8080 doesn't serve them, and the `stdio` profile opens no management port.

| Metric | Tags | Meaning |
|---|---|---|
| `keycloak_mcp_tool_calls_total` | `tool`, `outcome` (`ok`, `tool_error`, `declined`, `limited`) | Tool calls by how they ended |
| `keycloak_mcp_admin_requests_seconds` | `method`, `route`, `status` | Keycloak Admin API calls; `route` is a template such as `/admin/realms/{realm}/users/{id}` |
| `mcp_server_requests_<method>_seconds` | `mcp_server`, `failure`, plus `tool_name`, `resource_uri` or `prompt_name` | Every MCP request, for example `mcp_server_requests_tools_call_seconds` |
| `mcp_server_connections_active` | | Open MCP connections |
| `http_server_requests_seconds` | `method`, `uri`, `status`, `outcome` | HTTP requests, including `401` and `403` answers on `/mcp` |

The JVM and process metrics come from Micrometer as well. Tag values stay bounded: an unknown tool or prompt name
shows as `unknown`, a resource read shows its URI template, and no tag holds a realm name or an object id. The
`mcp_server_requests_*` timers count a tool error as a success (`failure="none"`), because the call itself succeeded;
use `keycloak_mcp_tool_calls_total` for error rates.

### Traces

Tracing is off by default, and the server opens no connection for it. Turn it on with the Quarkus OpenTelemetry
settings:

| Variable | Meaning |
|---|---|
| `QUARKUS_OTEL_SDK_DISABLED` | `false` turns tracing on |
| `QUARKUS_OTEL_EXPORTER_OTLP_ENDPOINT` | The collector, for example `http://otel-collector:4317`; use `https` outside your own network |
| `QUARKUS_OTEL_EXPORTER_OTLP_HEADERS` | Headers such as an API key, `authorization=Bearer <key>`; keep the value in a secret store |
| `QUARKUS_OTEL_TRACES_SAMPLER`, `QUARKUS_OTEL_TRACES_SAMPLER_ARG` | Sampling, for example `parentbased_traceidratio` and `0.1` |
| `MCP_TRACING_KEEP_PATH_IDS` | `true` keeps realm names and ids in Admin API span URLs, for debugging (default `false`) |

Each MCP request becomes a span named after its method, `tools/call <tool>` for a tool call. The token exchange and
each Admin API call become client spans. Before export, every span loses query strings (user searches put names and
email addresses there), the MCP session id and JSON-RPC error messages. Exception events keep only the exception
type, and Admin API URLs show their route template unless `MCP_TRACING_KEEP_PATH_IDS=true`. Outbound calls carry
`traceparent`, never `baggage`.

With quarkus-mcp-server 2.1.0, two limits apply. The Admin API and token spans start their own traces instead of
joining the `tools/call` span. A trace context that a client sends in a request's `_meta` is not applied yet. A
`parentbased_*` sampler follows the sampled flag of the request, so `traceidratio` is the choice when the server
alone should decide what is sampled. With tracing on, Quarkus logs one `OpenTelemetry API usage issue detected`
warning at startup: its metric exemplar sampler asks for the current span outside any trace. The warning is harmless.

### Logs

`MCP_LOG_FORMAT` sets the log format: `text` (the default) or `json`, one JSON object per line with the trace and
span ids when tracing is on. Any other value stops startup with an error naming the variable. A log file
(`QUARKUS_LOG_FILE_ENABLED=true`) uses the same format as the console. Over stdio, logs go to stderr; stdout carries
only the MCP protocol.

Each tool call writes one audit line at `INFO` on the category `io.github.strengthened.keycloakmcp.audit`:

```text
tool="getUser" realm="acme" caller="154ea35c-eb61-4e2a-b029-df5cfe56a0c0" outcome="ok" durationMs=42 session="1f0c9a3e5b7d2c4a"
```

| Field | Meaning |
|---|---|
| `tool` | The tool |
| `realm` | The call's `realm` argument, when the tool has one; quoted, escaped and cut at 128 characters |
| `caller` | The token's `sub`, the same id Keycloak's admin events record; over stdio, the configured username or client id |
| `callerName` | The token's `preferred_username`, only with `MCP_AUDIT_CALLER=username` and only when the token carries it |
| `outcome` | `ok`, `tool_error`, `declined` (a confirmation was refused, or `confirm=true` was missing), or `limited` (refused by the [rate limit](#rate-limit)) |
| `durationMs` | Time from the call to its answer |
| `session` | The first 16 hex characters of the SHA-256 of the MCP session id: it groups one session's calls without revealing the id. Absent for stateless requests (protocol `2026-07-28` and later), which have no session |

The line never holds the other arguments or the result. In JSON logs the fields are also separate keys under
`mdc`. `QUARKUS_LOG_CATEGORY__IO_GITHUB_STRENGTHENED_KEYCLOAKMCP_AUDIT__LEVEL=WARN` turns the audit lines off.

The audit line is an operational log: it lives wherever you ship the console output, and calls that fail before they
reach a tool (an unknown tool, a rejected token) leave none; `http_server_requests_seconds` counts the `401` and `403`
answers. Keycloak's own [admin events](tools.md#events) remain the record of what changed in Keycloak.

## Confirmations

The tools marked † in [Tools](tools.md) ask you to confirm before they change anything, and so do
`updateIdentityProvider` when it disables an enabled provider, `updateRequiredAction` when it disables an enabled action
or turns on a default action, `updateEventSettings` when it stops recording events, and `assignRealmRole` and
`addUserToGroup` when the grant carries roles of the realm's `realm-management` client (see [Roles](tools.md#roles)).

```mermaid
flowchart TD
    call["Tool call that needs a confirmation"] --> mode{"MCP_CONFIRM_MODE"}
    mode -- elicit --> support{"Client supports<br/>form elicitation?"}
    support -- no --> err["Error naming MCP_CONFIRM_MODE=flag"]
    support -- yes --> dialog["Dialog with action, target,<br/>realm and consequence"]
    dialog --> answer{"Accepted with<br/>the box ticked?"}
    answer -- yes --> run["Tool runs"]
    answer -- "no, cancelled or timed out" --> fail["Call fails"]
    mode -- flag --> flag{"confirm=true?"}
    flag -- yes --> run
    flag -- no --> fail
    err & fail --> same[("Keycloak unchanged")]
```

| Variable | Default | Meaning |
|---|---|---|
| `MCP_CONFIRM_MODE` | `elicit` | `elicit`: the server sends a confirmation dialog through the MCP client. `flag`: the call needs `confirm=true`, which the client sets |
| `QUARKUS_MCP_SERVER_ELICITATION_DEFAULT_TIMEOUT` | `60s` | How long the server waits for an answer to the dialog |

- In `elicit` mode the dialog names the action, the target, the realm and the consequence, and has one checkbox. The
  tool runs only if you accept with the box ticked. Declining, cancelling, leaving the box unticked, or not answering
  in time fails the call, and Keycloak is unchanged. The `confirm` argument is ignored.
- `elicit` mode needs a client that supports MCP elicitation in form mode, such as Claude Code;
  [MCP clients](clients.md#what-each-client-supports) lists the others. A client without it
  gets an error that names `MCP_CONFIRM_MODE=flag`, and nothing runs.
- On connections with MCP protocol revision 2026-07-28, the server returns the dialog as an `input_required` result
  and the client asks you before it retries the call. The rules are the same.
- `flag` mode is for clients without elicitation. There the client decides on its own whether to send
  `confirm=true`; see [Before you use it](risks.md).

## Read-only mode

Read-only mode limits the server to the tools that change nothing in Keycloak. It is off by default:

| Variable | Default | Meaning |
|---|---|---|
| `MCP_READ_ONLY` | `false` | `true` lists and runs only the tools whose `readOnlyHint` is true, over stdio and HTTP |

- With the variable on, the write tools are missing from the tool list, and a call to one fails as an unknown tool.
  [Tools](tools.md) marks the tools that stay as read-only in the Effect column.
- The `setup-client` [prompt](prompts.md) is hidden too, because it only creates things. The other prompts, the
  resources and the [skills](skills.md) stay. The `safe-changes` and `flow-change` skills still describe changes, but
  the model finds no tool to make them.
- The switch is independent of [client secrets](#client-secrets). With both on, `getClientSecret` stays, because it
  only reads, and `regenerateClientSecret` is gone.
- The switch keeps write tools out of the model's reach; it is not a permission. Give the Keycloak identity the
  server acts as only the roles it needs, such as `view-realm`, `view-users` and `view-clients`; see
  [Before you use it](risks.md).

## Client secrets

`getClientSecret` and `regenerateClientSecret` return a confidential client's live secret. They are off by default:

| Variable | Default | Meaning |
|---|---|---|
| `MCP_CLIENT_SECRETS_ENABLED` | `false` | `true` lists both tools and lets them run, over stdio and HTTP |

- With the variable unset, the tools are missing from the tool list and a call to either fails as an unknown tool.
- Every call needs a [confirmation](#confirmations), the read included.
- `regenerateClientSecret` invalidates the old secret at once, so every app still using it fails to authenticate
  until it gets the new one.
- The server never logs a secret, and it refuses to start with the variable on when
  `quarkus.mcp.server.traffic-logging.enabled=true` or `quarkus.rest-client.logging.scope` is set, because either
  would write the secrets to the log.
- The secret does reach the MCP client and ends up in its conversation history. Turn the variable on only where that
  history may hold credentials, and leave it off on shared HTTP deployments unless every `mcp-admin` user may see
  every client secret of the target Keycloak.

## Rate limit

The HTTP server can cap how many tool calls each user makes, so a client stuck in a loop can't flood Keycloak. It is
off by default.

| Variable | Default | Meaning |
|---|---|---|
| `MCP_RATE_LIMIT_CALLS` | `0` | Tool calls each user may make per period; `0` turns the limit off |
| `MCP_RATE_LIMIT_PERIOD` | `1m` | The period: a number followed by `ms`, `s`, `m`, `h` or `d`, such as `30s` or `1h`; a bare number means seconds |

- Each user, named by the token's `sub`, may make up to `MCP_RATE_LIMIT_CALLS` calls at once, and gets them back
  gradually at `MCP_RATE_LIMIT_CALLS` per period. With `60` and `1m`, a user can make 60 calls in a burst and then
  one call a second.
- A call over the limit fails as a tool error before the server exchanges a token or calls Keycloak:
  `Too many tool calls: the limit is 60 per 60 s for each user. Retry in 1 s. Nothing was changed.` The model reads
  the wait and can retry later. The [audit line](#logs) and `keycloak_mcp_tool_calls_total` show `outcome="limited"`.
- Only tool calls count. Resource reads, prompts and the other MCP requests don't.
- Each replica counts on its own, in memory: behind a load balancer with N replicas, a user can reach N times the
  rate. A restart resets the counts.
- Over stdio the limit doesn't apply. The server still refuses to start when `MCP_RATE_LIMIT_CALLS` is negative or
  `MCP_RATE_LIMIT_PERIOD` is not positive.

## Keycloak documentation

The [doc tools](tools.md#keycloak-documentation), the `keycloak://docs/{path}` [resource](resources.md) and the
`review-upgrade` [prompt](prompts.md) read the Keycloak documentation from GitHub on demand. The server sends GET
requests only, with no credentials, follows no redirects, waits 3 seconds to connect and gives up after 10 seconds. It
caches the connected version for 10 minutes, and the last 4 release indexes and 200 files until restart.

| Variable | Default | Meaning |
|---|---|---|
| `MCP_DOCS_ENABLED` | `true` | `false` removes the doc tools, the docs resource template and `review-upgrade`, and stops every call to GitHub; `getServerVersion` then has no `docsTag` |
| `MCP_DOCS_API_URL` | `https://api.github.com/repos/keycloak/keycloak` | GitHub API URL of the repository, for the release tags and the index of `docs/` |
| `MCP_DOCS_RAW_URL` | `https://raw.githubusercontent.com/keycloak/keycloak` | Raw file URL of the repository, for the files |
| `MCP_DOCS_DIR` | unset | A directory with one folder per release tag, `<dir>/26.8.2/docs/...`, read before the network. A version whose tag has no folder goes to GitHub, or, when GitHub cannot be reached, to the newest tag of its minor in the directory (`exactMatch` is then `false`). Folder names that are not `major.minor.patch` are ignored, and a new folder needs a restart. Startup fails when it is not a readable directory |
| `MCP_DOCS_NETWORK` | `true` | `false` serves `MCP_DOCS_DIR` only: no docs request leaves the server and the startup check is skipped. Startup fails when it is `false` and `MCP_DOCS_DIR` is unset |
| `MCP_DOCS_TLS_CONFIGURATION` | unset | Name of a Quarkus TLS registry configuration whose trust store the docs client uses; unset uses the JDK's trust store |
| `MCP_DOCS_PROXY` | unset | `host:port` of an HTTP proxy for the docs client |
| `MCP_DOCS_NO_PROXY` | unset | Comma-separated host names, or `.suffix` entries, the docs client reaches without the proxy |

- **Rate limit.** Without a token, GitHub allows 60 API requests an hour per IP address. One question costs at most
  one tag list and one index request per release, both cached; files come from `raw.githubusercontent.com`, which
  doesn't count against that limit. When the limit is reached, the tools fail with "GitHub API rate limit, resets
  at" and the time.
- **Mirror.** A GitHub Enterprise mirror of `keycloak/keycloak` serves both URL forms, for example
  `https://git.example.com/api/v3/repos/keycloak/keycloak` and `https://git.example.com/raw/keycloak/keycloak`.
- **Trust.** The TLS, trust and proxy settings apply to the docs client only, never to Keycloak or the issuer realm.
  Public GitHub needs no setting. For a mirror with an internal CA, define a TLS configuration that holds the CA and
  name it. A PEM trust store replaces the system CAs instead of adding to them, so this configuration trusts only the
  CAs it lists. A name the registry doesn't know stops the server at startup.

  ```bash
  QUARKUS_TLS__MIRROR__TRUST_STORE_PEM_CERTS=/etc/keycloak-mcp/mirror-ca.pem
  MCP_DOCS_TLS_CONFIGURATION=mirror
  ```

- **Proxy.** The docs client ignores `HTTPS_PROXY` and `NO_PROXY`; set `MCP_DOCS_PROXY` and `MCP_DOCS_NO_PROXY`
  instead. HTTPS goes through `CONNECT`; proxy authentication is not supported.
- **Telemetry.** Each request is timed as `keycloak.mcp.docs.requests`, tagged with `host`, `kind` (`tags`, `tree`,
  `file`) and `status`, and traced as a client span `GET docs <kind>`. Doc paths and tags never become tags or span
  names, and no trace context is sent to GitHub. `status` is the HTTP status code of the answer, or one of `timeout`,
  `unreachable`, `reset` (the connection closed or was reset before an answer), `tls`, `too_large`, `down` (see below) or
  `error`. The span's `error.type` holds the same value. A `timeout`, `unreachable`, `reset` or `tls` failure ends with
  a hint to set `MCP_DOCS_ENABLED=false`, to set `MCP_DOCS_DIR`, or to point `MCP_DOCS_API_URL` and `MCP_DOCS_RAW_URL`
  at a mirror.
- **Unreachable host.** After a `timeout`, `unreachable`, `reset` or `tls` failure the client stops calling that host
  for 60 seconds: each call fails at once with the same message plus `(not retried until <time>)`, makes no request and
  is recorded as `down`. A GitHub API rate limit holds the host until the reset time GitHub sends. Other failures, such
  as a `404`, hold nothing. The API and raw hosts are held separately. A `reset` is retried once after 200 ms, and
  only the second one holds the host; both attempts appear in the metric and the trace.
- **Startup check.** With docs on, the server asks the tag API for the tags of release `0.0.` once at startup, in the
  background, and does not wait for the answer. It is one request of GitHub's 60 per hour without a token. If it fails,
  the server logs one warning with the error and its hint, and the host is held down as above, so the first docs call
  fails at once.

### Air-gapped networks

Where the server cannot reach GitHub, pick one of three options:

| Option | Setting | You get |
|---|---|---|
| Turn the docs off | `MCP_DOCS_ENABLED=false` | No doc tools, resource or prompt, and no docs call |
| A mirror | `MCP_DOCS_API_URL` and `MCP_DOCS_RAW_URL` | The full docs, if you run a GitHub-compatible mirror |
| A docs directory | `MCP_DOCS_DIR`, and `MCP_DOCS_NETWORK=false` | The docs of the releases you copied, with no network |

With `MCP_DOCS_DIR`, the server reads `<dir>/<tag>/docs/...` before the network. Without `MCP_DOCS_NETWORK=false`, a
version whose tag is not in the directory goes to GitHub, and when GitHub cannot be reached the newest tag of the same
minor in the directory answers, with `exactMatch` `false`. With `MCP_DOCS_NETWORK=false` no docs request leaves the
server, and the startup check is skipped. The server lists the tag folders once at startup, so a new folder needs a
restart. It reads regular files below `<dir>/<tag>/docs` only and refuses any path, or symbolic link, that leaves that
folder.

For the [chart](https://github.com/strengthened/keycloak-mcp/tree/main/charts/keycloak-mcp#readme), the project
publishes an image with the docs of recent Keycloak releases, `ghcr.io/strengthened/keycloak-mcp-docs`. A monthly
workflow builds it from the latest patch of each of the newest three Keycloak minors, for `linux/amd64` and
`linux/arm64`. It carries a tag with the newest minor (`26.8`) and an immutable tag with the newest release and the build
date (`26.8.2-20261214`). The image is best-effort: the project makes no promise about which versions it holds or when
it is rebuilt. Copy it into your own registry from a machine that reaches both registries, which keeps both platforms:

```bash
docker buildx imagetools create -t registry.example.com/keycloak-docs:26.8 ghcr.io/strengthened/keycloak-mcp-docs:26.8
```

Then set `docs.dir.image.reference=registry.example.com/keycloak-docs:26.8` and `docs.network=false` in the chart.
With the network off, a Keycloak patch release newer than the image gets the newest patch of its minor in the image,
with `exactMatch` `false`.

For a Keycloak version the image does not hold, build the directory yourself on a machine with access to GitHub. Copy
the `docs` folder of each release you need, here 26.8.2, into a folder named after the tag:

```bash
git clone --depth 1 --branch 26.8.2 --filter=blob:none --sparse https://github.com/keycloak/keycloak.git kc
git -C kc sparse-checkout set docs
mkdir -p docs-dir/26.8.2 && cp -R kc/docs docs-dir/26.8.2/
```

Repeat with other tags into `docs-dir/<tag>`, then copy `docs-dir` to the server (about 44 MB for one release), or
bake it into an image for the [chart](https://github.com/strengthened/keycloak-mcp/tree/main/charts/keycloak-mcp#readme)'s
`docs.dir.image.reference`:

```dockerfile
FROM scratch
COPY docs-dir/ /
```

Then set `MCP_DOCS_DIR=/path/to/docs-dir` and `MCP_DOCS_NETWORK=false`. Folder names that are not
`major.minor.patch` are ignored. Startup fails when `MCP_DOCS_DIR` is not a readable directory, and when
`MCP_DOCS_NETWORK=false` has no directory.
