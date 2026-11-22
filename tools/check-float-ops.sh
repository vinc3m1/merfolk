#!/bin/sh
# Fails if layout, scene, hit-testing or size-estimate code calls a transcendental maths function or
# a fused multiply-add.
#
# Kotlin and Swift must produce the same layout and scene to the bit (native architecture doc,
# section 6.3). + - * / and sqrt are correctly rounded in IEEE 754, so both languages agree; sin, cos,
# tan, atan2, exp, log, pow and friends are not, and differ between the JVM and Apple's maths library.
# A fused multiply-add (Math.fma, Swift's addingProduct) rounds once where a * b + c rounds twice, so
# it is banned too.
# Allowed: sqrt (Swift: squareRoot()), abs, floor, ceil, min, max.
#
# Every base name below must match at least one file in each language, so a renamed or missing file
# cannot drop out of the check unnoticed.
#
# Usage: tools/check-float-ops.sh (from anywhere). Run by CI.
set -eu
# The names below are patterns for find, not for the shell: without this, `for name in $names` would
# expand them against the current directory when run from somewhere other than the repo root.
set -f
root=$(cd "$(dirname "$0")/.." && pwd)

# The files that hold layout, scene, hit-testing and size-estimate code, by base name, in both languages.
names='Layout* Planner* Scene* HitTest* Theme* EstimatedSize* Pele*'
# Names in one language only, until the other catches up: the milestone 1 layout (LayeredLayout)
# is gone from Kotlin and stays in Swift until Swift moves to the Pele layout.
swift_only='Layered*'
kotlin_dir="$root/kotlin/merfolk-core/src/main"
swift_dir="$root/swift/Sources/MerfolkCore"

banned='(^|[^A-Za-z0-9_])(sin|cos|tan|asin|acos|atan|atan2|sinh|cosh|tanh|asinh|acosh|atanh|exp|exp2|expm1|log|log2|log10|log1p|ln|ln1p|pow|hypot|cbrt|fma|addingProduct|formAddingProduct)[[:space:]]*\(|Math\.|StrictMath\.|Foundation\.(sin|cos|tan|exp|log|pow)'

files=''
status=0
for name in $names; do
    for pair in "kt:$kotlin_dir" "swift:$swift_dir"; do
        ext=${pair%%:*}
        dir=${pair#*:}
        found=''
        [ -d "$dir" ] && found=$(find "$dir" -type f -name "$name.$ext" | sort)
        if [ -z "$found" ]; then
            echo "error: no $name.$ext under ${dir#$root/}; update the names in tools/check-float-ops.sh" >&2
            status=1
        fi
        files="$files $found"
    done
done

for name in $swift_only; do
    found=''
    [ -d "$swift_dir" ] && found=$(find "$swift_dir" -type f -name "$name.swift" | sort)
    if [ -z "$found" ]; then
        echo "error: no $name.swift under ${swift_dir#$root/}; update swift_only in tools/check-float-ops.sh" >&2
        status=1
    fi
    files="$files $found"
done

checked=0
for file in $files; do
    checked=$((checked + 1))
    if grep -nE "$banned" "$file" >/dev/null; then
        grep -nE "$banned" "$file" | sed "s|^|${file#$root/}:|"
        status=1
    fi
done

if [ "$status" -ne 0 ]; then
    echo "error: transcendental maths or a fused multiply-add in layout or scene code, or a file is missing (see above); use + - * / and sqrt only" >&2
    exit 1
fi
echo "check-float-ops: $checked files, no transcendental maths"
