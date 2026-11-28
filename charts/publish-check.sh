#!/usr/bin/env bash
# Checks a chart release tag before publishing: the tag must be chart-v<Chart.yaml version>, and that version must
# not exist yet in the registry, since an OCI push would overwrite it. Prints the version.
# Usage: charts/publish-check.sh <tag> [registry, default oci://ghcr.io/strengthened/charts]
set -euo pipefail

tag=$1
registry=${2:-oci://ghcr.io/strengthened/charts}
chart=$(cd "$(dirname "$0")" && pwd)/keycloak-mcp
version=$(sed -n 's/^version: *//p' "$chart/Chart.yaml")

if [ "$tag" != "chart-v$version" ]; then
  echo "tag $tag does not match Chart.yaml version $version (expected chart-v$version)" >&2
  exit 1
fi

if output=$(helm show chart "$registry/keycloak-mcp" --version "$version" 2>&1); then
  echo "keycloak-mcp $version already exists in $registry" >&2
  exit 1
fi
# A missing tag answers "not found"; a package that was never pushed answers "denied"
case "$output" in
  *": not found"* | *"denied"*) ;;
  *) echo "cannot tell whether keycloak-mcp $version exists in $registry: $output" >&2; exit 1 ;;
esac
echo "$version"
