#!/bin/sh
# Writes the public interface of MerfolkCore, MerfolkUIKit and MerfolkSwiftUI to swift/api/, so API
# changes show up in review (the Swift side of kotlin/*/api/*.api).
#
# Each file is the module's .private.swiftinterface for the iOS Simulator (arm64), built with
# library evolution: every public declaration, with the preview tier marked @_spi(Preview).
# `package` declarations (the internal tier) are not in it. The compiler-version header is dropped.
#
# The text comes from the Swift compiler, so a new Xcode can change it without an API change; then
# rerun this script and commit the result.
#
# Usage, from anywhere (macOS with Xcode):
#   tools/swift-api-dump.sh           rewrites swift/api/
#   tools/swift-api-dump.sh --check   fails, with a diff, if swift/api/ is out of date (CI)
set -eu
root=$(cd "$(dirname "$0")/.." && pwd)
mode=${1:-write}
derived="$root/.build/api-dump"
out="$root/swift/api"
modules='MerfolkCore MerfolkUIKit MerfolkSwiftUI'

cd "$root"
xcodebuild build \
    -scheme Merfolk-Package \
    -destination 'generic/platform=iOS Simulator' \
    -derivedDataPath "$derived" \
    BUILD_LIBRARY_FOR_DISTRIBUTION=YES \
    ARCHS=arm64 ONLY_ACTIVE_ARCH=NO \
    -quiet

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
for module in $modules; do
    interface="$derived/Build/Products/Debug-iphonesimulator/$module.swiftmodule/arm64-apple-ios-simulator.private.swiftinterface"
    if [ ! -f "$interface" ]; then
        echo "swift-api-dump: no interface for $module at $interface" >&2
        exit 1
    fi
    grep -v '^// swift-' "$interface" > "$tmp/$module.swiftinterface"
done

if [ "$mode" = "--check" ]; then
    if ! diff -ru "$out" "$tmp"; then
        echo "swift-api-dump: swift/api/ is out of date. Run tools/swift-api-dump.sh and commit the result." >&2
        exit 1
    fi
    echo "swift-api-dump: swift/api/ is up to date."
else
    mkdir -p "$out"
    for module in $modules; do
        cp "$tmp/$module.swiftinterface" "$out/$module.swiftinterface"
    done
    echo "swift-api-dump: wrote $out"
fi
