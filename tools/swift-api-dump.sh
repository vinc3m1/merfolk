#!/bin/sh
# Writes the public interface of MerfolkCore, MerfolkUIKit and MerfolkSwiftUI to swift/api/, so API
# changes show up in review (the Swift side of kotlin/*/api/*.api).
#
# Each file is the module's .private.swiftinterface for the iOS Simulator (arm64), built with
# library evolution: every public declaration, with the preview tier marked @_spi(Preview).
# `package` declarations (the internal tier) are not in it. The compiler-version header is dropped.
#
# The text comes from the Swift compiler and the SDK, so another Xcode can change it without an API
# change. swift/api/TOOLCHAIN records the Xcode and Swift that made the files. --check first looks
# for that Xcode (the selected one, else /Applications/Xcode_<version>.app or Xcode-<version>.app,
# as on GitHub's macOS runners) and builds with it. If it is not installed, --check warns and skips
# the comparison rather than report a toolchain change as an API change. To move to a new Xcode,
# rerun this script with --write under it and commit swift/api/ (TOOLCHAIN included).
#
# Usage, from anywhere (macOS with Xcode):
#   tools/swift-api-dump.sh --write   rewrites swift/api/
#   tools/swift-api-dump.sh --check   fails, with a diff, if swift/api/ is out of date (CI)
# Anything else (no argument, a typo, extra arguments) prints this usage and changes nothing.
set -eu
root=$(cd "$(dirname "$0")/.." && pwd)

usage() {
    echo "usage: tools/swift-api-dump.sh --write | --check" >&2
    exit 2
}
[ "$#" -eq 1 ] || usage
case "$1" in
    --write | --check) mode=$1 ;;
    *) usage ;;
esac
derived="$root/.build/api-dump"
out="$root/swift/api"
modules='MerfolkCore MerfolkUIKit MerfolkSwiftUI'

# Prints the Xcode version, its build and the Swift compiler version of the selected toolchain
# (DEVELOPER_DIR, else xcode-select), one per line; empty if there is no Xcode there.
toolchain() {
    xcodebuild -version 2>/dev/null || return 0
    xcrun swift --version 2>&1 | sed -n 's/.*\(Apple Swift version .*\)/\1/p' | head -n 1
}

warn() {
    if [ "${GITHUB_ACTIONS:-}" = true ]; then
        echo "::warning title=swift-api-dump::$1"
    fi
    echo "swift-api-dump: $1" >&2
}

cd "$root"
if [ "$mode" = "--check" ] && [ -f "$out/TOOLCHAIN" ]; then
    want=$(cat "$out/TOOLCHAIN")
    have=$(toolchain)
    if [ "$have" != "$want" ]; then
        version=$(echo "$want" | sed -n '1s/^Xcode //p')
        found=''
        for app in "/Applications/Xcode_$version.app" "/Applications/Xcode-$version.app"; do
            if [ -d "$app" ] && [ "$(DEVELOPER_DIR="$app/Contents/Developer" toolchain)" = "$want" ]; then
                found="$app/Contents/Developer"
                break
            fi
        done
        if [ -z "$found" ]; then
            warn "swift/api/ was made with $(echo "$want" | tr '\n' ' ')but this is $(echo "$have" | tr '\n' ' ')and Xcode $version is not installed. Skipping the comparison, since the interface text depends on the toolchain. Run it with Xcode $version, or regenerate swift/api/ with tools/swift-api-dump.sh --write under this Xcode and commit it."
            exit 0
        fi
        echo "swift-api-dump: using $found (matches swift/api/TOOLCHAIN)"
        DEVELOPER_DIR=$found
        export DEVELOPER_DIR
    fi
fi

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
toolchain > "$tmp/TOOLCHAIN"

if [ "$mode" = "--check" ]; then
    if ! diff -ru "$out" "$tmp"; then
        echo "swift-api-dump: swift/api/ is out of date (built with: $(tr '\n' ' ' < "$tmp/TOOLCHAIN")). Run tools/swift-api-dump.sh --write and commit the result." >&2
        exit 1
    fi
    echo "swift-api-dump: swift/api/ is up to date."
else
    mkdir -p "$out"
    for module in $modules; do
        cp "$tmp/$module.swiftinterface" "$out/$module.swiftinterface"
    done
    cp "$tmp/TOOLCHAIN" "$out/TOOLCHAIN"
    echo "swift-api-dump: wrote $out"
fi
