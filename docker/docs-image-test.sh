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

# --- names ---

actual=$(DOCS_IMAGE_DATE=20261214 sh "$script" names 26.8.2 26.7.5 26.6.9 | tr '\n' ' ')
check "names: moving tag, immutable tag and annotation" \
    "moving=26.8 immutable=26.8.2-20261214 annotation=26.8.2,26.7.5,26.6.9 " "$actual"

actual=$(DOCS_IMAGE_DATE=20270105 sh "$script" names 27.0.0 26.8.2 26.7.5 | sed -n 1,2p | tr '\n' ' ')
check "names: a new major takes its own moving tag" "moving=27.0 immutable=27.0.0-20270105 " "$actual"

actual=$(sh "$script" names 26.8.2 | sed -n 2p | sed 's/[0-9]\{8\}$/DATE/')
check "names: the date defaults to today" "immutable=26.8.2-DATE" "$actual"

sh "$script" names > /dev/null 2>&1
check "names: no tag exits 1" "1" "$?"

# --- changed ---

sh "$script" changed 26.8.2,26.7.5,26.6.9 26.8.2,26.7.5,26.6.9
check "changed: an equal annotation skips the publish (exit 1)" "1" "$?"

sh "$script" changed 26.8.3,26.7.5,26.6.9 26.8.2,26.7.5,26.6.9
check "changed: a new patch publishes (exit 0)" "0" "$?"

sh "$script" changed 27.0.0,26.8.2,26.7.5 26.8.2,26.7.5,26.6.9
check "changed: a shifted window publishes (exit 0)" "0" "$?"

sh "$script" changed 26.8.2,26.7.5,26.6.9 ""
check "changed: no published image publishes (exit 0)" "0" "$?"

# --- context ---

work="$(mktemp -d)"
trap 'find "$work" -delete' EXIT

# A fake Keycloak repository: tags 1.0.0 and 1.1.0 with a docs folder, a root licence and a root file that must not be
# copied, and tag 0.9.0 with no docs folder
fake="$work/keycloak"
git init -q "$fake"
git -C "$fake" config uploadpack.allowFilter true
commit() { git -C "$fake" -c user.name=t -c user.email=t@t commit -q -m "$1"; }
printf 'licence\n' > "$fake/LICENSE.txt"
printf 'root\n' > "$fake/README.md"
git -C "$fake" add . && commit nodocs && git -C "$fake" tag 0.9.0
mkdir -p "$fake/docs/guide"
printf 'one\n' > "$fake/docs/guide/page.md"
git -C "$fake" add . && commit one && git -C "$fake" tag 1.0.0
printf 'two\n' > "$fake/docs/guide/page.md"
git -C "$fake" add . && commit two && git -C "$fake" tag 1.1.0

export KEYCLOAK_REPO_URL="file://$fake"
out="$work/image"
sh "$script" context "$out" 1.1.0 1.0.0 > "$work/context.log" 2>&1
check "context: succeeds for two tags" "0" "$?"
check "context: each tag folder holds the docs of that tag" "one two" \
    "$(cat "$out/content/1.0.0/docs/guide/page.md" "$out/content/1.1.0/docs/guide/page.md" | tr '\n' ' ' | sed 's/ $//')"
check "context: a tag folder holds only docs" "docs" "$(ls "$out/content/1.1.0")"
check "context: the licence is at the image root, once" "$out/content/LICENSE.txt" \
    "$(find "$out/content" -name LICENSE.txt)"
check "context: no git metadata in the image content" "0" "$(find "$out/content" -name '.git*' | wc -l | tr -d ' ')"
check "context: the Dockerfile copies the content onto scratch" "FROM scratch|COPY content/ /" \
    "$(grep -E '^(FROM|COPY)' "$out/Dockerfile" | tr '\n' '|' | sed 's/|$//')"

out=$(sh "$script" context "$work/missing-tag" 9.9.9 2>&1)
status=$?
check "context: a missing tag exits 1" "1" "$status"
case "$out" in
    *9.9.9*) check "context: a missing tag is named" "yes" "yes" ;;
    *) check "context: a missing tag is named" "a message with 9.9.9" "$out" ;;
esac

out=$(sh "$script" context "$work/no-docs" 0.9.0 2>&1)
status=$?
check "context: a tag without docs exits 1" "1" "$status"
case "$out" in
    *0.9.0*docs*) check "context: a tag without docs is named" "yes" "yes" ;;
    *) check "context: a tag without docs is named" "a message with 0.9.0 and docs" "$out" ;;
esac

out=$(sh "$script" context "$work/image" 1.0.0 2>&1)
status=$?
check "context: a non-empty directory is refused" "1" "$status"

echo
echo "$checks checks, $failures failed"
[ "$failures" -eq 0 ]
