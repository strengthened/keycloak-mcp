# Development

```bash
# Tests and the stdio smoke test; Dev Services starts Keycloak in Docker
./mvnw verify

# One test class
./mvnw test -Dtest=UserToolsTest

# Dev mode: HTTP transport, Dev UI at http://localhost:8080/q/dev-ui, Keycloak from Dev Services
./mvnw quarkus:dev

# Formatting, checked during verify
./mvnw formatter:format

# Native build, then the stdio and HTTP integration tests against the binary
./mvnw verify -Dnative
```

The native integration tests run on Linux only, because the binary is a Linux executable. On macOS, `-Dnative`
builds the binary and reports those tests as skipped.

In dev and test mode, Dev Services starts its own Keycloak and imports both realm files, so the compose Keycloak is
not needed. Stop the compose Keycloak before `./mvnw quarkus:dev`, or start dev mode with
`-Dquarkus.http.port=8081`, because both use port 8080 by default.

The server's management interface, with the [health endpoints](configuration.md#health) and the metrics at
`/q/metrics`, listens on port 9000 in dev mode and when the jar or an image runs, and on 9001 in tests. To see traces
locally, run a Jaeger container (`docker run --rm -p 16686:16686 -p 4317:4317 jaegertracing/jaeger:2.23.0`) and start the
server with `QUARKUS_OTEL_SDK_DISABLED=false` and `QUARKUS_OTEL_EXPORTER_OTLP_ENDPOINT=http://localhost:4317`; the
traces show at `http://localhost:16686`. The optional SonarQube below also uses 9000; to run
both, start the server with `-Dquarkus.management.port=9002` or `QUARKUS_MANAGEMENT_PORT=9002`.

## Local Keycloak

You need Java 25 (`.sdkmanrc` pins it) and Docker. Start a local Keycloak with a seeded realm, then build the server:

```bash
docker compose -f docker/compose.yaml up -d
./mvnw package -DskipTests
```

The compose Keycloak (`quay.io/keycloak/keycloak:26.8.4`) listens on <http://localhost:8080> with admin
`admin/admin` and imports the realm `acme` as sample target data: users `jdoe`, `asmith` and `bwhite`; groups
`/finance`, `/finance/payables` and `/engineering`; realm roles `viewer` and `editor`; clients `acme-web` and
`reports-service`. The sections below connect an MCP client to it, with Claude Code as the example. For a real
Keycloak, see [Connect a client](connect.md).

The HTTP setups sign users in to `master`. Realm import cannot add objects to `master`, so add them once with the seed
script, which needs `curl`, `jq` and the realm `acme`. It stops with an error when `acme` is missing (before changing
anything) or when the import fails:

```bash
docker/seed-master.sh
```

It reads [`docker/master.json`](../docker/master.json) and adds the client scope `mcp:tools`, the realm role
`mcp-admin`, the public client `keycloak-mcp`, the token exchange client `keycloak-mcp-server` (secret
`keycloak-mcp-server-secret`, for local use only) and three users, each with the username as password:

| User | Roles | Through the server |
|---|---|---|
| `mcp-user` | `mcp-admin`, `admin` | Every tool in every realm |
| `mcp-viewer` | `mcp-admin`, `view-users` and `view-realm` of `acme-realm` | Reads users and settings of `acme`; other calls get `403` |
| `mcp-guest` | none | Signs in, but `/mcp` answers "needs additional permissions" |

Objects that already exist are left as they are, so running it again changes nothing. The tests load the same file
into Dev Services Keycloak.

The commands run from the repository root and use `$PWD` to build absolute paths. They add the server at the local
scope, which is Claude Code's default; add `--scope user` to make it available in every project. The HTTP setup also
needs `curl` for the token helper. Other clients take the same command, variables and URLs in their own configuration
format; see [MCP clients](clients.md).

### stdio

```bash
claude mcp add keycloak \
  -e KEYCLOAK_URL=http://localhost:8080 \
  -e KEYCLOAK_USERNAME=admin \
  -e KEYCLOAK_PASSWORD=admin \
  -- java -Dquarkus.profile=stdio -jar "$PWD/target/quarkus-app/quarkus-run.jar"
```

### HTTP

Start the server on port 8081, because the compose Keycloak already uses 8080. `MCP_PUBLIC_URL` tells the server the
URL clients use, so its OAuth metadata matches it:

```bash
KEYCLOAK_URL=http://localhost:8080 MCP_OIDC_CLIENT_SECRET=keycloak-mcp-server-secret \
  MCP_PUBLIC_URL=http://localhost:8081/mcp \
  java -Dquarkus.profile=http -Dquarkus.http.port=8081 -jar target/quarkus-app/quarkus-run.jar
```

The server has no admin identity over HTTP: it exchanges each user's token through `keycloak-mcp-server` and calls
Keycloak as that user. Add it with the public client `keycloak-mcp` of `master`, whose redirect URIs
`http://localhost/*` and `http://127.0.0.1/*` accept any client's local callback:

```bash
claude mcp add --transport http --client-id keycloak-mcp --callback-port 33418 \
  keycloak http://localhost:8081/mcp
```

Sign in with `/mcp` inside a session, or from the shell:

```bash
claude mcp login keycloak
```

The browser opens the Keycloak login page; sign in as `mcp-user` (password `mcp-user`). The client stores the token
and refreshes it. `mcp-viewer` gets `Keycloak returned 403 Forbidden` for anything but reading `acme`, and a user
without the `mcp-admin` role, such as `mcp-guest`, signs in but gets "needs additional permissions". Keycloak
remembers the browser session, so log out at `http://localhost:8080/realms/master/account` or use a private window to
sign in as someone else. The admin events of a realm (turn them on with `updateEventSettings` or in the admin
console) show the signed-in user for each change.

### HTTP without a browser

CI, scripts and non-interactive runs such as `claude -p` have no browser sign-in. For those, `docker/mcp-token.sh`
fetches a token; its defaults match the compose Keycloak, so it gets one for `mcp-user` from `master`. Set
`MCP_USER=mcp-viewer` to act as the viewer. Claude Code runs it as a `headersHelper`; for other clients, see
[A token without a browser](clients.md#a-token-without-a-browser):

```bash
claude mcp add-json keycloak \
  "{\"type\":\"http\",\"url\":\"http://localhost:8081/mcp\",\"headersHelper\":\"$PWD/docker/mcp-token.sh\"}"
```

### HTTP from the container image

Build the image and run it against the compose Keycloak:

```bash
./mvnw package -DskipTests -Dquarkus.container-image.build=true
docker run --rm -p 8081:8080 --add-host=host.docker.internal:host-gateway \
  -e KEYCLOAK_URL=http://host.docker.internal:8080 \
  -e MCP_OIDC_CLIENT_SECRET=keycloak-mcp-server-secret \
  ghcr.io/strengthened/keycloak-mcp:0.1.0-SNAPSHOT
```

Docker Desktop defines `host.docker.internal` on its own; Docker engines on Linux, including Lima on macOS, need the
`--add-host` option, which does no harm on Docker Desktop.

The container reaches Keycloak as `host.docker.internal:8080`, so it only accepts tokens issued for that address.
In dev mode Keycloak takes the issuer from the request's `Host` header, so the helper sends that header. Browser
sign-in doesn't work in this local setup: the browser can't open `host.docker.internal`, and the tokens it would get
carry the `localhost` issuer.

```mermaid
flowchart LR
    browser["Browser"] -- "localhost:8080" --> kc[("Compose Keycloak")]
    helper["mcp-token.sh<br/>Host: host.docker.internal:8080"] -- "localhost:8080" --> kc
    kc -. "issuer localhost:8080" .-> browser
    kc -. "issuer host.docker.internal:8080" .-> helper
    helper -- "token" --> server["keycloak-mcp container<br/>port 8081"]
    browser -. "token rejected" .-> server
    server -- "host.docker.internal:8080" --> kc
```

```bash
claude mcp add-json keycloak \
  "{\"type\":\"http\",\"url\":\"http://localhost:8081/mcp\",\"headersHelper\":\"MCP_ISSUER_HOST=host.docker.internal:8080 $PWD/docker/mcp-token.sh\"}"
```

### Native binary and image

The native build compiles the server ahead of time into a single Linux executable that starts in a few hundredths of
a second. It runs inside a builder container, so it needs Docker but no local GraalVM:

```bash
./mvnw package -Dnative -DskipTests -Dquarkus.container-image.build=true
```

This produces `target/keycloak-mcp-0.1.0-SNAPSHOT-runner` for the Docker host's CPU (Linux aarch64 on Apple silicon)
and the image `ghcr.io/strengthened/keycloak-mcp:0.1.0-SNAPSHOT-native`. Leave out
`-Dquarkus.container-image.build=true` to build only the binary. The JVM image keeps its own tag.

The image runs the HTTP transport by default, as the JVM image does, with the same environment variables. Arguments
after the image name go to the server, so `-Dquarkus.profile=stdio` switches it to stdio. To use it as a client's
stdio server, on macOS too:

```bash
claude mcp add keycloak -- docker run -i --rm --add-host=host.docker.internal:host-gateway \
  -e KEYCLOAK_URL=http://host.docker.internal:8080 \
  -e KEYCLOAK_USERNAME=admin -e KEYCLOAK_PASSWORD=admin \
  ghcr.io/strengthened/keycloak-mcp:0.1.0-SNAPSHOT-native -Dquarkus.profile=stdio
```

For HTTP, run the image as in [HTTP from the container image](#http-from-the-container-image), with the `-native`
tag. On Linux, the binary also runs directly, with the same options as the jar:

```bash
claude mcp add keycloak \
  -e KEYCLOAK_URL=http://localhost:8080 \
  -e KEYCLOAK_USERNAME=admin \
  -e KEYCLOAK_PASSWORD=admin \
  -- "$PWD/target/keycloak-mcp-0.1.0-SNAPSHOT-runner" -Dquarkus.profile=stdio
```

Every native run logs `The profile 'prod' used to build the native image is different from the runtime profile ...`.
The `stdio` and `http` profiles only change run-time settings, so the warning is expected and harmless.

### Distroless images

The images in [Connect](connect.md#get-the-server) are distroless variants: no shell, no package manager, user
65532, and a filesystem they don't write to. The `distroless` profile builds them from
`src/main/docker/Dockerfile.jvm-distroless` (a JRE made with `jlink`) and `Dockerfile.native-distroless`. Local
builds tag them with a `-distroless` suffix; the [release workflow](#releases) publishes them as `<version>` and
`<version>-native`:

```bash
# ghcr.io/strengthened/keycloak-mcp:0.1.0-SNAPSHOT-distroless
./mvnw package -DskipTests -Ddistroless -Dquarkus.container-image.build=true

# ghcr.io/strengthened/keycloak-mcp:0.1.0-SNAPSHOT-native-distroless
./mvnw package -DskipTests -Dnative -Ddistroless -Dquarkus.container-image.build=true
```

Without `-Ddistroless` the builds above give the local images `0.1.0-SNAPSHOT` (UBI9 Java runtime) and
`0.1.0-SNAPSHOT-native` (UBI9 micro); releases don't publish those two.

Run them with `--read-only`. The Java image selects stdio with `-e QUARKUS_PROFILE=stdio`, because arguments after
its name reach the application, not Java:

```bash
claude mcp add keycloak -- docker run -i --rm --read-only --add-host=host.docker.internal:host-gateway \
  -e QUARKUS_PROFILE=stdio \
  -e KEYCLOAK_URL=http://host.docker.internal:8080 \
  -e KEYCLOAK_USERNAME=admin -e KEYCLOAK_PASSWORD=admin \
  ghcr.io/strengthened/keycloak-mcp:0.1.0-SNAPSHOT-distroless
```

The `jlink` module list in `Dockerfile.jvm-distroless` comes from
`jdeps --print-module-deps` on `target/quarkus-app`, plus `jdk.zipfs`: without it the server stops at startup with
`Unable to find provider supporting jar scheme`. A module reached only by reflection shows up the same way, as a
failure at startup or in a tool call that the jar doesn't have; add that module to the list.

### Service account

To test the `CLIENT_CREDENTIALS` [grant type](configuration.md#grant-types) of the stdio profile against the compose
Keycloak, create a confidential client in `master` and give its service account the `admin` role. The HTTP server
does not use it. The steps need `jq`:

```bash
kcadm() { docker compose -f docker/compose.yaml exec -T keycloak /opt/keycloak/bin/kcadm.sh "$@"; }
kcadm config credentials --server http://localhost:8080 --realm master --user admin --password admin
CID=$(kcadm create clients -r master -s clientId=keycloak-mcp-admin -s publicClient=false \
  -s serviceAccountsEnabled=true -s standardFlowEnabled=false -s directAccessGrantsEnabled=false -i)
kcadm add-roles -r master --uusername service-account-keycloak-mcp-admin --rolename admin
```

Add the `kc-admin-api` client scope as a default scope of the client (see
[Admin identity](connect.md#admin-identity) for why), then print its secret:

```bash
SCOPE=$(kcadm get client-scopes -r master | jq -r '.[] | select(.name=="kc-admin-api") | .id')
ADMIN_TOKEN=$(curl -s -d grant_type=password -d client_id=admin-cli -d username=admin -d password=admin \
  http://localhost:8080/realms/master/protocol/openid-connect/token | jq -r .access_token)
curl -s -o /dev/null -w '%{http_code}\n' -X PUT -H "Authorization: Bearer $ADMIN_TOKEN" \
  "http://localhost:8080/admin/realms/master/clients/$CID/default-client-scopes/$SCOPE"
kcadm get "clients/$CID/client-secret" -r master
```

The `PUT` prints `204` on success. Then start the server with the printed secret:

```bash
KEYCLOAK_URL=http://localhost:8080 KEYCLOAK_GRANT_TYPE=CLIENT_CREDENTIALS \
  KEYCLOAK_CLIENT_ID=keycloak-mcp-admin KEYCLOAK_CLIENT_SECRET=<secret> \
  java -Dquarkus.profile=stdio -jar target/quarkus-app/quarkus-run.jar
```

Check the connection with `claude mcp list`, or with `/mcp` inside a Claude Code session.

## Quality checks

### Coverage

`./mvnw verify` records the coverage of the unit and `@QuarkusTest` tests and fails when a class outside the `model`
package has less than 80% line coverage, naming each class:

```text
[WARNING] Rule violated for class io.github.strengthened.keycloakmcp.tools.JsonListEncoder: lines covered ratio is 0.60, but expected minimum is 0.80
```

The report is in `target/jacoco-report/` (`index.html`, `jacoco.xml`, `jacoco.csv`). `./mvnw test` and runs with
`-Dtest=` don't check coverage. The integration tests start the server in a separate process and add none.

### Vulnerability scan

[`docker/trivy-scan.sh`](../docker/trivy-scan.sh) runs Trivy from its container against the local Docker engine. It
scans the four images of a version (the two UBI9 images and the two distroless ones; build all four first) and the
repository:

```bash
docker/trivy-scan.sh                 # the pom version
docker/trivy-scan.sh 0.1.0-SNAPSHOT
```

Each target gets `target/trivy/<target>.json` with every finding and a table in `<target>.txt`. The script exits 1
when a target has a HIGH or CRITICAL vulnerability with a fixed version, or a HIGH or CRITICAL misconfiguration or
secret, and lists them in `<target>.verdict.txt`. [`.trivyignore`](../.trivyignore) holds the accepted findings,
each with its reason. The first run downloads the Trivy database into the Docker volume `keycloak-mcp-trivy-cache`.
`TRIVY_DOCKER_SOCKET` sets the socket path as the engine sees it (default `/var/run/docker.sock`).

`TRIVY_IMAGES` scans the given image references instead, with the same rules, and skips the version argument and the
repository scan. The release workflow uses it on the images it builds:

```bash
TRIVY_IMAGES="ghcr.io/strengthened/keycloak-mcp:0.1.0-SNAPSHOT-distroless other/image:1.2" docker/trivy-scan.sh
```

Each report is named after its reference, with `/`, `:` and `@` turned into `_`.
With `TRIVY_SBOM=1`, the script also writes a CycloneDX SBOM of each
image to `target/trivy/<name>.cdx.json`; the release workflow attests them.

`TRIVY_APP` scans a packaged application directory, given relative to the repository, instead of the images, with the
same rules: its jars as a root filesystem (Trivy's `fs` target reads no jars), then the repository. It skips the
version argument and needs no image. The CI workflow uses it after `./mvnw -B verify`:

```bash
TRIVY_APP=target/quarkus-app docker/trivy-scan.sh
```

The application report is `target/trivy/app.json`.

### SonarQube

The compose file has an optional SonarQube Community server under the profile `sonar`, on
<http://127.0.0.1:9000> (admin `admin/admin`; the port listens on 127.0.0.1 only):

```bash
docker compose -f docker/compose.yaml --profile sonar up -d sonarqube
```

SonarQube refuses anonymous analysis, so create a token with
[`docker/sonar-token.sh`](../docker/sonar-token.sh) and keep it in your shell, not in a file of the repository. Then
scan after `verify`, so the coverage report exists:

```bash
export SONAR_TOKEN="$(docker/sonar-token.sh)"
./mvnw verify
./mvnw org.sonarsource.scanner.maven:sonar-maven-plugin:5.9.0.7382:sonar \
  -Dsonar.host.url=http://127.0.0.1:9000 -Dsonar.projectKey=keycloak-mcp \
  -Dsonar.coverage.jacoco.xmlReportPaths=target/jacoco-report/jacoco.xml
```

The results are at <http://127.0.0.1:9000/dashboard?id=keycloak-mcp>. The server keeps its data in the volumes
`sonarqube_data`, `sonarqube_extensions` and `sonarqube_logs`; `docker compose -f docker/compose.yaml --profile sonar
down` keeps them, and adding `-v` deletes them.

### Helm chart

[`charts/check.sh`](../charts/check.sh) checks the chart in `charts/keycloak-mcp` without a cluster. It needs Helm 4
and Docker:

```bash
charts/check.sh
```

For every values file in `charts/keycloak-mcp/ci/` (`default-values.yaml` with the required values,
`all-on-values.yaml` with every optional resource on), it runs `helm lint --strict` and renders the chart into
`target/chart-check/`. Then it runs the helm-unittest suites in `charts/keycloak-mcp/tests/` from the
`helmunittest/helm-unittest` image, and kubeconform `-strict` on both renders against the oldest and the newest
supported Kubernetes minor, with the Gateway API schemas from the CRDs-catalog. The images, the Kubernetes versions
and the catalog commit are pinned at the top of the script. No Helm plugin is installed.

## Quarkus version

The server builds only on a Quarkus LTS stream, currently 3.40, which gets fixes until 2027-09-30. Quarkus versions that
are not LTS releases, such as 4.0, are not adopted. Quarkus names a new LTS about every 6 months, and
<https://quarkus.io/security> lists them. Moving to the next LTS is a change of its own: set `quarkus.platform.version`
in `pom.xml`, check that the `quarkus-mcp-server` version supports it, and follow the Quarkus migration guide.

## Continuous integration

[`.github/workflows/ci.yml`](../.github/workflows/ci.yml) runs on pull requests, and on demand from the Actions tab:
`./mvnw -B verify` on `ubuntu-24.04` followed by a Trivy scan of the packaged application and the repository (see
[Vulnerability scan](#vulnerability-scan)), and the native build with its integration tests on `ubuntu-24.04` and
`ubuntu-24.04-arm`. It uploads nothing, and the scan downloads the Trivy databases on every run. On a pull request, a
first job compares the test merge commit with the base branch and runs the builds only when the pull request changes
`src/`, `docker/`, `pom.xml`, the Maven wrapper, `.sdkmanrc`, `.dockerignore`, `.trivyignore`, `.github/actions/` or
the workflow itself; otherwise the build jobs show as skipped. A last job, `CI result`, waits for the others and fails
when any of them failed or was cancelled; skipped build jobs count as passed. It is the check that the `main` ruleset
requires, because a skipped matrix job reports one check under its unexpanded name instead of one per runner. A run
from the Actions tab always runs the builds. A newer push to a pull request cancels the run for the older one.

The Maven wrapper downloads the Maven distribution with a single request and checks it against
`distributionSha256Sum` in `.mvn/wrapper/maven-wrapper.properties`. Every job in `ci.yml` and `release.yml` that runs
`./mvnw` first runs the local action [`.github/actions/maven-wrapper`](../.github/actions/maven-wrapper/action.yml),
which installs that distribution. When the wrapper's download fails, for example because Maven Central rate-limits the
shared runner addresses with `429 Too Many Requests`, the action downloads the same zip with `curl`. It retries Maven
Central for up to 3 minutes with growing waits, following the server's `Retry-After`, and then tries Apache's release
archive (`https://archive.apache.org/dist/maven/`) for up to 3 more minutes. It accepts the zip only if it matches
`distributionSha256Sum`, unpacks it where `./mvnw` looks for it, and fails the job if `./mvnw` doesn't use that copy.
Later `./mvnw` calls in the job reuse the installed copy. When you change `distributionUrl`, set
`distributionSha256Sum` to the SHA-256 of the new zip; Maven Central publishes only its SHA-512, so check the zip
against that first. The fallback assumes the archive's layout,
`maven-<major>/<version>/binaries/apache-maven-<version>-bin.zip`.

[`.github/workflows/chart.yml`](../.github/workflows/chart.yml) runs `charts/check.sh` on pull requests that change
`charts/` or the workflow, and on chart tags (see [Chart releases](#chart-releases)).

[`.github/workflows/labeler.yml`](../.github/workflows/labeler.yml) labels each pull request from the paths it
changes, as set in [`.github/labeler.yml`](../.github/labeler.yml): `area: chart` for `charts/`, and `area: server`
for the server's sources, build files and image files. It removes a label when the pull request no longer changes
those paths. It runs on `pull_request_target`, so it reads its configuration from the base branch and labels pull
requests from forks too; it never checks out the pull request's code. A change to `.github/labeler.yml` takes effect
only once it is merged.

[`.github/workflows/zizmor.yml`](../.github/workflows/zizmor.yml) audits the workflows, the local actions and the
Dependabot configuration with [zizmor](https://docs.zizmor.sh) on pull requests that change `.github/workflows/`,
`.github/actions/` or `.github/dependabot.yml`, and on demand. A finding fails the job and shows as an annotation on
the pull request; nothing goes to code scanning. Run the same audit locally, without the online audits, before you push
a change to those files:

```bash
docker run --rm -v "$PWD:/repo:ro" ghcr.io/zizmorcore/zizmor:latest --offline /repo
```

The workflows reference local actions with GitHub's self-repository syntax (`uses: $/.github/actions/...`), which
zizmor's `self-repository` audit asks for. [actionlint](https://github.com/rhysd/actionlint) doesn't run in CI, and its
latest release rejects that syntax, so [`.github/actionlint.yaml`](../.github/actionlint.yaml) ignores that one error.
Run it locally with:

```bash
docker run --rm -v "$PWD:/repo:ro" -w /repo rhysd/actionlint:latest
```

[`.github/workflows/markdownlint.yml`](../.github/workflows/markdownlint.yml) lints the Markdown files with
[markdownlint-cli2](https://github.com/DavidAnson/markdownlint-cli2) on pull requests that change them, and on demand.
[`.markdownlint-cli2.yaml`](../.markdownlint-cli2.yaml) sets the rules: lines up to 120 characters outside tables and
code blocks, and the HTML of the README header. It skips the files Git ignores and the skills in `src/`. A finding
fails the job and shows as an annotation. Run the same check locally with the CLI version the action bundles:

```bash
docker run --rm -v "$PWD:/workdir:ro" davidanson/markdownlint-cli2:v0.24.2 "**/*.md"
```

[`.github/dependabot.yml`](../.github/dependabot.yml) has Dependabot check on the first day of each month for newer
GitHub Actions, base images in `src/main/docker/` and Maven dependencies. It opens one pull request per ecosystem,
labelled `dependencies`, and a separate one for each Maven major version. It skips releases younger than 7 days. Its
commits carry no `Signed-off-by` line, which [CONTRIBUTING.md](../CONTRIBUTING.md#developer-certificate-of-origin)
allows. Dependabot doesn't update the images pinned in `charts/check.sh` and `docker/trivy-scan.sh`, the Helm version
in `chart.yml` or `docker/compose.yaml`: bump those by hand.

Dependabot proposes only patch releases of the Quarkus platform, so that the server stays on its LTS stream (see
[Quarkus version](#quarkus-version)). Close any of its pull requests that move Quarkus to another minor or major.

## Releases

[`.github/workflows/release.yml`](../.github/workflows/release.yml) runs when a tag `v*` is pushed. It runs
`./mvnw -B verify` in one job, and in parallel stops unless the tag is `v` plus the pom version, then on one runner
per CPU (amd64, arm64) builds the jar, the native binary and both distroless images, scans the images with
`TRIVY_IMAGES` and [`docker/trivy-scan.sh`](../docker/trivy-scan.sh), writes a CycloneDX SBOM of each image with
`TRIVY_SBOM=1`, and pushes them by digest. The jar and each binary ship with the SBOM that `quarkus-cyclonedx` writes
next to them; the native images also hold it as `/work/application.cdx.json`. The last job waits for the tests and the
builds. It tags the multi-arch images `<version>`, `<version>-native` and, for versions without a pre-release part,
`latest`; writes `SHA256SUMS`; signs
[artifact attestations](https://docs.github.com/en/actions/concepts/security/artifact-attestations): build provenance
for both multi-arch images and every asset, and each image SBOM against its per-CPU digest, with the image
attestations pushed to GHCR; and creates a draft GitHub Release with the assets, the Sigstore bundle of their
provenance (`keycloak-mcp-<version>.sigstore.json`) and the `CHANGELOG.md` section of the version as its notes. It
is the only job with `id-token: write`. A pre-release such as `0.2.0-rc.1` uses the section of `0.2.0` and doesn't
move `latest`. When the tests fail, nothing is tagged, attested or released, but the images the
builds already pushed stay on GHCR as untagged digests; delete them under the package's settings.

```mermaid
flowchart LR
    tag["Tag v*"] --> check{"Tag matches<br/>pom version?"}
    tag --> verify["./mvnw -B verify"]
    check -- no --> halt["Stop"]
    check -- yes --> build["Per CPU, amd64 and arm64:<br/>jar, native binary, distroless images,<br/>Trivy scan and SBOMs, push by digest"]
    build --> publish["Multi-arch tags, SHA256SUMS,<br/>attestations, draft GitHub Release"]
    verify --> publish
```

Every release commit goes through a pull request, which the maintainer merges by rebase. Rebasing gives the commit a
new SHA, so tag `main` after the merge, never the branch. To cut a release, with `0.2.0` as the example:

1. Open a task issue for the release.
2. On a branch, add a `## [0.2.0] - <date>` section to [`CHANGELOG.md`](../CHANGELOG.md) for the `[Unreleased]`
   entries, set the version and commit:

   ```bash
   ./mvnw -q versions:set -DnewVersion=0.2.0 -DgenerateBackupPoms=false
   git commit -s -am "build: release 0.2.0"
   ```

3. Check [Versioning](versioning.md) against the release: every breaking change in the section is marked
   **Breaking:** and fits the version number, and the Keycloak version on the page matches
   `quarkus.keycloak.devservices.image-name` in `application.properties` and `docker/compose.yaml`.
4. Run `./mvnw verify` and the [vulnerability scan](#vulnerability-scan) with `TRIVY_APP=target/quarkus-app` on
   that commit, then push the branch and open a pull request.
5. After the merge, tag `main` and wait for the workflow:

   ```bash
   git switch main && git pull --ff-only
   git tag v0.2.0
   git push origin v0.2.0
   ```

6. Review the draft on the [releases page](https://github.com/strengthened/keycloak-mcp/releases) and publish it.
7. Set the next development version in a second pull request, together with the chart's `appVersion` when the chart
   follows the release (see [Chart releases](#chart-releases)):

   ```bash
   ./mvnw -q versions:set -DnewVersion=0.3.0-SNAPSHOT -DgenerateBackupPoms=false
   git commit -s -am "build: start 0.3.0-SNAPSHOT"
   ```

GHCR creates the package `keycloak-mcp` as private on the first push. To let anyone pull the images, set its
visibility to public once under the package's settings on GitHub. GitHub doesn't let a public package become private
again.

### Chart releases

The chart has its own version in `charts/keycloak-mcp/Chart.yaml`, released independently of the server. Its
`appVersion` names the server release whose image it deploys, so release the server first when the chart needs a new
image. A tag `chart-v<version>` starts the `publish` job of
[`.github/workflows/chart.yml`](../.github/workflows/chart.yml): after `charts/check.sh`, it runs
[`charts/publish-check.sh`](../charts/publish-check.sh), which stops unless the tag is `chart-v` plus the
`Chart.yaml` version and when that version already exists on GHCR, since a push would overwrite it. Then it packages
the chart, pushes it to `oci://ghcr.io/strengthened/charts` with the workflow token, and creates a draft GitHub release
for the tag with the packaged chart attached. The release is never marked as the latest one, which stays the server's.

To release chart `0.1.0` for server `0.3.0`:

1. Set `version: 0.1.0` and `appVersion: "0.3.0"` in `Chart.yaml`, add a `## [0.1.0] - <date>` section to
   [`charts/keycloak-mcp/CHANGELOG.md`](../charts/keycloak-mcp/CHANGELOG.md), run `charts/check.sh`, and merge the
   change through a pull request.
2. After the merge, tag `main` and wait for the workflow:

   ```bash
   git switch main && git pull --ff-only
   git tag chart-v0.1.0
   git push origin chart-v0.1.0
   ```

3. Check the published chart:

   ```bash
   helm show chart oci://ghcr.io/strengthened/charts/keycloak-mcp --version 0.1.0
   ```

4. Once the server release has pushed the images that `appVersion` names, review the draft release `chart-v0.1.0` on
   GitHub and publish it.

GHCR creates the package `charts/keycloak-mcp` on the first push, linked to the repository through the
`org.opencontainers.image.source` annotation that `helm push` takes from `sources` in `Chart.yaml`. Run the check
in step 3 without `helm registry login`; if GHCR answers `denied`, set the package's visibility to public under its
settings.

## Docs image

[`.github/workflows/docs-image.yml`](../.github/workflows/docs-image.yml) publishes `ghcr.io/strengthened/keycloak-mcp-docs`,
the Keycloak docs for air-gapped clusters (see [Air-gapped networks](configuration.md#air-gapped-networks)). It runs
on the first day of each month and from the Actions tab. The `build` job lists the Keycloak release tags, takes the
latest patch of the newest three minors, sparse-clones their `docs` folders, builds a `FROM scratch` image and scans it
with Trivy. The `publish` job pushes that same content for `linux/amd64` and `linux/arm64` with the tags `<major>.<minor>`
and `<newest tag>-<yyyymmdd>`, and attests the build provenance and the SBOM. It publishes only when the tags in the
`io.github.strengthened.keycloak-mcp.docs.tags` annotation of the published image differ from the new ones; the
`force` input of a manual run publishes anyway. A pull request that changes the workflow or its scripts runs `build`
only.

The logic is in [`docker/docs-image.sh`](../docker/docs-image.sh), tested by
[`docker/docs-image-test.sh`](../docker/docs-image-test.sh), which needs no network or Docker:

```bash
sh docker/docs-image-test.sh
```

To build the context by hand, for the same tags the workflow would pick:

```bash
git ls-remote --tags --refs https://github.com/keycloak/keycloak.git | sh docker/docs-image.sh tags
sh docker/docs-image.sh context .scratch/docs-image 26.8.2 26.7.5 26.6.9
```

Run it into an empty directory. `.scratch/docs-image/content` and `.scratch/docs-image/Dockerfile` are the image; the
clones in `.scratch/docs-image/work` are not.

The first published image (26.8.2, 26.7.5 and 26.6.9) is one gzip layer of about 96 MiB per platform. The window moves
each month, so the size changes with it.

GHCR creates the package on the first push as private. After the first run, set its visibility to public under the
package settings, then check it without logging in:

```bash
docker buildx imagetools inspect ghcr.io/strengthened/keycloak-mcp-docs:26.8
gh attestation verify oci://ghcr.io/strengthened/keycloak-mcp-docs:26.8 --repo strengthened/keycloak-mcp
```
