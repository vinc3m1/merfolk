#!/usr/bin/env bash
# Runs the Kotlin render-limits probe (Budget.kt) on a desktop JVM directly (not through Gradle, so the
# process can be placed): as is, on the efficiency cores, or there beside busy loops, to see what a
# slower core and a loaded machine do to wall time, CPU time and work units.
# docs/design/2026-12-01-render-limits.md.
#
#   tools/perf/budget/jvm.sh <bundle.tsv> <out.tsv> [rounds] [label] [--background] [--busy N]
#
# --background  runs the JVM at background QoS (`taskpolicy -b`), which macOS keeps on the efficiency
#               cores at a low clock: a stand-in for a slower phone core.
# --busy N      starts N busy loops at normal priority for the length of the run (macOS), the way a
#               loaded CI runner or a busy app crowds out the render thread; they are stopped after.
set -euo pipefail

bundle=${1:?bundle}
out=${2:?out}
rounds=${3:-3}
label=${4:-jvm}
shift $(( $# < 4 ? $# : 4 ))
background=0
busy=0
while [ $# -gt 0 ]; do
  case "$1" in
    --background) background=1 ;;
    --busy) busy=$2; shift ;;
    *) echo "unknown option $1" >&2; exit 2 ;;
  esac
  shift
done

root=$(cd "$(dirname "$0")/../../.." && pwd)
# MERFOLK_BUDGET_NO_BUILD=1 skips the build (each.py runs this once per input).
[ "${MERFOLK_BUDGET_NO_BUILD:-}" = 1 ] || (cd "$root/kotlin" && ./gradlew -q :merfolk-core:classes :merfolk-core:benchClasses)
stdlib=$(find "$HOME/.gradle/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib" -name 'kotlin-stdlib-2.3.21.jar' | head -1)
cp="$root/kotlin/merfolk-core/build/classes/kotlin/main:$root/kotlin/merfolk-core/build/classes/kotlin/bench:$stdlib"

pids=()
cleanup() { for p in "${pids[@]:-}"; do [ -n "$p" ] && kill "$p" 2>/dev/null || true; done; }
trap cleanup EXIT
for _ in $(seq 1 "$busy"); do
  (while :; do :; done) &
  pids+=($!)
done
cmd=(java -Xss512k -Xmx2g "-Dmerfolk.platform=$label" -cp "$cp" com.makeramen.merfolk.core.bench.Bench budget "$bundle" "$out" "$rounds")
if [ "$background" = 1 ]; then
  taskpolicy -b "${cmd[@]}"
else
  "${cmd[@]}"
fi
