#!/usr/bin/env bash
# Checks the chart without a cluster: helm lint, helm-unittest and kubeconform on every values file in ci/.
# Needs Helm 4 and Docker. Used locally and by .github/workflows/chart.yml.
set -euo pipefail

HELM_UNITTEST_IMAGE=helmunittest/helm-unittest:4.3.2-1.3.0@sha256:417b0cd795f7448a0489d4434997b032074a8c89268abc35f37a334621dd224e
KUBECONFORM_IMAGE=ghcr.io/yannh/kubeconform:v0.8.0@sha256:faffaf43f95aa6425306e1ab8d6fcad72acb9049158f38e574c085ea1ec0f64e
# Oldest and newest Kubernetes minor still supported upstream (endoflife.date, 2026-11-28)
KUBERNETES_VERSIONS="1.35.11 1.37.3"
# Gateway API schemas, pinned to a CRDs-catalog commit
CRD_SCHEMAS='https://raw.githubusercontent.com/datreeio/CRDs-catalog/30499112dbaf5d3760c0843d4841e52e62dd0233/{{.Group}}/{{.ResourceKind}}_{{.ResourceAPIVersion}}.json'

charts=$(cd "$(dirname "$0")" && pwd)
chart="$charts/keycloak-mcp"
out="$charts/../target/chart-check"
mkdir -p "$out"

for values in "$chart"/ci/*.yaml; do
  name=$(basename "$values" .yaml)
  echo "== lint and render: $name"
  helm lint --strict "$chart" -f "$values"
  helm template keycloak-mcp "$chart" -f "$values" > "$out/$name.yaml"
done

echo "== helm-unittest"
# helm-unittest creates tests/__snapshot__, so the mount is writable and the container runs as the caller
docker run --rm --user "$(id -u):$(id -g)" -e HOME=/tmp -v "$chart:/apps" "$HELM_UNITTEST_IMAGE" --strict .

for version in $KUBERNETES_VERSIONS; do
  echo "== kubeconform: Kubernetes $version"
  docker run --rm -v "$out:/work:ro" "$KUBECONFORM_IMAGE" -strict -summary \
    -kubernetes-version "$version" -schema-location default -schema-location "$CRD_SCHEMAS" /work
done
