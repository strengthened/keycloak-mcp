# Changelog

All notable changes to the keycloak-mcp Helm chart are listed here. The chart is versioned on its own; its
`appVersion` names the server release it deploys, whose changes are in the
[server changelog](https://github.com/strengthened/keycloak-mcp/blob/main/CHANGELOG.md). The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.5.0] - 2026-12-24

### Changed

- `appVersion` is `1.5.0`.

## [1.4.0] - 2026-12-14

### Added

- `docs.dir.existingClaim` and `docs.dir.image.reference` mount a docs directory read-only at
  `/var/lib/keycloak-mcp/docs` from a PersistentVolumeClaim or an image volume, and set `MCP_DOCS_DIR`.
  `docs.dir.subPath` and `docs.dir.image.pullPolicy` adjust the mount. Rendering fails when both sources are set,
  and for an image volume on Kubernetes below 1.33. They need server 1.4.0 or later.
- `docs.network` sets `MCP_DOCS_NETWORK=false` when it is false, so the server serves the docs directory only. Rendering
  fails when it is false with docs on and no docs source.
- The README and the values comment name `ghcr.io/strengthened/keycloak-mcp-docs:<minor>`, an image the project
  publishes with the docs of recent Keycloak releases, as a source for `docs.dir.image.reference`.

### Fixed

- The pod mounts an `emptyDir` at `/tmp`, so the JVM image (`image.tag=<appVersion>`) starts under the read-only root
  filesystem. Before, it crashed because Vert.x could not create `/tmp/vertx-cache`. The native image is unaffected.

### Changed

- `appVersion` is `1.4.0`.

## [1.3.0] - 2026-12-13

### Added

- `icon` in `Chart.yaml` points to the project icon, which Helm repositories such as Artifact Hub show.

### Changed

- The install notes name the redirect URIs `http://localhost/*` and `http://127.0.0.1/*` that the `keycloak-mcp`
  client needs, and link the setup of MCP clients other than Claude Code.
- `appVersion` is `1.3.0`.

## [1.2.0] - 2026-12-13

### Added

- `readOnly` sets `MCP_READ_ONLY`, so the server lists only its read-only tools. It needs server 1.2.0 or later.

### Changed

- `appVersion` is `1.2.0`.

## [1.1.0] - 2026-12-13

### Added

- The chart carries a signed build provenance attestation in GHCR and on its GitHub release, checked with
  `gh attestation verify`.

### Changed

- `appVersion` is `1.1.0`.

## [1.0.0] - 2026-12-12

### Added

- `keycloakCaBundle.configMap` or `keycloakCaBundle.secret`, with `keycloakCaBundle.key` (default `ca.crt`), mount a
  CA bundle read-only and set `KEYCLOAK_CA_FILE`, for a Keycloak whose certificate comes from a private CA. The bundle
  replaces the system CAs for the Keycloak connections. Setting both fails the render. They need a server with
  `KEYCLOAK_CA_FILE`.

### Changed

- `appVersion` is `1.0.0`. From this release the chart follows
  [Semantic Versioning](https://github.com/strengthened/keycloak-mcp/blob/main/docs/versioning.md): value names,
  types and defaults, and the names of the resources it creates, change in a breaking way only in a major version.
  `keycloakCaBundle.*` needs server 1.0.0 or later.

## [0.4.0] - 2026-12-08

### Added

- `rateLimit.calls` and `rateLimit.period` set `MCP_RATE_LIMIT_CALLS` and `MCP_RATE_LIMIT_PERIOD`, a limit on tool
  calls per user; each renders only when set. The count lives in each replica, so with `replicaCount` N a user can
  reach N times the rate. They need a server with the rate limit.

## [0.3.0] - 2026-12-02

### Added

- `docs.enabled`, `docs.apiUrl`, `docs.rawUrl`, `docs.proxy` and `docs.noProxy` set `MCP_DOCS_ENABLED`,
  `MCP_DOCS_API_URL`, `MCP_DOCS_RAW_URL`, `MCP_DOCS_PROXY` and `MCP_DOCS_NO_PROXY` for the doc tools; each renders
  only when set, and `MCP_DOCS_ENABLED` only when `docs.enabled` is false. They need a server with the doc tools.
- With `networkPolicy.egress` set, the rules must also allow port 443 to `api.github.com` and
  `raw.githubusercontent.com`, the docs mirror or the proxy, unless `docs.enabled` is false.

## [0.2.0] - 2026-11-30

### Added

- `metrics.monitor` renders a Prometheus Operator `PodMonitor` (the default kind) or, with
  `kind: serviceMonitor`, a headless metrics Service and a `ServiceMonitor`, scraping `/q/metrics` on the
  management port. `interval`, `scrapeTimeout` and `labels` apply to either kind. Off by default.
- `networkPolicy.metricsFrom` lists the peers allowed to reach the management port; empty keeps it closed.
- `tracing.otlpEndpoint` turns the OpenTelemetry SDK on and sets the OTLP endpoint. `tracing.headersSecret` reads
  the OTLP headers, such as an API key, from an existing Secret.
- `logs.format` sets `MCP_LOG_FORMAT`, `json` or `text`.

### Changed

- `appVersion` is `0.4.0`. The new values need server 0.4.0 or later.
- Pods log JSON by default (`logs.format: json`). Set `logs.format: text` to keep the text logs of chart 0.1.0.

## [0.1.0] - 2026-11-28

### Added

- First release, deploying the shared HTTP server 0.3.0 from `ghcr.io/strengthened/keycloak-mcp:<appVersion>-native`.
- A Deployment with liveness, readiness and startup probes on the management port, a Service, and optional Ingress,
  Gateway API `HTTPRoute`, `PodDisruptionBudget`, `NetworkPolicy`, `HorizontalPodAutoscaler` and ServiceAccount.
- Server settings as values: `keycloakUrl`, `publicUrl`, `oidc`, the exchange client secret from a new or an existing
  Secret, `corsOrigins`, `confirmMode` and `clientSecretsEnabled`, plus `extraEnv` and `extraEnvFrom`.
- Pod and container security contexts that meet the Pod Security "restricted" profile, and a values schema that
  rejects overrides breaking it.

[Unreleased]: https://github.com/strengthened/keycloak-mcp/compare/chart-v1.5.0...HEAD
[1.5.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/chart-v1.5.0
[1.4.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/chart-v1.4.0
[1.3.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/chart-v1.3.0
[1.2.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/chart-v1.2.0
[1.1.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/chart-v1.1.0
[1.0.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/chart-v1.0.0
[0.4.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/chart-v0.4.0
[0.3.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/chart-v0.3.0
[0.2.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/chart-v0.2.0
[0.1.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/chart-v0.1.0
