#!/bin/sh
# Fails if layout, scene or hit-testing code calls a transcendental maths function.
#
# Kotlin and Swift must produce the same layout and scene to the bit (native architecture doc,
# section 6.3). + - * / and sqrt are correctly rounded in IEEE 754, so both languages agree; sin, cos,
# tan, atan2, exp, log, pow and friends are not, and differ between the JVM and Apple's maths library.
# Allowed: sqrt, abs, floor, ceil, min, max.
#
# Usage: tools/check-float-ops.sh (from anywhere). Run by CI.
set -eu
root=$(cd "$(dirname "$0")/.." && pwd)

# The files that hold layout, scene and hit-testing code, by base name, in both languages.
names='Layout* Layered* Planner* Scene* HitTest* Theme*'
dirs="$root/kotlin/merfolk-core/src/main $root/swift/Sources/MerfolkCore"

banned='(^|[^A-Za-z0-9_])(sin|cos|tan|asin|acos|atan|atan2|sinh|cosh|tanh|asinh|acosh|atanh|exp|exp2|expm1|log|log2|log10|log1p|ln|ln1p|pow|hypot|cbrt)[[:space:]]*\(|Math\.|StrictMath\.|Foundation\.(sin|cos|tan|exp|log|pow)'

files=''
for dir in $dirs; do
    [ -d "$dir" ] || continue
    for name in $names; do
        found=$(find "$dir" -type f \( -name "$name.kt" -o -name "$name.swift" \) | sort)
        files="$files $found"
    done
done

checked=0
status=0
for file in $files; do
    checked=$((checked + 1))
    if grep -nE "$banned" "$file" >/dev/null; then
        grep -nE "$banned" "$file" | sed "s|^|${file#$root/}:|"
        status=1
    fi
done

if [ "$status" -ne 0 ]; then
    echo "error: transcendental maths in layout or scene code (see above); use + - * / and sqrt only" >&2
    exit 1
fi
echo "check-float-ops: $checked files, no transcendental maths"
