# keycloak-mcp Helm chart

Deploys the keycloak-mcp [shared HTTP server](https://github.com/strengthened/keycloak-mcp/blob/main/docs/connect.md#shared-http-server)
on Kubernetes: one server for many users, each of whom signs in through the browser, while the server calls the
Keycloak Admin API as that user. Read
[Before you use it](https://github.com/strengthened/keycloak-mcp/blob/main/docs/risks.md) first.

The chart has its own version. Its `appVersion` names the server release whose image it deploys, by default
`ghcr.io/strengthened/keycloak-mcp:<appVersion>-native`. It needs server 0.3.0 or later, the first release with the
health endpoints its probes call. The values `metrics.monitor`, `tracing.*` and `logs.format` need server 0.4.0 or
later: older servers serve no `/q/metrics`, send no traces and write text logs. The `docs.*` values need server 0.5.0
or later, the first release with the doc tools, the `rateLimit.*` values need server 0.6.0 or later, the first
release with the rate limit, and the `keycloakCaBundle.*` values need server 1.0.0 or later, the first release with
`KEYCLOAK_CA_FILE`. It was tested with Helm 4.

## Install

The issuer realm needs the clients, scope and role listed in
[Issuer realm](https://github.com/strengthened/keycloak-mcp/blob/main/docs/connect.md#issuer-realm). Put the secret of
the exchange client `keycloak-mcp-server` in a Secret, then install:

```bash
kubectl create namespace keycloak-mcp
kubectl create secret generic keycloak-mcp-exchange -n keycloak-mcp \
  --from-literal=client-secret='<secret of keycloak-mcp-server>'
helm install keycloak-mcp oci://ghcr.io/strengthened/charts/keycloak-mcp --version <chart version> \
  -n keycloak-mcp \
  --set keycloakUrl=https://keycloak.example.com \
  --set publicUrl=https://mcp.example.com/mcp \
  --set exchangeClientSecret.existingSecret=keycloak-mcp-exchange
```

The chart and the images it deploys carry signed build provenance attestations. To check the chart with the
[GitHub CLI](https://cli.github.com/) before you install it:

```bash
gh attestation verify oci://ghcr.io/strengthened/charts/keycloak-mcp:<chart version> --repo strengthened/keycloak-mcp
```

The pod turns ready once it reaches the issuer realm. The install notes print the in-cluster URL, the redirect URIs the
`keycloak-mcp` client needs, the `claude mcp add` command for the public URL, and a link to the setup of
[other MCP clients](https://github.com/strengthened/keycloak-mcp/blob/main/docs/clients.md).
`helm show values oci://ghcr.io/strengthened/charts/keycloak-mcp` lists every value with its comment.

## Required values

| Value | Meaning |
|---|---|
| `keycloakUrl` | Keycloak base URL as the server reaches it (`KEYCLOAK_URL`) |
| `exchangeClientSecret.existingSecret` or `exchangeClientSecret.value` | The exchange client's secret; exactly one of the two |
| `publicUrl` | The MCP endpoint as clients reach it (`MCP_PUBLIC_URL`); the install notes warn when it is empty |

`oidc.url`, `oidc.audience`, `oidc.clientId`, `oidc.role` and `oidc.scope` set the `MCP_OIDC_*` variables of
[HTTP authentication](https://github.com/strengthened/keycloak-mcp/blob/main/docs/configuration.md#http-authentication);
when empty, the server defaults apply. `corsOrigins`, `confirmMode` and `clientSecretsEnabled` set
`MCP_CORS_ORIGINS`, `MCP_CONFIRM_MODE` and `MCP_CLIENT_SECRETS_ENABLED`. `readOnly: true` sets `MCP_READ_ONLY`, which
needs server 1.2.0 or later: the server then lists only its read-only tools. `rateLimit.calls` and `rateLimit.period`
set `MCP_RATE_LIMIT_CALLS` and `MCP_RATE_LIMIT_PERIOD`, a limit on tool calls per user that each replica counts on its
own.
`docs.enabled`, `docs.apiUrl`,
`docs.rawUrl`, `docs.proxy` and `docs.noProxy` set the `MCP_DOCS_*` variables of the
[doc tools](https://github.com/strengthened/keycloak-mcp/blob/main/docs/configuration.md); `docs.enabled=false` turns
them off and stops every call to GitHub. The chart has no value for a docs mirror's CA, so such a CA must already be in
the image.

For a cluster without access to GitHub, `docs.dir.existingClaim` (a PersistentVolumeClaim in the release namespace) or
`docs.dir.image.reference` (an OCI image or artifact, mounted as an
[image volume](https://kubernetes.io/docs/tasks/configure-pod-container/image-volumes/)) mounts a docs directory
read-only at `/var/lib/keycloak-mcp/docs` and sets `MCP_DOCS_DIR`; the directory holds one folder per release tag,
`<tag>/docs/...`, as described in
[the server documentation](https://github.com/strengthened/keycloak-mcp/blob/main/docs/configuration.md#keycloak-documentation).
`docs.dir.subPath` mounts a folder of the claim or the image. `docs.network=false` sets `MCP_DOCS_NETWORK=false`, so the
server reads the directory only and sends no docs request. Both options need server 1.4.0 or later. Set at most one
source, and one of them when `docs.network` is false. An image volume needs Kubernetes 1.33 or later: it is stable and
on by default since 1.36, and needs the `ImageVolume` feature gate on 1.33 to 1.35. The chart cannot see the gate, so
a cluster that has it off fails at pod creation, not at render time. The project publishes an image with the docs of
recent Keycloak releases, `ghcr.io/strengthened/keycloak-mcp-docs:<minor>`, for you to copy into your own registry; see
[Air-gapped networks](https://github.com/strengthened/keycloak-mcp/blob/main/docs/configuration.md#air-gapped-networks).

For a Keycloak whose certificate comes from a private CA, `keycloakCaBundle.configMap` or `keycloakCaBundle.secret`
names a ConfigMap or Secret in the release namespace and `keycloakCaBundle.key` (default `ca.crt`) its key with the CA
certificates in PEM; the chart mounts that key read-only and sets `KEYCLOAK_CA_FILE`. The
bundle replaces the system CAs for the Keycloak connections, so it must hold every CA they need. `extraEnv` and
`extraEnvFrom` add anything else. Rendering fails when `keycloakUrl` is empty, when neither or both secret options are
set, or when `keycloakCaBundle` names both a ConfigMap and a Secret.

## The exchange client secret

- `exchangeClientSecret.existingSecret` names a Secret in the release namespace; `exchangeClientSecret.key` (default
  `client-secret`) is its key. Create it with an operator such as External Secrets or Sealed Secrets, or by hand, so
  that the value never passes through Helm.
- `exchangeClientSecret.value` makes the chart create the Secret. Use it only for trials: Helm stores the value in its
  release Secret, `helm get values` shows it to anyone who can read Secrets in the namespace, and the value often ends
  up in values files and shell history.

The server reads the secret at startup. After changing it, restart the pods with
`kubectl rollout restart deployment/<release>-keycloak-mcp -n <namespace>`.

## Exposure

The Service exposes port `http` (8080) only. Route to it in one of these ways:

- `ingress.enabled=true` with `ingress.hosts` (and `ingress.tls`, `ingress.className`, `ingress.annotations`);
- `httpRoute.enabled=true` with `httpRoute.parentRefs` naming a Gateway, and `httpRoute.hostnames`; it renders a
  `gateway.networking.k8s.io/v1` HTTPRoute;
- your own proxy or route to the Service.

Clients need https, and the URL they use must equal `publicUrl`. The management port 9000 serves
`/q/health/live`, `/q/health/ready` and `/q/health/started` for the kubelet's probes, and `/q/metrics` for Prometheus,
all without a token. The main Service, the Ingress and the HTTPRoute never reach it.

## Metrics

The server always serves Prometheus metrics at `/q/metrics` on port 9000. `metrics.monitor.enabled=true` adds a
Prometheus Operator monitor (the cluster needs the operator's CRDs):

- `metrics.monitor.kind: podMonitor` (the default) renders a `PodMonitor` that scrapes the pods directly; no Service
  points at port 9000.
- `metrics.monitor.kind: serviceMonitor` renders a headless Service `<release>-keycloak-mcp-metrics`, labelled
  `app.kubernetes.io/component: metrics`, and a `ServiceMonitor` that selects it, for Prometheus setups that select
  ServiceMonitors only. Being headless, it gives port 9000 a DNS name but no load-balanced virtual IP.

`metrics.monitor.interval`, `metrics.monitor.scrapeTimeout` and `metrics.monitor.labels` (for example the labels your
Prometheus instance's monitor selector matches) apply to either kind. Both kinds scrape each pod's IP, so with
`networkPolicy.enabled=true` also list the Prometheus namespace in `networkPolicy.metricsFrom`.

`networkPolicy.enabled=true` limits port `http` to the peers in `networkPolicy.ingressFrom` (every source when empty)
and port 9000 to the peers in `networkPolicy.metricsFrom` (none when empty); the kubelet's probes still pass, since
NetworkPolicy always allows traffic from the pod's node. With `networkPolicy.egress` set it also limits egress; the
rules must then allow DNS and Keycloak, and port 443 to `api.github.com` and `raw.githubusercontent.com` (or the
docs mirror or proxy) unless `docs.enabled` is false.

## Logs and traces

`logs.format` sets `MCP_LOG_FORMAT`: `json` (the chart's default, for a log store) or `text`. Each tool call writes one
audit line; see [Observability](https://github.com/strengthened/keycloak-mcp/blob/main/docs/configuration.md#observability).

Traces stay off until `tracing.otlpEndpoint` names an OTLP collector; the chart then sets `QUARKUS_OTEL_SDK_DISABLED=false`
and `QUARKUS_OTEL_EXPORTER_OTLP_ENDPOINT`. A backend that needs an API key reads it from an existing Secret:
`tracing.headersSecret.name` and `tracing.headersSecret.key` map it to `QUARKUS_OTEL_EXPORTER_OTLP_HEADERS` (for
example `authorization=Bearer <key>`), so the value never passes through Helm. Use an `https` endpoint unless the
collector runs in the cluster. Other OpenTelemetry settings, such as a sampler, go in `extraEnv`.

## Pod settings

The pod meets the Pod Security "restricted" profile: user and group 65532, `runAsNonRoot`, the `RuntimeDefault`
seccomp profile, no privilege escalation, all capabilities dropped, a read-only root filesystem with an `emptyDir`
at `/tmp`, and no ServiceAccount token. `podSecurityContext` and `securityContext` hold these settings.
`values.schema.json` rejects overrides that break the profile: user 0, `runAsNonRoot: false`, an `Unconfined`
seccomp profile, `privileged`, privilege escalation, added capabilities other than `NET_BIND_SERVICE`, a `drop`
list without `ALL`, or a removed context. `podLabels` must not set the chart's own labels.

The default resources come from a run of the native image: about 12 MiB of memory idle and 68 MiB during 130 tool
calls; the request is 96Mi and the limit 256Mi. The JVM image (`image.tag=<appVersion>`) needs more memory.

## Several replicas

The server keeps MCP sessions in memory, so every request of a session must reach the pod that created it, or the
client loses its session. With `replicaCount` above 1 or `autoscaling.enabled=true`:

- Clients that reach the Service directly stay on one pod with `service.sessionAffinity=ClientIP`.
- Ingress controllers and Gateways usually send requests straight to the pods, so the Service's affinity has no effect
  behind them. Configure session affinity in the proxy, for example a cookie, and check that your MCP clients keep it.

If you can't pin sessions, keep one replica. `podDisruptionBudget.enabled=true` keeps `minAvailable` pods during
voluntary evictions; with one replica it blocks node drains.

## Upgrades

`helm upgrade` with a newer chart version deploys the image of its `appVersion` unless `image.tag` or `image.digest`
is set. Pin `image.digest` to deploy an exact image. The pod selector uses only the `app.kubernetes.io/name` and
`app.kubernetes.io/instance` labels, so upgrades don't need to recreate the Deployment.
