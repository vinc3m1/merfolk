#!/bin/sh
# Writes the public interface of MerfolkCore, MerfolkUIKit and MerfolkSwiftUI to swift/api/, so API
# changes show up in review (the Swift side of kotlin/*/api/*.api).
#
# Each file is the module's .private.swiftinterface for the iOS Simulator (arm64), built with
# library evolution: every public declaration, with the preview tier marked @_spi(Preview).
# `package` declarations (the internal tier) are not in it. The compiler-version header is dropped.
#
# The text comes from the Swift compiler and the SDK, so another Xcode can change it without an API
# change. swift/api/TOOLCHAIN records the Xcode and Swift that made the files. --check compares:
#
#   1. Exactly, with that Xcode: the selected one, else /Applications/Xcode_<version>.app or
#      Xcode-<version>.app (as on GitHub's macOS runners).
#   2. Otherwise with the Xcode it has, in a normalised form (normalise() below: no import lines, one
#      spelling of module-qualified names (Swift 6.4 writes Swift::String, 6.3 Swift.String), no
#      @objc on deinit), which takes away what toolchains and platforms were seen to change.
#   3. If the normalised forms still differ and --base REV is given (CI passes the pull request's
#      merge base, or the commit before a push), it builds REV with the same Xcode. The same interface
#      at REV and here means this change did not touch the API and the difference is the toolchain's:
#      a warning, not a failure. A different one means the API changed: the check passes only if
#      swift/api/ changed since REV in the same way (the same declarations added and removed, after
#      normalising).
#
# On Linux (no Xcode; CI's Swift core job) --check compares MerfolkCore only, built with `swift build`
# and library evolution, in the normalised form: MerfolkUIKit and MerfolkSwiftUI need UIKit.
#
# To move to a new Xcode, rerun this script with --write under it and commit swift/api/ (TOOLCHAIN
# included).
#
# Usage, from anywhere:
#   tools/swift-api-dump.sh --write               rewrites swift/api/ (macOS with Xcode)
#   tools/swift-api-dump.sh --check [--base REV]  fails, with a diff, if swift/api/ is out of date (CI)
# Anything else (no argument, a typo, extra arguments) prints this usage and changes nothing.
set -eu
root=$(cd "$(dirname "$0")/.." && pwd)

usage() {
    echo "usage: tools/swift-api-dump.sh --write | --check [--base REV]" >&2
    exit 2
}
mode=''
base=''
while [ "$#" -gt 0 ]; do
    case "$1" in
        --write | --check)
            [ -z "$mode" ] || usage
            mode=$1
            ;;
        --base)
            [ "$#" -ge 2 ] && [ -n "$2" ] || usage
            base=$2
            shift
            ;;
        *) usage ;;
    esac
    shift
done
[ -n "$mode" ] || usage
[ "$mode" = "--check" ] || [ -z "$base" ] || usage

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

fail() {
    if [ "${GITHUB_ACTIONS:-}" = true ]; then
        echo "::error title=swift-api-dump::$1"
    fi
    echo "swift-api-dump: $1" >&2
    exit 1
}

# The interface text with what toolchains and platforms change taken out (see the header).
normalise() {
    sed -E \
        -e '/^import /d' \
        -e 's/\.[A-Za-z_][A-Za-z0-9_]*::/./g' \
        -e 's/::/./g' \
        -e 's/@objc deinit/deinit/' \
        "$1"
}

# normalise_dir DIR OUTDIR: the normalised form of each module's interface in DIR.
normalise_dir() {
    mkdir -p "$2"
    for module in $modules; do
        [ -f "$1/$module.swiftinterface" ] && normalise "$1/$module.swiftinterface" > "$2/$module.swiftinterface"
    done
    return 0
}

# dump SRC DERIVED OUTDIR: builds the package at SRC for the iOS Simulator and writes each module's
# interface (header dropped) to OUTDIR.
dump() {
    (cd "$1" && xcodebuild build \
        -scheme Merfolk-Package \
        -destination 'generic/platform=iOS Simulator' \
        -derivedDataPath "$2" \
        BUILD_LIBRARY_FOR_DISTRIBUTION=YES \
        ARCHS=arm64 ONLY_ACTIVE_ARCH=NO \
        -quiet)
    mkdir -p "$3"
    for module in $modules; do
        interface="$2/Build/Products/Debug-iphonesimulator/$module.swiftmodule/arm64-apple-ios-simulator.private.swiftinterface"
        if [ ! -f "$interface" ]; then
            echo "swift-api-dump: no interface for $module at $interface" >&2
            exit 1
        fi
        grep -v '^// swift-' "$interface" > "$3/$module.swiftinterface"
    done
}

# The added and removed lines of a diff between two normalised directories, sorted: what an API
# change is, independent of where in the file it sits.
changed_lines() {
    diff -r "$1" "$2" | grep '^[<>]' | sort || true
}

tmp=$(mktemp -d)
base_tree=''
cleanup() {
    if [ -n "$base_tree" ]; then git -C "$root" worktree remove --force "$base_tree" > /dev/null 2>&1 || true; fi
    rm -rf "$tmp"
}
trap cleanup EXIT

cd "$root"

# Linux: MerfolkCore only, normalised.
if [ "$(uname -s)" != Darwin ]; then
    [ "$mode" = "--check" ] || fail "--write needs macOS with Xcode (the files are the iOS Simulator's interfaces)"
    scratch="$root/.build/api-dump-linux"
    find "$scratch" -name 'MerfolkCore.private.swiftinterface' -exec rm -f {} + 2> /dev/null || true
    swift build --target MerfolkCore --scratch-path "$scratch" \
        -Xswiftc -enable-library-evolution -Xswiftc -emit-module-interface
    interface=$(find "$scratch" -name 'MerfolkCore.private.swiftinterface' | head -n 1)
    [ -n "$interface" ] || fail "swift build wrote no MerfolkCore.private.swiftinterface under $scratch"
    grep -v '^// swift-' "$interface" | normalise /dev/stdin > "$tmp/built"
    normalise "$out/MerfolkCore.swiftinterface" > "$tmp/committed"
    if ! diff -u "$tmp/committed" "$tmp/built"; then
        fail "MerfolkCore's public interface differs from swift/api/MerfolkCore.swiftinterface (normalised; built with $(swift --version 2>&1 | head -n 1)). Run tools/swift-api-dump.sh --write on macOS and commit the result."
    fi
    echo "swift-api-dump: MerfolkCore matches swift/api/ (normalised, $(swift --version 2>&1 | head -n 1); MerfolkUIKit and MerfolkSwiftUI need macOS)."
    exit 0
fi

exact=true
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
        if [ -n "$found" ]; then
            echo "swift-api-dump: using $found (matches swift/api/TOOLCHAIN)"
            DEVELOPER_DIR=$found
            export DEVELOPER_DIR
        else
            exact=false
            echo "swift-api-dump: swift/api/ was made with $(echo "$want" | tr '\n' ' ')and this is $(echo "$have" | tr '\n' ' '); comparing normalised interfaces."
        fi
    fi
fi

dump "$root" "$derived" "$tmp/head"
toolchain > "$tmp/head/TOOLCHAIN"

if [ "$mode" = "--write" ]; then
    mkdir -p "$out"
    for module in $modules; do
        cp "$tmp/head/$module.swiftinterface" "$out/$module.swiftinterface"
    done
    cp "$tmp/head/TOOLCHAIN" "$out/TOOLCHAIN"
    echo "swift-api-dump: wrote $out"
    exit 0
fi

if [ "$exact" = true ]; then
    if ! diff -ru "$out" "$tmp/head"; then
        fail "swift/api/ is out of date (built with: $(tr '\n' ' ' < "$tmp/head/TOOLCHAIN")). Run tools/swift-api-dump.sh --write and commit the result."
    fi
    echo "swift-api-dump: swift/api/ is up to date."
    exit 0
fi

normalise_dir "$out" "$tmp/committed-norm"
normalise_dir "$tmp/head" "$tmp/head-norm"
if diff -ru "$tmp/committed-norm" "$tmp/head-norm" > "$tmp/norm.diff"; then
    echo "swift-api-dump: swift/api/ is up to date (normalised; the exact text needs $(sed -n 1p "$out/TOOLCHAIN"))."
    exit 0
fi
cat "$tmp/norm.diff"
if [ -z "$base" ]; then
    fail "swift/api/ differs from this build's interfaces after normalising (above). Either the API changed (run tools/swift-api-dump.sh --write and commit the result) or this Xcode prints something normalise() does not cover; --base REV tells the two apart."
fi

# Build the base revision with this Xcode to tell an API change from a toolchain difference.
echo "swift-api-dump: the normalised interfaces differ; building $base with the same Xcode to see whether the API changed."
base_tree="$tmp/base-tree"
git -C "$root" worktree add --detach --quiet "$base_tree" "$base"
dump "$base_tree" "$root/.build/api-dump-base" "$tmp/base"
normalise_dir "$tmp/base" "$tmp/base-norm"
if diff -r "$tmp/base-norm" "$tmp/head-norm" > /dev/null; then
    warn "the public interface is the same at $base and here with this Xcode, so the difference above is the toolchain's, not an API change. Regenerating swift/api/ with $(sed -n 1p "$out/TOOLCHAIN") or extending normalise() would make it go away."
    exit 0
fi
echo "swift-api-dump: the public interface changed between $base and here (this Xcode):"
diff -ru "$tmp/base-norm" "$tmp/head-norm" || true
mkdir -p "$tmp/committed-base"
for module in $modules; do
    git -C "$root" show "$base:swift/api/$module.swiftinterface" > "$tmp/committed-base/$module.swiftinterface" 2> /dev/null || true
done
normalise_dir "$tmp/committed-base" "$tmp/committed-base-norm"
changed_lines "$tmp/base-norm" "$tmp/head-norm" > "$tmp/built.changes"
changed_lines "$tmp/committed-base-norm" "$tmp/committed-norm" > "$tmp/committed.changes"
if ! cmp -s "$tmp/built.changes" "$tmp/committed.changes"; then
    echo "swift-api-dump: declarations the build added (>) and removed (<) since $base, then those swift/api/ added and removed:" >&2
    cat "$tmp/built.changes" >&2
    echo "---" >&2
    cat "$tmp/committed.changes" >&2
    fail "the public API changed since $base but swift/api/ does not show the same change. Run tools/swift-api-dump.sh --write and commit the result."
fi
echo "swift-api-dump: swift/api/ shows the same API change since $base as the build (normalised)."
