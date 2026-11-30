# Changelog

All notable changes to the keycloak-mcp Helm chart are listed here. The chart is versioned on its own; its
`appVersion` names the server release it deploys, whose changes are in the
[server changelog](https://github.com/strengthened/keycloak-mcp/blob/main/CHANGELOG.md). The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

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

[Unreleased]: https://github.com/strengthened/keycloak-mcp/compare/chart-v0.2.0...HEAD
[0.2.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/chart-v0.2.0
[0.1.0]: https://github.com/strengthened/keycloak-mcp/releases/tag/chart-v0.1.0
