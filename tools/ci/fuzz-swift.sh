#!/bin/sh
# Fuzzes MerfolkCore with MerfolkFuzz (macOS or Linux; tools/fuzz/README.md), both targets for SECONDS in all,
# then triages every finding. CI's fuzz smoke (30 s) and the nightly run use it.
#
#   tools/ci/fuzz-swift.sh SECONDS [--self-test] [--coverage]
#
# --self-test  first checks the harness: a child that traps must be caught and its input saved.
# --coverage   builds with Address Sanitizer and edge coverage (slower, coverage-guided: the corpus
#              in .build/fuzz-ci/corpus grows, and the nightly run caches it); otherwise a release
#              build without coverage, the fastest.
#
# A crash is always a real finding. A failed check or a hang is run again with --repro (the release
# build) up to three times: one that passes once is at the 2 s bound or was the machine, listed but
# not failing (the known Gantt chart with an 8,000,005-day task takes 2.0 to 2.2 s); one that fails
# every time is real and fails this script.
set -eu
root=$(cd "$(dirname "$0")/../.." && pwd)
seconds=${1:?usage: tools/ci/fuzz-swift.sh SECONDS [--self-test] [--coverage]}
shift
self_test=false
coverage=false
for arg in "$@"; do
    case "$arg" in
        --self-test) self_test=true ;;
        --coverage) coverage=true ;;
        *)
            echo "unknown option $arg" >&2
            exit 2
            ;;
    esac
done
cd "$root"
# A trapping child (the self-test traps on purpose) must not leave a core file in the checkout.
ulimit -c 0 2> /dev/null || true
out="$root/.build/fuzz-ci"

# The plain release build: the fuzzer without --coverage, and the --repro triage always (Address
# Sanitizer makes a run several times slower, so its timings say nothing about the 2 s bound).
swift build -c release --product MerfolkFuzz -Xswiftc -enforce-exclusivity=checked
repro=.build/release/MerfolkFuzz
bin=$repro
if [ "$coverage" = true ]; then
    swift build -c release --product MerfolkFuzz --sanitize=address \
        -Xswiftc -sanitize-coverage=edge,trace-pc-guard -Xswiftc -enforce-exclusivity=checked --build-path .build/fuzz-cov
    bin=.build/fuzz-cov/release/MerfolkFuzz
    # Linux's Address Sanitizer also checks for leaks when a process exits (macOS's does not); the
    # fuzzer's children exit with what they allocated still live, which is not a finding.
    ASAN_OPTIONS="detect_leaks=0${ASAN_OPTIONS:+:$ASAN_OPTIONS}"
    export ASAN_OPTIONS
fi

if [ "$self_test" = true ]; then
    st="$root/.build/fuzz-self-test"
    rm -rf "$st"
    if "$bin" --seconds 10 --self-test crash --out "$st" > "$st.log" 2>&1; then
        cat "$st.log"
        echo "fuzz-swift: the self-test's crash was not reported (exit 0)" >&2
        exit 1
    fi
    if ! ls "$st"/findings/crash-* > /dev/null 2>&1; then
        cat "$st.log"
        echo "fuzz-swift: the self-test's crash was not saved under $st/findings" >&2
        exit 1
    fi
    echo "fuzz-swift: self-test ok (a trapping child was caught and its input saved)"
fi

rm -rf "$out/findings" "$out/current.input"
# Exit 1 means something was found; the triage below decides what counts.
"$bin" --seconds "$seconds" --out "$out" || true

real=0
spurious=0
report=''
for reason in "$out"/findings/*.txt; do
    [ -f "$reason" ] || continue
    base=${reason%.txt}
    name=$(basename "$base")
    case "$name" in
        crash-*)
            real=$((real + 1))
            report="$report
- $name: crash ($(head -n 1 "$reason"))"
            continue
            ;;
    esac
    passed=false
    for _ in 1 2 3; do
        if "$repro" --repro "$base.mmd" > "$base.repro.log" 2>&1; then
            passed=true
            break
        fi
    done
    if [ "$passed" = true ]; then
        spurious=$((spurious + 1))
        report="$report
- $name: passes on --repro at least once (at the bound, or load; $(head -n 1 "$reason"))"
    else
        real=$((real + 1))
        report="$report
- $name: **fails on --repro three times** ($(head -n 1 "$reason"))"
        sed -n '1,40p' "$base.repro.log"
    fi
done

summary="### Swift fuzzing ($seconds s, $([ "$coverage" = true ] && echo 'ASan and coverage' || echo 'release'))
$real real finding(s), $spurious that pass on --repro.$report"
echo "$summary"
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then echo "$summary" >> "$GITHUB_STEP_SUMMARY"; fi
if [ "$real" -gt 0 ]; then
    if [ "${GITHUB_ACTIONS:-}" = true ]; then echo "::error title=fuzz-swift::$real real finding(s); see the findings artifact"; fi
    exit 1
fi
if [ "$spurious" -gt 0 ] && [ "${GITHUB_ACTIONS:-}" = true ]; then
    echo "::warning title=fuzz-swift::$spurious finding(s) that pass on --repro"
fi
