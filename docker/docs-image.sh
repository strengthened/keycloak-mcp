#!/bin/sh
# Helpers of the docs image workflow (.github/workflows/docs-image.yml), which publishes the Keycloak docs of the
# newest Keycloak minors as an OCI image for air-gapped clusters. Tested by docker/docs-image-test.sh.
#
#   git ls-remote --tags --refs https://github.com/keycloak/keycloak.git | docker/docs-image.sh tags [count]
#
# tags: reads git ls-remote output on stdin and prints the latest patch release of each of the newest <count>
#       minors (default 3), newest first, one per line. Only major.minor.patch tags count: nightly, -redhat and
#       release candidates are ignored. Exits 1 when no tag is left.
#
#   docker/docs-image.sh context <dir> <tag>...
#
# context: builds the Docker build context of the image in the empty directory <dir>: content/<tag>/docs/ for each
#          tag (a sparse clone of the Keycloak repository, KEYCLOAK_REPO_URL, default
#          https://github.com/keycloak/keycloak.git), content/LICENSE.txt once, and a Dockerfile. The clones stay in
#          <dir>/work, outside the image. Exits 1 when a tag or its docs folder is missing, or <dir> is not empty.
set -eu

tags() {
    count="${1:-3}"
    case "$count" in
        '' | *[!0-9]* | 0) echo "docs-image.sh: the count must be a positive integer, got '$count'" >&2; exit 1 ;;
    esac
    list=$(sed -n 's#^.*refs/tags/\([0-9][0-9]*\.[0-9][0-9]*\.[0-9][0-9]*\)$#\1#p' \
        | sort -t. -k1,1nr -k2,2nr -k3,3nr \
        | awk -F. -v n="$count" '!seen[$1 "." $2]++ && c < n { print; c++ }')
    if [ -z "$list" ]; then
        echo "docs-image.sh: no release tag in the input" >&2
        exit 1
    fi
    printf '%s\n' "$list"
}

context() {
    if [ $# -lt 2 ]; then
        echo "usage: docs-image.sh context <dir> <tag>..." >&2
        exit 1
    fi
    dir=$1
    shift
    if [ -d "$dir" ] && [ -n "$(ls -A "$dir")" ]; then
        echo "docs-image.sh: $dir is not empty" >&2
        exit 1
    fi
    url="${KEYCLOAK_REPO_URL:-https://github.com/keycloak/keycloak.git}"
    mkdir -p "$dir/content"
    first=""
    for tag in "$@"; do
        clone="$dir/work/$tag"
        if ! git -c advice.detachedHead=false clone --quiet --depth 1 --branch "$tag" --filter=blob:none --sparse "$url" "$clone"; then
            echo "docs-image.sh: cannot clone tag $tag from $url" >&2
            exit 1
        fi
        git -C "$clone" sparse-checkout set docs
        if [ ! -d "$clone/docs" ]; then
            echo "docs-image.sh: tag $tag has no docs folder" >&2
            exit 1
        fi
        mkdir -p "$dir/content/$tag"
        cp -R "$clone/docs" "$dir/content/$tag/docs"
        [ -n "$first" ] || first=$clone
    done
    cp "$first/LICENSE.txt" "$dir/content/LICENSE.txt"
    cat > "$dir/Dockerfile" <<'EOF'
FROM scratch
LABEL org.opencontainers.image.source="https://github.com/strengthened/keycloak-mcp"
LABEL org.opencontainers.image.description="Keycloak documentation for keycloak-mcp in air-gapped clusters"
LABEL org.opencontainers.image.licenses="Apache-2.0"
COPY content/ /
EOF
}

command="${1:-}"
[ $# -eq 0 ] || shift
case "$command" in
    tags) tags "$@" ;;
    context) context "$@" ;;
    *) echo "usage: docs-image.sh tags [count] | context <dir> <tag>..." >&2; exit 1 ;;
esac
