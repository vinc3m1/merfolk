#!/usr/bin/env bash
# Runs the render-limits probe (swift/Bench/Budget.swift) on an iOS Simulator: the Swift core and the
# probe compiled together with -O for the simulator, and run with `simctl spawn`, so no app or test
# bundle is needed. docs/design/2026-12-01-render-limits.md.
#
#   tools/perf/budget/ios-sim.sh <device udid> <bundle.tsv> <out.tsv> [rounds] [label]
#   tools/perf/budget/ios-sim.sh <device udid> clocks
#
# The device must be booted. There are no Scale inputs on iOS (they live in Gate.swift, which is for
# macOS and Linux); the bundle's inputs are the same as everywhere else.
set -euo pipefail

udid=${1:?device udid}
root=$(cd "$(dirname "$0")/../../.." && pwd)
work=${TMPDIR:-/tmp}/merfolk-budget-ios
mkdir -p "$work"
sdk=$(xcrun --sdk iphonesimulator --show-sdk-path)

cat > "$work/main.swift" <<'EOF'
// The probe's entry point on the iOS Simulator (tools/perf/budget/ios-sim.sh).
if !Budget.main(Array(CommandLine.arguments.dropFirst())) {
    print("usage: probe budget <bundle> <out or -> [rounds] | probe clocks")
}
EOF
# One module, so the probe's `import MerfolkCore` is the module itself (a warning, not an error).
find "$root/swift/Sources/MerfolkCore" -name '*.swift' > "$work/sources.txt"
xcrun swiftc -target arm64-apple-ios16.0-simulator -sdk "$sdk" -O -wmo -swift-version 6 \
  -module-name MerfolkCore -package-name Merfolk \
  @"$work/sources.txt" "$root/swift/Bench/Budget.swift" "$work/main.swift" \
  -o "$work/probe" 2> >(grep -v "warning:" >&2 || true)

if [ "${2:-}" = clocks ]; then
  xcrun simctl spawn "$udid" "$work/probe" clocks
  exit 0
fi
bundle=${2:?bundle}
out=${3:?out}
rounds=${4:-3}
label=${5:-iOS Simulator $udid}
SIMCTL_CHILD_MERFOLK_PLATFORM="$label" xcrun simctl spawn "$udid" "$work/probe" budget "$bundle" "$out" "$rounds"
