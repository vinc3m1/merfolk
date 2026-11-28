#!/bin/sh
# Swift code coverage reports (docs/testing.md, "Performance, size, coverage and mutation gates").
#
# MerfolkCore's coverage comes from `swift test --enable-code-coverage` on macOS (the unit and
# conformance tests); MerfolkUIKit's and MerfolkSwiftUI's from the iOS Simulator test run, if its
# result bundle is given (they compile empty on macOS). Writes to the output directory:
#
#   core.json          llvm-cov export of the macOS run (SwiftPM's own export)
#   core-html/         llvm-cov's HTML report of swift/Sources
#   uikit.json         xccov's report of the simulator run (with --xcresult)
#   table.md           the per-family table (tools/coverage/coverage-table.py)
#
# Usage, from anywhere (macOS with Xcode):
#   tools/coverage/swift-coverage.sh [--run] [--xcresult <bundle>] <output dir>
# --run runs `swift test --enable-code-coverage` first; without it the last such run is used.
set -eu
root=$(cd "$(dirname "$0")/../.." && pwd)

usage() {
    echo "usage: tools/coverage/swift-coverage.sh [--run] [--xcresult <bundle>] <output dir>" >&2
    exit 2
}
run=false
xcresult=''
while [ "$#" -gt 1 ]; do
    case "$1" in
        --run) run=true; shift ;;
        --xcresult) [ "$#" -gt 2 ] || usage; xcresult=$2; shift 2 ;;
        *) usage ;;
    esac
done
[ "$#" -eq 1 ] || usage
out=$1
case "$out" in --*) usage ;; esac

cd "$root"
if [ "$run" = true ]; then
    swift test --enable-code-coverage
fi
export_json=$(swift test --show-codecov-path)
[ -f "$export_json" ] || { echo "swift-coverage: $export_json is missing; run swift test --enable-code-coverage first" >&2; exit 1; }
profdata="$(dirname "$export_json")/default.profdata"
# The test bundle is MerfolkCoreTests.xctest with SwiftPM's newer build system and
# MerfolkPackageTests.xctest (all test targets in one) with the older one, which Xcode 26 uses.
bin=$(swift build --show-bin-path)
binary=''
for name in MerfolkCoreTests MerfolkPackageTests; do
    if [ -f "$bin/$name.xctest/Contents/MacOS/$name" ]; then
        binary="$bin/$name.xctest/Contents/MacOS/$name"
        break
    fi
done
[ -n "$binary" ] || { echo "swift-coverage: no test bundle in $bin" >&2; exit 1; }

mkdir -p "$out"
cp "$export_json" "$out/core.json"
xcrun llvm-cov show -format=html -output-dir "$out/core-html" -instr-profile "$profdata" "$binary" swift/Sources > /dev/null
set -- --swift "$out/core.json"
if [ -n "$xcresult" ]; then
    xcrun xccov view --report --json "$xcresult" > "$out/uikit.json"
    set -- "$@" --xccov "$out/uikit.json"
fi
python3 -I tools/coverage/coverage-table.py "$@" > "$out/table.md"
cat "$out/table.md"
