#!/bin/sh
# Fails if any code in either core (parsers, layout, scene, hit testing, size estimate) calls a
# transcendental maths function or a fused multiply-add.
#
# Kotlin and Swift must produce the same layout and scene to the bit (native architecture doc,
# section 6.3). + - * / and sqrt are correctly rounded in IEEE 754, so both languages agree; sin, cos,
# tan, atan2, exp, log, pow and friends are not, and differ between the JVM and Apple's maths library.
# A fused multiply-add (Math.fma, Swift's addingProduct) rounds once where a * b + c rounds twice, so
# it is banned too.
# Allowed: sqrt (Swift: squareRoot()), abs, floor, ceil, min, max.
#
# Every source file of both cores is scanned, so a new or renamed file cannot drop out of the check.
# A file that genuinely needs one of these (none does today) goes in `optout` below, with a reason;
# each entry must name an existing file, so the list cannot go stale.
#
# Usage: tools/check-float-ops.sh (from anywhere). Run by CI.
set -eu
# Paths are never globbed.
set -f
root=$(cd "$(dirname "$0")/.." && pwd)

kotlin_dir="$root/kotlin/merfolk-core/src/main"
swift_dir="$root/swift/Sources/MerfolkCore"

# Paths relative to the repo root, one per line, each followed by `#` and why.
optout=''

banned='(^|[^A-Za-z0-9_])(sin|cos|tan|asin|acos|atan|atan2|sinh|cosh|tanh|asinh|acosh|atanh|exp|exp2|expm1|log|log2|log10|log1p|ln|ln1p|pow|hypot|cbrt|fma|addingProduct|formAddingProduct)[[:space:]]*\(|Math\.|StrictMath\.|Foundation\.(sin|cos|tan|exp|log|pow)'

status=0
for dir in "$kotlin_dir" "$swift_dir"; do
    if [ ! -d "$dir" ]; then
        echo "error: no ${dir#$root/}; update tools/check-float-ops.sh" >&2
        status=1
    fi
done
excluded=$(printf '%s\n' "$optout" | sed 's/[[:space:]]*#.*$//' | sed '/^$/d' | tr '\n' ' ')
for path in $excluded; do
    if [ ! -f "$root/$path" ]; then
        echo "error: opted-out file $path does not exist; update tools/check-float-ops.sh" >&2
        status=1
    fi
done
files=$( { find "$kotlin_dir" -type f -name '*.kt'; find "$swift_dir" -type f -name '*.swift'; } | sort)

checked=0
for file in $files; do
    case " $excluded " in *" ${file#$root/} "*) continue ;; esac
    checked=$((checked + 1))
    if grep -nE "$banned" "$file" >/dev/null; then
        grep -nE "$banned" "$file" | sed "s|^|${file#$root/}:|"
        status=1
    fi
done

if [ "$status" -ne 0 ]; then
    echo "error: transcendental maths or a fused multiply-add in core code, or a listed path is missing (see above); use + - * / and sqrt only" >&2
    exit 1
fi
echo "check-float-ops: $checked files, no transcendental maths"
