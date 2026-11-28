# Security policy

## Reporting a vulnerability

Report vulnerabilities through
[private vulnerability reporting](https://github.com/strengthened/keycloak-mcp/security/advisories/new). Do not open a
public issue, pull request or discussion for a vulnerability.

Include in the report:

- the keycloak-mcp version or image tag, and how you run it (jar, JVM image, native image or Helm chart);
- the transport (stdio or Streamable HTTP) and the Keycloak version;
- the steps to reproduce the problem, and what an attacker gains;
- a proof of concept, if you have one.

Leave out real tokens, client secrets, passwords and personal data. Use placeholders or a test realm instead.

## Versions

Only the latest release is examined for reports. Older releases get no fixes; upgrade to the latest release first and
check whether the problem is still there.

## Scope

In scope are the code in this repository, the container images published at `ghcr.io/strengthened/keycloak-mcp` and the
Helm chart published at `oci://ghcr.io/strengthened/charts/keycloak-mcp`.

Out of scope:

- vulnerabilities in Keycloak itself, which go to the
  [Keycloak project](https://github.com/keycloak/keycloak/security/policy);
- vulnerabilities in a dependency that keycloak-mcp does not make reachable, which go to that dependency's project;
- the risks described in [Before you use it](docs/risks.md), such as an MCP client calling a write tool the user did
  not intend, unless keycloak-mcp fails to behave as that page describes.

## No commitment

keycloak-mcp is a non-commercial project. It comes with no commitment to answer a report, to fix a vulnerability or to
publish a fix within any time. Reports are handled at the maintainer's discretion.
