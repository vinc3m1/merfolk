#!/bin/sh
# The iOS half of the size gate (docs/testing.md, "Performance, size, coverage and mutation gates"):
# how much an app's executable grows when it uses MerfolkCore, MerfolkUIKit or MerfolkSwiftUI, in a
# Release build for iOS devices (arm64), against tools/size/ios.tsv.
#
# Each probe in tools/size/probe/ is linked the way Xcode links an app's Release build (optimised,
# whole module, dead code stripped, local symbols stripped) against the package's Release objects;
# a probe's size is its stripped executable minus the Empty probe's, which uses UIKit and SwiftUI and
# nothing of merfolk. The objects come from
#
#   xcodebuild build -scheme Merfolk-Package -configuration Release -destination 'generic/platform=iOS' \
#       CLANG_COVERAGE_MAPPING=NO
#
# which this script runs into .build/xcode-size unless --products names an existing
# Build/Products/Release-iphoneos directory (a CI job that already made such a build can pass it).
# CLANG_COVERAGE_MAPPING=NO matters: xcodebuild builds the package's scheme with code coverage
# instrumentation otherwise (about 1.9 MB more in MerfolkCore.o), which an app's own scheme does not.
#
# The sizes depend on the compiler, so ios.tsv records the Xcode that made it. With another Xcode the
# check still runs, with a wider margin, and warns.
#
# Usage, from anywhere (macOS with Xcode):
#   tools/size/ios-size.sh --check  [--products DIR]   fails if a module grew past the margin (CI)
#   tools/size/ios-size.sh --update [--products DIR]   rewrites tools/size/ios.tsv
# MERFOLK_SIZE_OUT=<dir> also writes the measured table there.
set -eu
root=$(cd "$(dirname "$0")/../.." && pwd)

usage() {
    echo "usage: tools/size/ios-size.sh --check | --update [--products DIR]" >&2
    exit 2
}
[ "$#" -ge 1 ] || usage
case "$1" in
    --check | --update) mode=$1 ;;
    *) usage ;;
esac
shift
products=''
if [ "$#" -gt 0 ]; then
    [ "$#" -eq 2 ] && [ "$1" = "--products" ] || usage
    products=$2
fi

cd "$root"
if [ -z "$products" ]; then
    xcodebuild build -scheme Merfolk-Package -configuration Release -destination 'generic/platform=iOS' \
        -derivedDataPath .build/xcode-size CLANG_COVERAGE_MAPPING=NO -quiet
    products="$root/.build/xcode-size/Build/Products/Release-iphoneos"
fi
for module in MerfolkCore MerfolkUIKit MerfolkSwiftUI; do
    [ -f "$products/$module.o" ] || { echo "ios-size: $products/$module.o is missing" >&2; exit 1; }
    if xcrun size -m "$products/$module.o" | grep -q __llvm_prf; then
        echo "ios-size: $products/$module.o has coverage instrumentation; build it with CLANG_COVERAGE_MAPPING=NO" >&2
        exit 1
    fi
done

work="$root/.build/size-probe"
rm -rf "$work"
mkdir -p "$work"
sdk=$(xcrun --sdk iphoneos --show-sdk-path)
# Each probe links only the objects of the module it imports and that module's dependencies, as Xcode
# links an app's package dependencies.
link() {
    probe=$1
    shift
    objects=''
    for module in "$@"; do objects="$objects $products/$module.o"; done
    # shellcheck disable=SC2086 # $objects is a list of paths without spaces in them on purpose
    xcrun --sdk iphoneos swiftc -target arm64-apple-ios16.0 -sdk "$sdk" -O -wmo -parse-as-library \
        -I "$products" "tools/size/probe/$probe.swift" $objects \
        -Xlinker -dead_strip -o "$work/$probe"
    xcrun strip -x "$work/$probe"
}
link Empty
link Core MerfolkCore
link UIKitView MerfolkCore MerfolkUIKit
link SwiftUIView MerfolkCore MerfolkUIKit MerfolkSwiftUI

bytes() { wc -c < "$work/$1" | tr -d ' '; }
empty=$(bytes Empty)
toolchain=$(xcodebuild -version | head -n 1)
measured="$work/ios.tsv"
{
    echo "# Bytes an iOS app's Release executable (arm64, stripped) grows by with each module (tools/size/ios-size.sh)."
    echo "toolchain	$toolchain"
    echo "MerfolkCore	$(($(bytes Core) - empty))"
    echo "MerfolkCore+MerfolkUIKit	$(($(bytes UIKitView) - empty))"
    echo "MerfolkCore+MerfolkUIKit+MerfolkSwiftUI	$(($(bytes SwiftUIView) - empty))"
} > "$measured"
if [ -n "${MERFOLK_SIZE_OUT:-}" ]; then
    mkdir -p "$MERFOLK_SIZE_OUT"
    cp "$measured" "$MERFOLK_SIZE_OUT/ios.tsv"
fi

if [ "$mode" = "--update" ]; then
    cp "$measured" tools/size/ios.tsv
    cat tools/size/ios.tsv
    exit 0
fi
exec python3 -I "$root/tools/size/compare.py" tools/size/ios.tsv "$measured" "tools/size/ios-size.sh --update"
