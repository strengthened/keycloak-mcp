# Versioning

From 1.0.0, keycloak-mcp follows [Semantic Versioning 2.0.0](https://semver.org/spec/v2.0.0.html). This page lists what
counts as the public surface, which changes are breaking, and which Keycloak version the tests run against.
[`CHANGELOG.md`](../CHANGELOG.md) records every change, and marks each breaking one with **Breaking:**.

Before 1.0.0, a minor release may contain breaking changes, and the changelog says so the same way.

## Public surface

A change to any of these follows the rules in [Breaking changes](#breaking-changes).

| Area | What is public |
| :- | :- |
| [Tools](tools.md) | Tool names, argument names, types, defaults and allowed values, and the shape of the output: field names, types and the meaning of each value |
| [Resources](resources.md) | URIs and URI templates, the media type, and the content shape |
| [Prompts](prompts.md) | Prompt names and argument names |
| [Skills](skills.md) | Skill names |
| [Configuration](configuration.md) | Environment variables and the Quarkus properties the documentation names, with their defaults and allowed values |
| Safety behavior | Which tools ask for a [confirmation](configuration.md#confirmations), which writes refuse the `master` realm, and the `confirm` and `expectedUsername` arguments |
| Observability | The metric names and labels, and the field names of the audit line, as [Observability](configuration.md#observability) lists them |
| [Helm chart](../charts/keycloak-mcp/README.md) | The value names, types and defaults, and the resource names the chart creates; the chart has its own version |
| Images | The repository `ghcr.io/strengthened/keycloak-mcp`, and the tags `<version>`, `<version>-native` and `latest` |

Not public, and free to change in any release:

- the wording of tool, prompt and skill descriptions, titles, error messages, confirmation dialogs and log messages;
- the text of skills and prompts beyond their names and arguments;
- the order of items in a list or of fields in a JSON object;
- Java classes and packages, the Dev UI, and the JVM and Quarkus metrics;
- the Keycloak documentation the docs tools fetch, and the contents of the `docker/` directory.

## Breaking changes

A breaking change needs a new major version. These are breaking:

- removing or renaming a tool, resource, prompt, skill, environment variable or chart value;
- removing or renaming an argument, making an optional argument required, or narrowing its allowed values;
- removing or renaming an output field, or changing its type or the unit of its value;
- changing a default so that an unchanged setup behaves differently;
- making a tool ask for a confirmation or refuse a call that it accepted before;
- raising the Java version the server needs, or the Kubernetes version the chart needs.

These are not breaking, and ship in a minor release:

- adding a tool, resource, prompt or skill;
- adding an optional argument whose default keeps the old behavior;
- adding a value to an output field that holds a list of known values, or a new output field;
- adding an environment variable or chart value, with a default that keeps the old behavior;
- making a tool accept a call that it refused before;
- supporting a newer Keycloak version.

A fix for a bug, or for behavior that contradicts the documentation, ships in a patch release even when a client
relied on the old behavior. A change that closes a security problem ships as soon as it is ready, in whichever release
it needs, and the changelog says why.

Clients should ignore output fields they do not know, and accept new values in a list of known values.

## Releases

A release has its own version, its own tag `v<version>` and its own section in the changelog; the
[release steps](development.md#releases) check this page.

The Helm chart is released separately, with the tag `chart-v<version>`, and its
[changelog](../charts/keycloak-mcp/CHANGELOG.md) follows the same rules for chart values. The chart's `appVersion`
names the server release it deploys. A server release that changes a value's meaning needs a chart release.

## Keycloak version

The tests run against Keycloak 26.8.3: the integration tests start it through Quarkus Dev Services, and
[`docker/compose.yaml`](../docker/compose.yaml) starts the same version for manual runs. The server calls Keycloak
through the admin client 26.0.12. This is the version the tests cover, not a promise that other versions work or that
a fix will follow for them.

The server makes no check of the Keycloak version, so a call can fail on a Keycloak that lacks an endpoint or a field
the call needs. [`getServerVersion`](tools.md) shows the version the server is connected to.
