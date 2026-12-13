#!/usr/bin/env bash
# Installs the Maven distribution that ./mvnw uses, retrying a failed download.
# The wrapper fetches the distribution with a single request and checks its SHA-256 (distributionSha256Sum in
# .mvn/wrapper/maven-wrapper.properties). Once installed, later ./mvnw calls in the job reuse it.
set -euo pipefail

attempts="${MVNW_INSTALL_ATTEMPTS:-4}"
delay="${MVNW_INSTALL_DELAY:-15}"

for attempt in $(seq 1 "$attempts"); do
  # Verbose after a failure: the wrapper's quiet download hides why it failed
  if [ "$attempt" -eq 1 ]; then
    verbose=false
  else
    verbose=true
  fi
  if MVNW_VERBOSE="$verbose" ./mvnw -B --version; then
    exit 0
  fi
  if [ "$attempt" -lt "$attempts" ]; then
    echo "::warning::Maven wrapper install failed (attempt $attempt of $attempts), retrying in $((delay * attempt)) s"
    sleep "$((delay * attempt))"
  fi
done
echo "::error::Maven wrapper install failed after $attempts attempts"
exit 1
