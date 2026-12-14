# Connect a client

This page sets up the server for a Keycloak you run, here `https://keycloak.example.com`, and connects an MCP client
to it. The examples use Claude Code; [MCP clients](clients.md) shows the same setups for Codex, Gemini CLI, opencode,
pi, GitHub Copilot, Cursor, Cline and Goose. To try the server against the local compose Keycloak instead, see
[Development](development.md#local-keycloak).

Pick one of two setups:

| Setup | Where the server runs | Who signs in to Keycloak |
|---|---|---|
| [stdio](#stdio) | On your machine; the MCP client starts it for each session | Only the server, with its [admin identity](#admin-identity) |
| [Shared HTTP server](#shared-http-server) | Once, for example at `https://mcp.example.com/mcp` | Each user through the browser; the server calls Keycloak as that user |

```mermaid
flowchart LR
    subgraph stdio
        CC1["MCP client"] -- "stdin and stdout" --> S1["keycloak-mcp<br/>one per session"]
    end
    subgraph http["Shared HTTP server"]
        U1["MCP client<br/>user A"] -- "HTTPS + user A's token" --> S2["keycloak-mcp<br/>one for everyone"]
        U2["MCP client<br/>user B"] -- "HTTPS + user B's token" --> S2
    end
    S1 -- "as the admin identity" --> KC[("Keycloak<br/>Admin REST API")]
    S2 -- "as user A or user B" --> KC
```

With stdio the tools act with the permissions of the admin identity, whoever asks. With the shared HTTP server each
user acts with their own Keycloak admin roles. Read [Before you use it](risks.md) first.

## Get the server

Each release on the [releases page](https://github.com/strengthened/keycloak-mcp/releases) publishes two container
images and, for running without Docker, the JVM application and native binaries.

### Container images

Both images are built for `linux/amd64` and `linux/arm64`; Docker pulls the one for your CPU. `<version>` is a
release, for example `0.2.0`:

| Image | Contents |
|---|---|
| `ghcr.io/strengthened/keycloak-mcp:<version>` | The server on a Java runtime reduced to the modules it uses |
| `ghcr.io/strengthened/keycloak-mcp:<version>-native` | The native build: same server and settings, starts in a few hundredths of a second |
| `ghcr.io/strengthened/keycloak-mcp:latest` | The native image of the latest release, not of pre-releases |

Both images:

- contain no shell and no package manager, so `docker exec` into them has nothing to run;
- run as the non-root user 65532;
- write nothing to their filesystem, so they run with `docker run --read-only`.

Both run the HTTP transport on port 8080 by default. To switch to stdio, pass `-e QUARKUS_PROFILE=stdio` to
`docker run` for the Java image, or add `-Dquarkus.profile=stdio` after the image name for the native one: arguments
after the image name go to the native server, while the Java image passes them to the application, not to Java.

Each image carries a signed build provenance attestation, which shows that the release workflow of this repository
built it from the release tag. Check it with the [GitHub CLI](https://cli.github.com/):

```bash
gh attestation verify oci://ghcr.io/strengthened/keycloak-mcp:<version>-native --repo strengthened/keycloak-mcp
```

Each per-CPU image also carries a signed CycloneDX SBOM that lists its operating system packages and Java libraries.
The native image keeps the SBOM of its binary in `/work/application.cdx.json`, so scanners such as Trivy find the
libraries compiled into it. To verify the SBOM attestation and print the SBOM, pass the digest of the image for your
CPU, which `docker buildx imagetools inspect` lists:

```bash
gh attestation verify oci://ghcr.io/strengthened/keycloak-mcp@<digest> --repo strengthened/keycloak-mcp \
  --predicate-type https://cyclonedx.org/bom --format json --jq '.[].verificationResult.statement.predicate'
```

### Without Docker

The release assets are:

| Asset | Runs on |
|---|---|
| `keycloak-mcp-<version>.zip` | Any OS with Java 25 |
| `keycloak-mcp-<version>-linux-amd64` | Linux on x86-64 |
| `keycloak-mcp-<version>-linux-arm64` | Linux on ARM64 |
| `*.cdx.json` | The CycloneDX SBOM of each file above, with the same name |
| `SHA256SUMS` | The SHA-256 checksums of the files above |
| `keycloak-mcp-<version>.sigstore.json` | The Sigstore bundle of the build provenance of the files above |

Check the files you downloaded against `SHA256SUMS`, in the directory that holds them:

```bash
sha256sum -c --ignore-missing SHA256SUMS
```

Each asset also carries a signed build provenance attestation, which shows that the release workflow of this
repository built it from the release tag:

```bash
gh attestation verify keycloak-mcp-<version>-linux-amd64 --repo strengthened/keycloak-mcp
```

The same attestation is a release asset, `keycloak-mcp-<version>.sigstore.json`. To check against that file instead
of fetching the attestation from GitHub, add `--bundle`:

```bash
gh attestation verify keycloak-mcp-<version>-linux-amd64 --repo strengthened/keycloak-mcp \
  --bundle keycloak-mcp-<version>.sigstore.json
```

The zip holds the directory `quarkus-app`; run the server with `java -jar quarkus-app/quarkus-run.jar`. The binary
needs the execute bit (`chmod +x keycloak-mcp-<version>-linux-amd64`). Both take the same variables as the images and
run HTTP by default; for stdio, put `-Dquarkus.profile=stdio` before `-jar` for the zip, or after the binary.

To build the server from source instead, see [Development](development.md).

## Admin identity

Over stdio the server calls the Keycloak Admin REST API with its own identity. The shared HTTP server has none: it
acts as the signed-in user (see [Issuer realm](#issuer-realm)). A service account fits best: it has no password
and no sign-in of its own, and you can rotate its secret. Create it in the `master` realm of
`https://keycloak.example.com/admin`:

1. Under Clients, create an OpenID Connect client, for example `keycloak-mcp-admin`. Turn on Client authentication
   and Service account roles, and turn off Standard flow and Direct access grants.
2. On its Client scopes tab, add the client scope `kc-admin-api` as a Default scope. Since Keycloak 26.8 the Admin
   REST API accepts only tokens with that scope; Keycloak gives it to `admin-cli` but not to new clients, so without
   it every tool call fails with `Keycloak returned 401 Unauthorized`.
3. On its Service account roles tab, assign the roles the tools you use need. The realm role `admin` lets every tool
   work, `createRealm` and `deleteRealm` included. To limit the server to some realms, assign roles of the
   `<realm>-realm` clients of `master` instead, such as `view-users` or `manage-clients` of `acme-realm`. A tool that
   needs a role the account lacks fails with Keycloak's error and changes nothing.
4. Copy the secret from its Credentials tab.

The server then needs these variables; [Configuration](configuration.md#target-keycloak) lists them all:

```bash
KEYCLOAK_URL=https://keycloak.example.com
KEYCLOAK_GRANT_TYPE=CLIENT_CREDENTIALS
KEYCLOAK_CLIENT_ID=keycloak-mcp-admin
KEYCLOAK_CLIENT_SECRET=<secret>
```

The default `PASSWORD` grant signs in as an admin user through `admin-cli` instead; see
[Grant types](configuration.md#grant-types).

## stdio

The MCP client starts the image for each session and talks to it over stdin and stdout. Nothing listens on a port,
and no issuer realm is needed. With Claude Code:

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

`docker run -e NAME` without a value passes the variable from the environment the client gives the command, so the
secret is not part of the `docker` arguments. Claude Code stores the `-e` values in its configuration in plain text;
add `--scope user` to make the server available in every project. For other clients, see [MCP clients](clients.md).

## Shared HTTP server

One server serves many users. Each user signs in through the browser, and the server accepts only tokens that carry
a role you choose. For every request it exchanges the user's token at the issuer realm for one the Admin REST API
accepts (standard token exchange), so Keycloak sees the user and checks the user's own admin roles.

```mermaid
sequenceDiagram
    participant CC as MCP client
    participant MCP as keycloak-mcp
    participant IR as Issuer realm
    participant API as Admin REST API

    CC->>MCP: POST /mcp without a token
    MCP-->>CC: 401 with the OAuth metadata URL
    CC->>IR: Browser sign-in through keycloak-mcp, scope mcp:tools
    IR-->>CC: Token with audience keycloak-mcp-server
    CC->>MCP: POST /mcp with the token
    alt token without mcp-admin
        MCP-->>CC: 403 insufficient_scope
    else token with mcp-admin
        MCP->>IR: Token exchange as keycloak-mcp-server, scope kc-admin-api
        IR-->>MCP: Token for the same user
        MCP->>API: Tool call as the user
        API-->>MCP: Result, or 403 outside the user's admin roles
        MCP-->>CC: MCP response
    end
```

The sections below set up each part: [Issuer realm](#issuer-realm) the clients, scope and role, and
[Sign in](#sign-in) the client side.

### Issuer realm

Users sign in to an issuer realm, by default `master` of the same Keycloak. The exchange works only inside one
Keycloak, so the issuer must be a realm of the Keycloak at `KEYCLOAK_URL`. Add to it:

- the client scope `mcp:tools`;
- the realm role `mcp-admin`, granted to the users who may use the server;
- a confidential client `keycloak-mcp-server` for the exchange: Client authentication and Standard Token Exchange on;
  Standard flow, Direct access grants and Service account roles off; on its Client scopes tab, `kc-admin-api` as an
  Optional scope. Copy the secret from its Credentials tab;
- a public client `keycloak-mcp` with Standard flow on, the redirect URIs `http://localhost/*` and `http://127.0.0.1/*`,
  `mcp:tools` as an optional client scope, and an audience mapper that adds `keycloak-mcp-server` to the access token.
  Keycloak accepts these loopback redirect URIs on any port, so they cover the local callback of every desktop client;
  see [Sign-in callbacks](clients.md#sign-in-callbacks) for the clients that also sign in from a web page.

What each user can do depends on their admin roles in `master`, as for a service account in
[Admin identity](#admin-identity): the realm role `admin` lets every tool work, `createRealm` included, and roles of
the `<realm>-realm` clients, such as `view-users` of `acme-realm`, limit the user to those realms. A tool call outside
the user's roles fails with `Keycloak returned 403 Forbidden` and changes nothing.

To serve one realm only, make it the issuer with `MCP_OIDC_URL=https://keycloak.example.com/realms/<realm>` and add
the objects above to it. Its users then need roles of its `realm-management` client, and the server can manage only
that realm.

Keycloak's admin events record each change made through the server with the user's id (`authDetails.userId`), the
internal id of `keycloak-mcp-server` (`authDetails.clientId`) and the IP address of the server, not the user's.

The names are defaults. [HTTP authentication](configuration.md#http-authentication) shows how to change them and how
the server answers a token without the role.

### Run the server

Run the image behind a reverse proxy that terminates TLS for `https://mcp.example.com` and forwards to port 8080:

```bash
export MCP_OIDC_CLIENT_SECRET=<secret of keycloak-mcp-server>
docker run -d --name keycloak-mcp --read-only -p 127.0.0.1:8080:8080 \
  -e KEYCLOAK_URL=https://keycloak.example.com \
  -e MCP_OIDC_CLIENT_SECRET \
  -e MCP_PUBLIC_URL=https://mcp.example.com/mcp \
  ghcr.io/strengthened/keycloak-mcp:<version>-native
```

The HTTP server needs no admin identity, so the `KEYCLOAK_GRANT_TYPE`, `KEYCLOAK_USERNAME`, `KEYCLOAK_PASSWORD` and
`KEYCLOAK_CLIENT_*` variables do not apply to it.

`MCP_PUBLIC_URL` is the URL clients use; the server reports it in its [OAuth metadata](configuration.md#oauth-sign-in),
and clients such as Claude Code check that it matches the URL they connected to.

From 0.3.0 the server also listens on port 9000, the management port, with the health endpoints `/q/health/live`,
`/q/health/ready` and `/q/health/started`, and from the next release with Prometheus metrics at `/q/metrics`. They
answer without a token, so keep port 9000 away from the proxy and publish it only where a health checker or your
Prometheus needs it. Readiness is down while the issuer realm is unreachable. See [Health](configuration.md#health)
and [Observability](configuration.md#observability): traces stay off until you set an OTLP endpoint, and
`MCP_LOG_FORMAT=json` suits a log store.

### On Kubernetes

The Helm chart `oci://ghcr.io/strengthened/charts/keycloak-mcp` runs the same server with the Pod Security
"restricted" profile and probes on port 9000. With the exchange client's secret in the Secret `keycloak-mcp-exchange`:

```bash
helm install keycloak-mcp oci://ghcr.io/strengthened/charts/keycloak-mcp --version <chart version> \
  -n keycloak-mcp \
  --set keycloakUrl=https://keycloak.example.com \
  --set publicUrl=https://mcp.example.com/mcp \
  --set exchangeClientSecret.existingSecret=keycloak-mcp-exchange
```

The server also reads the Keycloak documentation from `api.github.com` and `raw.githubusercontent.com` on port 443.
Where egress is limited, allow those hosts, set a mirror or a proxy with the chart's `docs.*` values, serve the docs
from a directory with `docs.dir.*` and `docs.network=false`, or turn the docs off with `--set docs.enabled=false`; see
[Keycloak documentation](configuration.md#keycloak-documentation).

The [chart README](../charts/keycloak-mcp/README.md) covers the secret options, Ingress and Gateway API routes,
metrics monitors and traces, several replicas and upgrades;
`helm show readme oci://ghcr.io/strengthened/charts/keycloak-mcp` prints it.

### Sign in

Each user adds the server to their client with the public client `keycloak-mcp` of the issuer realm;
[MCP clients](clients.md) shows how for each client. With Claude Code:

```bash
claude mcp add --transport http --client-id keycloak-mcp --callback-port 33418 \
  keycloak https://mcp.example.com/mcp
```

Then they sign in with `/mcp` inside a session, or from the shell:

```bash
claude mcp login keycloak
```

The browser opens the Keycloak login page of the issuer realm. The client stores the token and refreshes it. A user
without the `mcp-admin` role signs in but gets "needs additional permissions". A user with `mcp-admin` but no admin
roles gets `Keycloak returned 403 Forbidden` from each tool.

### Without a browser

CI, scripts and non-interactive runs such as `claude -p` have no browser sign-in. For those,
[`docker/mcp-token.sh`](../docker/mcp-token.sh) gets a fresh token with the password grant; it needs `curl`.
[A token without a browser](clients.md#a-token-without-a-browser) shows how each client sends it. Claude Code runs
the script as a `headersHelper`, on every connection and after a `401`.

The password grant needs Direct access grants on the `keycloak-mcp` client, and the machine holds a user's password.
Use a dedicated user with the `mcp-admin` role and only the admin roles the job needs, and turn the grant on only if
you need this setup.

```bash
claude mcp add-json keycloak \
  '{"type":"http","url":"https://mcp.example.com/mcp","headersHelper":"/path/to/mcp-token.sh"}'
```

Set these variables in the environment the client runs in, for example as CI secrets:

```bash
MCP_ISSUER_URL=https://keycloak.example.com/realms/master
MCP_USER=<user>
MCP_PASS=<password>
```

## Private CA

When Keycloak's certificate comes from a private CA, give the server that CA's certificates in a PEM file and name it
with `KEYCLOAK_CA_FILE`. The file replaces the JDK's trust store for the Keycloak connections, so it must hold every
CA they need; see [Private CA](configuration.md#private-ca).

Over stdio, mount the file read-only into the container. Here the CA is in `/etc/pki/corp-ca.pem` on the host, with
Claude Code:

```bash
claude mcp add keycloak \
  -e KEYCLOAK_URL=https://keycloak.example.com \
  -e KEYCLOAK_GRANT_TYPE=CLIENT_CREDENTIALS \
  -e KEYCLOAK_CLIENT_ID=keycloak-mcp-admin \
  -e KEYCLOAK_CLIENT_SECRET=<secret> \
  -- docker run -i --rm --read-only \
  -v /etc/pki/corp-ca.pem:/etc/keycloak-mcp/ca.crt:ro \
  -e KEYCLOAK_CA_FILE=/etc/keycloak-mcp/ca.crt \
  -e KEYCLOAK_URL -e KEYCLOAK_GRANT_TYPE -e KEYCLOAK_CLIENT_ID -e KEYCLOAK_CLIENT_SECRET \
  ghcr.io/strengthened/keycloak-mcp:<version>-native -Dquarkus.profile=stdio
```

The shared HTTP server takes the same `-v` and `-e KEYCLOAK_CA_FILE` arguments. On Kubernetes, put the CA in a
ConfigMap and name it in the chart's `keycloakCaBundle` value; the chart mounts it read-only and sets the variable:

```bash
kubectl create configmap keycloak-ca -n keycloak-mcp --from-file=ca.crt=/etc/pki/corp-ca.pem
helm upgrade keycloak-mcp oci://ghcr.io/strengthened/charts/keycloak-mcp --version <chart version> \
  -n keycloak-mcp --reuse-values \
  --set keycloakCaBundle.configMap=keycloak-ca
```

`keycloakCaBundle.secret` takes a Secret instead, and `keycloakCaBundle.key` names a key other than `ca.crt`.

## Check the connection

Check that the client lists the server and its tools: in Claude Code, run `claude mcp list`, or `/mcp` inside a
session. Then ask, for example, "Which realms exist?"
