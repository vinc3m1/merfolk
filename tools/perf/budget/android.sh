#!/usr/bin/env bash
# Runs the render-limits probe (merfolk-core's bench source set, Budget.kt) on an Android device or
# emulator, with ART: the core, the bench classes and the Kotlin standard library dexed with d8 and
# run with app_process from /data/local/tmp, so no app, test APK or Gradle Android build is needed.
# docs/design/2026-12-01-render-limits.md.
#
#   tools/perf/budget/android.sh <serial> <bundle.tsv> <out.tsv> [rounds] [mode] [label]
#
# mode: jit (default: ART as it runs an app's code without a compiled profile, interpreter then JIT),
#       interpret (dalvikvm -Xint: every method interpreted, the worst a first render can be on a device
#       that has not compiled merfolk's code yet), or clocks (the cost of reading each clock, no bundle needed:
#       pass - for bundle and out).
# label: what to write in the output's first line (the device, its settings, how it was throttled).
#
# Needs ANDROID_HOME (default ~/Library/Android/sdk) with build-tools that have d8, and adb. The device
# must be API 24 or newer.
set -euo pipefail

serial=${1:?serial}
bundle=${2:?bundle}
out=${3:?out}
rounds=${4:-3}
mode=${5:-jit}
label=${6:-$serial}

root=$(cd "$(dirname "$0")/../../.." && pwd)
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
adb="$sdk/platform-tools/adb -s $serial"
d8=$(ls -d "$sdk"/build-tools/*/d8 | sort -V | tail -1)
work=${TMPDIR:-/tmp}/merfolk-budget-android
mkdir -p "$work"

(cd "$root/kotlin" && ./gradlew -q :merfolk-core:classes :merfolk-core:benchClasses)
stdlib=$(find "$HOME/.gradle/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib" -name 'kotlin-stdlib-2.3.21.jar' | head -1)
rm -f "$work/classes.jar" "$work/probe.jar"
jar cf "$work/classes.jar" -C "$root/kotlin/merfolk-core/build/classes/kotlin/main" . -C "$root/kotlin/merfolk-core/build/classes/kotlin/bench" .
"$d8" --release --min-api 24 --output "$work/probe.jar" "$work/classes.jar" "$stdlib"

$adb push "$work/probe.jar" /data/local/tmp/merfolk-probe.jar >/dev/null
# app_process starts ART as an app's process does (its JIT on, as dalvik.vm.usejit says); dalvikvm with
# -Xint runs every method in the interpreter (app_process refuses -Xint beside its -Xusejit:true).
case "$mode" in
  jit|clocks|interpret) ;;
  *) echo "unknown mode $mode" >&2; exit 2 ;;
esac
# MERFOLK_BUDGET_QUICK=1 is passed on (no warm-up pass, one instrumented run: for the interpreter's
# slow runs, where nothing is compiled to warm up).
quick=${MERFOLK_BUDGET_QUICK:-0}
run() {
  if [ "$mode" = interpret ]; then
    $adb shell "vm=\$(command -v dalvikvm64 || command -v dalvikvm); \$vm -Xint -Dmerfolk.platform='$label' -Dmerfolk.budget.quick=$quick -cp /data/local/tmp/merfolk-probe.jar com.makeramen.merfolk.core.bench.Bench $*"
  else
    $adb shell "CLASSPATH=/data/local/tmp/merfolk-probe.jar app_process -Dmerfolk.platform='$label' -Dmerfolk.budget.quick=$quick /data/local/tmp com.makeramen.merfolk.core.bench.Bench $*"
  fi
}
if [ "$mode" = clocks ]; then
  run clocks
  exit 0
fi
$adb push "$bundle" /data/local/tmp/merfolk-bundle.tsv >/dev/null
run budget /data/local/tmp/merfolk-bundle.tsv /data/local/tmp/merfolk-out.tsv "$rounds"
$adb pull /data/local/tmp/merfolk-out.tsv "$out" >/dev/null
echo "wrote $out"
