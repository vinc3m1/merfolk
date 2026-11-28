#!/bin/sh
# Runs a fixture regenerator and fails if it changed anything: the corpus must be exactly what the
# implementation writes (the runners compare decimals with a tolerance; the regenerator writes them
# byte for byte, and keeps the Mermaid oracle's pendingIn markers in step).
#
#   tools/ci/regen-clean.sh kotlin   ./gradlew :merfolk-core:regenFixtures (from kotlin/)
#   tools/ci/regen-clean.sh swift    MERFOLK_REGEN_FIXTURES=1 swift test --filter ConformanceTests
#
# MERFOLK_FAMILIES scopes it as it scopes the runners. Run it on a clean checkout: it compares the
# whole tree with git, so an edit you have not committed shows up as a failure.
set -eu
root=$(cd "$(dirname "$0")/../.." && pwd)
cd "$root"

case "${1:-}" in
    kotlin) (cd kotlin && ./gradlew :merfolk-core:regenFixtures --console=plain) ;;
    swift) MERFOLK_REGEN_FIXTURES=1 swift test --filter ConformanceTests ;;
    *)
        echo "usage: tools/ci/regen-clean.sh kotlin|swift" >&2
        exit 2
        ;;
esac

changed=$(git status --porcelain --untracked-files=all -- conformance)
if [ -n "$changed" ]; then
    echo "$changed"
    git --no-pager diff --stat -- conformance
    git --no-pager diff -- conformance | head -n 200
    msg="the $1 regenerator changed the corpus (above): an expected file is not byte for byte what $1 writes, or a pendingIn marker is stale. Regenerate, review the diff, and commit it."
    if [ "${GITHUB_ACTIONS:-}" = true ]; then echo "::error title=regenerator::$msg"; fi
    echo "regen-clean: $msg" >&2
    exit 1
fi
echo "regen-clean: the $1 regenerator left conformance/ unchanged."
