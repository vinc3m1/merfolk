#!/bin/sh
# Fuzzes merfolk-core with Jazzer, both targets for SECONDS each, then triages every finding
# (tools/fuzz/README.md). CI's fuzz smoke (15 s) and the nightly run (600 s) use it.
#
#   tools/ci/fuzz-kotlin.sh SECONDS
#
# Jazzer's instrumentation makes the core about ten times slower, so its 20 s timeout and the checks'
# 2 s bound fire on inputs that are fine without it. Each finding is therefore run again through the
# same checks without instrumentation (./gradlew :merfolk-core:fuzzRepro; a structured finding is
# first turned into its source; fuzzRepro runs it three times): one that passes is listed as
# instrumentation-only, one that is over the 2 s bound in some rounds only is listed as at the bound
# (the known Gantt chart with an 8,000,005-day task is one), and neither fails this script; one that
# fails otherwise is a real finding and fails it. The corpus Jazzer grows stays in
# kotlin/merfolk-core/build/fuzz/corpus (the nightly run caches it), findings in .../build/fuzz/findings.
set -eu
root=$(cd "$(dirname "$0")/../.." && pwd)
seconds=${1:?usage: tools/ci/fuzz-kotlin.sh SECONDS}
cd "$root/kotlin"
findings="$root/kotlin/merfolk-core/build/fuzz/findings"
rm -rf "$findings"

for target in raw structured; do
    echo "fuzz-kotlin: $target for $seconds s"
    # Jazzer exits non-zero when it finds something; the triage below decides.
    ./gradlew :merfolk-core:fuzz -Pfuzz.target=$target -Pfuzz.seconds="$seconds" --console=plain || true
done

real=0
spurious=0
report=''
for target in raw structured; do
    [ -d "$findings/$target" ] || continue
    for f in "$findings/$target"/crash-* "$findings/$target"/timeout-* "$findings/$target"/slow-unit-* "$findings/$target"/oom-* "$findings/$target"/leak-*; do
        [ -f "$f" ] || continue
        case "$f" in *.mmd | *.log) continue ;; esac
        source=$f
        if [ "$target" = structured ]; then
            source="$f.mmd"
            ./gradlew :merfolk-core:fuzz -Pfuzz.target=structured -Pfuzz.input="$f" -Pfuzz.sourceOut="$source" --console=plain > "$f.replay.log" 2>&1 || true
        fi
        if [ -f "$source" ] && ./gradlew :merfolk-core:fuzzRepro -Pfuzz.input="$source" --console=plain > "$f.repro.log" 2>&1; then
            spurious=$((spurious + 1))
            report="$report
- $target $(basename "$f"): passes without instrumentation (instrumentation-only; $(grep -m1 'round 1' "$f.repro.log" | sed 's/^ *//'))"
        elif [ -f "$f.repro.log" ] && grep -q 'round [0-9]: ok' "$f.repro.log" &&
            [ "$(grep -A1 'FINDING after' "$f.repro.log" | grep -c '^one run took')" -eq "$(grep -c 'FINDING after' "$f.repro.log")" ]; then
            # Over the 2 s bound in some rounds and under it in others: an input at the edge of the
            # bound, reported (the run summary lists it) but not a failure.
            spurious=$((spurious + 1))
            report="$report
- $target $(basename "$f"): at the 2 s bound without instrumentation ($(grep 'round [0-9]:' "$f.repro.log" | sed 's/^ *//' | tr '\n' ' '))"
        else
            real=$((real + 1))
            report="$report
- $target $(basename "$f"): **fails without instrumentation too**"
            [ -f "$f.repro.log" ] && sed -n '1,40p' "$f.repro.log"
        fi
    done
done

summary="### Kotlin fuzzing ($seconds s per target)
$real real finding(s), $spurious only under instrumentation or at the 2 s bound.$report"
echo "$summary"
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then echo "$summary" >> "$GITHUB_STEP_SUMMARY"; fi
if [ "$real" -gt 0 ]; then
    if [ "${GITHUB_ACTIONS:-}" = true ]; then echo "::error title=fuzz-kotlin::$real finding(s) that fail without instrumentation; see the findings artifact"; fi
    exit 1
fi
if [ "$spurious" -gt 0 ] && [ "${GITHUB_ACTIONS:-}" = true ]; then
    echo "::warning title=fuzz-kotlin::$spurious finding(s) only under Jazzer's instrumentation or at the 2 s bound; see the run summary"
fi
