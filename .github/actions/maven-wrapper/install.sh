#!/usr/bin/env bash
# Installs the Maven distribution that ./mvnw uses, surviving Maven Central rate limits (HTTP 429).
# The wrapper fetches the distribution with a single request and checks its SHA-256 (distributionSha256Sum in
# .mvn/wrapper/maven-wrapper.properties). When that fails, this script downloads the same zip with curl: first from
# Maven Central, retrying with backoff and honoring Retry-After, then from Apache's release archive. It checks the
# zip against distributionSha256Sum and unpacks it where ./mvnw looks for it. Once installed, later ./mvnw calls in
# the job reuse it.
set -euo pipefail

properties=.mvn/wrapper/maven-wrapper.properties
# Seconds curl keeps retrying each host
retry_time="${MVNW_INSTALL_RETRY_TIME:-180}"

if ./mvnw -B --version; then
  exit 0
fi
echo "::warning::Maven wrapper install failed, downloading the distribution with retries"

property() {
  sed -n "s/^$1=//p" "$properties" | tr -d '[:space:]'
}

# The wrapper's directory hash (hash_string in mvnw): MAVEN_HOME ends in the hash of the distribution URL
hash_string() {
  str="${1:-}" h=0
  while [ -n "$str" ]; do
    char="${str%"${str#?}"}"
    h=$(((h * 31 + $(LC_CTYPE=C printf %d "'$char")) % 4294967296))
    str="${str#?}"
  done
  printf %x\\n $h
}

sha256() {
  if command -v sha256sum >/dev/null; then
    sha256sum "$1" | cut -d ' ' -f 1
  else
    shasum -a 256 "$1" | cut -d ' ' -f 1
  fi
}

distribution_url="$(property distributionUrl)"
expected_sha256="$(property distributionSha256Sum)"
if [ -z "$distribution_url" ] || [ -z "$expected_sha256" ]; then
  echo "::error::$properties needs distributionUrl and distributionSha256Sum"
  exit 1
fi
repo_pattern=/org/apache/maven/
# Same rewrite as mvnw, so the install lands in the directory ./mvnw computes
if [ -n "${MVNW_REPOURL:-}" ]; then
  distribution_url="$MVNW_REPOURL$repo_pattern${distribution_url#*"$repo_pattern"}"
fi
zip_name="${distribution_url##*/}"
version="${distribution_url%/*}"
version="${version##*/}"
fallback_url="${MVNW_INSTALL_FALLBACK_URL:-https://archive.apache.org/dist/maven/maven-${version%%.*}/$version/binaries/$zip_name}"
dist_name="${zip_name%.zip}"
dist_name="${dist_name%-bin}"
maven_home="${MAVEN_USER_HOME:-$HOME/.m2}/wrapper/dists/$dist_name/$(hash_string "$distribution_url")"

tmp_dir="$(mktemp -d)"
trap 'rm -r -- "$tmp_dir"' EXIT
zip="$tmp_dir/$zip_name"

downloaded=false
for url in "$distribution_url" "$fallback_url"; do
  echo "Downloading $url"
  # --retry covers HTTP 408, 429, 500, 502, 503 and 504 with exponential backoff, and follows Retry-After.
  # The file check is needed: curl 8.23 exits 0 when --retry-max-time runs out.
  if ! curl --fail --location --silent --show-error --connect-timeout 30 --retry 10 \
    --retry-max-time "$retry_time" --output "$zip" "$url" || [ ! -f "$zip" ]; then
    echo "::warning::Download from $url failed"
  elif [ "$(sha256 "$zip")" = "$expected_sha256" ]; then
    downloaded=true
    break
  else
    echo "::warning::$url does not match distributionSha256Sum"
  fi
  rm -f -- "$zip"
done
if [ "$downloaded" != true ]; then
  echo "::error::Maven distribution download failed from every host"
  exit 1
fi

unzip -q "$zip" -d "$tmp_dir"
if [ ! -f "$tmp_dir/$dist_name/bin/mvn" ]; then
  echo "::error::$zip_name has no $dist_name/bin/mvn"
  exit 1
fi
# The wrapper records the URL it installed from
printf %s\\n "$distribution_url" >"$tmp_dir/$dist_name/mvnw.url"
mkdir -p -- "${maven_home%/*}"
mv -- "$tmp_dir/$dist_name" "$maven_home"

output="$(MVNW_VERBOSE=true ./mvnw -B --version)"
printf %s\\n "$output"
if ! grep -qF "found existing MAVEN_HOME at $maven_home" <<<"$output"; then
  echo "::error::./mvnw did not use the distribution installed at $maven_home"
  exit 1
fi
