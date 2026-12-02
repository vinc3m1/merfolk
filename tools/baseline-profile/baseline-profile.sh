#!/usr/bin/env bash
# merfolk's Baseline Profile on a device (docs/testing.md, "Baseline Profile"). The demo's release
# build, signed with the debug key (-Pmerfolk.baselineProfile); <serial> is an emulator with an AOSP
# image, where `adb root` works.
#
#   baseline-profile.sh measure <serial> <diagram.mmd> [runs] [width dp]
#       The first render of one diagram in a fresh process of the demo (MainActivity's firstRender
#       extra: FirstRender.kt), [runs] times (default 9) in each of two states: nothing compiled ahead
#       of time ("verify", an app before its profile is compiled) and the APK's profile installed by
#       androidx.profileinstaller and compiled ("speed-profile", what a Play install does on API 28
#       and newer, and the background dexopt does elsewhere). Any API level from 24. Prints the
#       least, the lower quartile and the median: a loaded machine stretches some runs many times.
#
#   baseline-profile.sh record <serial> <out dir>
#       What ART records while the demo's instrumented tests run on the release build (it profiles
#       only an app that is neither debuggable nor minified): merfolk's own classes and methods, as
#       the two baseline-prof.txt files a narrower profile than the shipped wildcard would be
#       (split.py), written to <out dir>. API 34 or newer (pm dump-profiles --dump-classes-and-methods).
#       About 10 minutes.
#
# No build dependency: the demo, its tests, adb and Python 3.
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
kotlin="$(cd "$here/../../kotlin" && pwd)"
pkg=com.makeramen.merfolk.demo
apk="$kotlin/demo/build/outputs/apk/release/demo-release.apk"
test_apk="$kotlin/demo/build/outputs/apk/androidTest/release/demo-release-androidTest.apk"

usage() { awk 'NR > 1 && /^#/ { sub(/^# ?/, ""); print; next } NR > 1 { exit }' "$0"; exit 2; }
[ $# -ge 3 ] || usage
cmd="$1"; serial="$2"; shift 2
dev() { adb -s "$serial" "$@"; }
sdk() { dev shell getprop ro.build.version.sdk | tr -d '\r'; }

root() { dev root >/dev/null; sleep 2; dev wait-for-device; }

# A profileinstaller broadcast; prints its result code.
profileinstaller() {
  dev shell am broadcast -a "androidx.profileinstaller.action.$1" ${2:+-e EXTRA_SKIP_FILE_OPERATION "$2"} \
    "$pkg/androidx.profileinstaller.ProfileInstallReceiver" | tr -d '\r' | sed -n 's/.*result=\([0-9-]*\).*/\1/p'
}

# Installs the demo with nothing compiled and no profile. profileinstaller (the demo has it through
# Compose) is kept from writing the APK's profile on its own at the first launch.
fresh_install() {
  dev uninstall "$pkg" >/dev/null 2>&1 || true
  dev install -r "$apk" >/dev/null
  [ "$(profileinstaller SKIP_FILE WRITE_SKIP_FILE)" = 10 ] || { echo "profileinstaller did not write its skip file" >&2; exit 1; }
  dev shell am force-stop "$pkg"
  if [ "$(sdk)" -ge 34 ]; then
    dev shell cmd package compile -f -m verify "$pkg" >/dev/null
    dev shell pm art clear-app-profiles "$pkg" >/dev/null
  else
    dev shell cmd package compile --reset "$pkg" >/dev/null
  fi
}

# One first render in a fresh process: eight numbers (FirstRender.kt).
first_render() {
  dev shell am force-stop "$pkg"
  dev logcat -c
  dev shell am start -n "$pkg/.MainActivity" --es firstRender "$1" --es firstRenderWidthDp "$2" >/dev/null
  local line="" i
  for i in $(seq 120); do
    line="$(dev logcat -d -s merfolk-first-render:I | tr -d '\r' | sed -n 's/.*merfolk-first-render[^:]*: //p' | head -1)"
    [ -n "$line" ] && break
    sleep 0.25
  done
  [ -n "$line" ] || { echo "no timing logged (merfolk-first-render)" >&2; exit 1; }
  echo "$line"
}

measure() {
  local file="$1" runs="${2:-9}" width="${3:-360}" source64 mode results
  source64="$(base64 < "$file" | tr -d '\n')"
  (cd "$kotlin" && ./gradlew -q :demo:assembleRelease -Pmerfolk.baselineProfile)
  root
  for mode in verify speed-profile; do
    fresh_install
    if [ "$mode" = speed-profile ]; then
      [ "$(profileinstaller INSTALL_PROFILE)" = 1 ] || { echo "profileinstaller did not install the profile" >&2; exit 1; }
      dev shell am force-stop "$pkg"
      dev shell cmd package compile -f -m speed-profile "$pkg" >/dev/null
    fi
    results=""
    for _ in $(seq "$runs"); do results="$results$(first_render "$source64" "$width")"$'\n'; done
    printf '%s' "$results" | python3 -c '
import statistics, sys
mode, rows = sys.argv[1], [[float(x) for x in l.split()] for l in sys.stdin if l.strip()]
def stats(i):  # least, lower quartile, median: a loaded machine stretches some runs several times over
    xs = sorted(r[i] for r in rows)
    return f"{xs[0]:.1f} / {xs[(len(xs) - 1) // 4]:.1f} / {statistics.median(xs):.1f}"
print(f"{mode}, {len(rows)} fresh processes, ms (least / lower quartile / median): first render {stats(0)}, "
      f"its drawing {stats(2)}; second render {stats(4)}, its drawing {stats(6)}")
' "$mode"
    dev shell "ls -l \$(dirname \$(pm path $pkg | sed 's/package://'))/oat/*/" 2>/dev/null | awk 'NF > 5 { printf "  %s %s bytes\n", $NF, $5 }'
  done
}

record() {
  local out="$1" d="$pkg" classes="" log dump
  [ "$(sdk)" -ge 34 ] || { echo "record needs API 34 or newer (pm dump-profiles --dump-classes-and-methods)" >&2; exit 1; }
  mkdir -p "$out"
  (cd "$kotlin" && ./gradlew -q :demo:assembleRelease :demo:assembleReleaseAndroidTest -Pmerfolk.baselineProfile)
  root
  fresh_install
  dev install -r "$test_apk" >/dev/null
  # Every family's samples many times (RenderPerfTest), then both views, streaming, the lists, zoom and
  # the viewer, in one process; SaveProfile last has ART write what it recorded before the process ends.
  for c in RenderPerfTest MermaidViewDemoTest MermaidComposeTest StreamingTest MermaidViewZoomTest \
      MermaidComposeZoomTest MermaidViewportStateTest ListScrollTest ListFlingTest ViewerTest ContentIdentityTest \
      AndroidViewInLazyColumnTest ComposeViewInRecyclerViewTest SaveProfile; do
    classes="$classes${classes:+,}$d.$c"
  done
  log="$out/instrumentation.log"
  dev shell am instrument -w -r -e class "$classes" -e merfolkSaveProfile true "$pkg.test/androidx.test.runner.AndroidJUnitRunner" > "$log"
  if grep -q "INSTRUMENTATION_STATUS_CODE: -2" "$log" || ! grep -q "INSTRUMENTATION_CODE: -1" "$log"; then
    echo "the instrumented run failed: $log" >&2; exit 1
  fi
  dev shell pm dump-profiles --dump-classes-and-methods "$pkg" >/dev/null
  dump="$out/demo-primary.prof.txt"
  dev pull "/data/misc/profman/$pkg-primary.prof.txt" "$dump" >/dev/null
  python3 "$here/split.py" "$dump" "$out/merfolk-android-baseline-prof.txt" "$out/merfolk-compose-baseline-prof.txt"
}

case "$cmd" in
  measure) measure "$@" ;;
  record) record "$@" ;;
  *) usage ;;
esac
