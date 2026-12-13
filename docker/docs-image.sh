#!/bin/sh
# Helpers of the docs image workflow (.github/workflows/docs-image.yml), which publishes the Keycloak docs of the
# newest Keycloak minors as an OCI image for air-gapped clusters. Tested by docker/docs-image-test.sh.
#
#   git ls-remote --tags --refs https://github.com/keycloak/keycloak.git | docker/docs-image.sh tags [count]
#
# tags: reads git ls-remote output on stdin and prints the latest patch release of each of the newest <count>
#       minors (default 3), newest first, one per line. Only major.minor.patch tags count: nightly, -redhat and
#       release candidates are ignored. Exits 1 when no tag is left.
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

command="${1:-}"
[ $# -eq 0 ] || shift
case "$command" in
    tags) tags "$@" ;;
    *) echo "usage: docs-image.sh tags [count]" >&2; exit 1 ;;
esac
