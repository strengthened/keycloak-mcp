#!/bin/sh
# Tests docker/docs-image.sh with plain shell, no network and no Docker. The workflow runs it.
#
#   sh docker/docs-image-test.sh
#
#   DOCS_IMAGE_SH   script under test (default: docs-image.sh next to this file); the mutation checks point it at a
#                   broken copy
set -u

here="$(cd "$(dirname "$0")" && pwd)"
script="${DOCS_IMAGE_SH:-$here/docs-image.sh}"
failures=0
checks=0

fail() {
    failures=$((failures + 1))
    echo "FAIL $1" >&2
    [ -z "${2:-}" ] || printf '  expected: %s\n  actual:   %s\n' "$2" "${3:-}" >&2
}

# check <name> <expected> <actual>
check() {
    checks=$((checks + 1))
    if [ "$2" = "$3" ]; then
        echo "ok   $1"
    else
        fail "$1" "$2" "$3"
    fi
}

# ls_remote turns tag names on stdin into the lines of git ls-remote --tags --refs
ls_remote() {
    while read -r name; do
        printf '0000000000000000000000000000000000000000\trefs/tags/%s\n' "$name"
    done
}

# The tail of the keycloak/keycloak tag list probed on 2026-12-14, with its non-release tags
probed_tags() {
    cat <<'EOF'
26.5.4
26.5.5
26.5.6
26.5.7
26.6.0
26.6.1
26.6.2
26.6.3
26.6.4
26.6.5
26.6.6
26.6.7
26.6.8
26.6.9
26.6.9-redhat2
26.7.0
26.7.1
26.7.2
26.7.3
26.7.4
26.7.5
26.8.0
26.8.1
26.8.2
nightly
EOF
}

# --- tags ---

actual=$(probed_tags | ls_remote | sh "$script" tags | tr '\n' ' ')
check "tags: the probed list gives the latest patch of three minors, newest first" \
    "26.8.2 26.7.5 26.6.9 " "$actual"

actual=$(probed_tags | ls_remote | sh "$script" tags 2 | tr '\n' ' ')
check "tags: the count argument sets the window" "26.8.2 26.7.5 " "$actual"

actual=$(printf '26.9.0\n26.10.0\n26.10.1\n26.2.4\n' | ls_remote | sh "$script" tags | tr '\n' ' ')
check "tags: sorting is numeric, 26.10 comes after 26.9" "26.10.1 26.9.0 26.2.4 " "$actual"

actual=$(printf '26.8.2\n27.0.0\n26.7.5\n26.6.9\n' | ls_remote | sh "$script" tags | tr '\n' ' ')
check "tags: a new major is ordered by version" "27.0.0 26.8.2 26.7.5 " "$actual"

actual=$(printf '26.8.2\n26.8.1\n' | ls_remote | sh "$script" tags | tr '\n' ' ')
check "tags: fewer minors than the window prints what exists" "26.8.2 " "$actual"

actual=$(printf '26.8.0-rc1\n26.8.0.CR1\n26.8.1-redhat2\nnightly\nv26.8.2\n26.8.3\n' | ls_remote | sh "$script" tags \
    | tr '\n' ' ')
check "tags: only major.minor.patch counts" "26.8.3 " "$actual"

out=$(printf 'nightly\n' | ls_remote | sh "$script" tags 2>&1)
status=$?
check "tags: no release tag exits 1" "1" "$status"
case "$out" in
    *"no release tag"*) check "tags: no release tag says so" "yes" "yes" ;;
    *) check "tags: no release tag says so" "a message with 'no release tag'" "$out" ;;
esac

out=$(probed_tags | ls_remote | sh "$script" tags 0 2>&1)
status=$?
check "tags: a window of zero is refused" "1" "$status"

echo
echo "$checks checks, $failures failed"
[ "$failures" -eq 0 ]
