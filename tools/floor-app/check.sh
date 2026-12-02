#!/usr/bin/env bash
# The floor app (docs/testing.md, "Floor app"): publishes merfolk to kotlin/build/staging-deploy, then
# builds tools/floor-app, an app at merfolk's oldest supported toolchain (Gradle 8.10.2, Android Gradle
# plugin 8.6.0, Kotlin 2.1.0, compileSdk 35, minSdk 24), debug and release with R8 and no rules of its
# own. Fails when the build fails (R8 stops on a missing class) or when R8 prints any warning or error.
#
# usage: tools/floor-app/check.sh [--no-publish]
#   --no-publish  use what kotlin/build/staging-deploy already holds
#
# Gradle 8.10.2 runs on JDK 17 to 23: point JAVA_HOME at one (CI uses 21). The merfolk build in kotlin/
# runs on the same JDK. ANDROID_HOME needs platforms;android-35 (and kotlin/'s android-37.1 to publish).
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)

if [ "${1:-}" != --no-publish ]; then
    (cd "$root/kotlin" && ./gradlew publishAllPublicationsToStagingRepository --console=plain)
fi

log=$(mktemp)
trap 'rm -f "$log"' EXIT
missing="$here/app/build/outputs/mapping/release/missing_rules.txt"
rm -f "$missing"

# R8 is rerun every time: an up-to-date task would print nothing, hiding a warning from an earlier run.
status=0
"$here/gradlew" -p "$here" --console=plain \
    assembleDebug :app:minifyReleaseWithR8 --rerun assembleRelease 2>&1 | tee "$log" || status=$?

# What R8 printed: the lines of its task's output, up to the next task.
r8=$(awk '/^> Task :app:minifyReleaseWithR8/ { on = 1; next } /^> Task / { on = 0 } on' "$log" \
    | grep -E '(^|[^A-Za-z])(WARNING|ERROR|Warning|Error)|R8:|Missing class' || true)

if [ "$status" -ne 0 ] || [ -n "$r8" ] || [ -s "$missing" ]; then
    echo
    echo "The floor app failed: merfolk must build in an app at its floors with R8 and no rules of the app's own."
    [ -n "$r8" ] && printf 'R8 said:\n%s\n' "$r8"
    [ -s "$missing" ] && printf 'R8 asks for these rules (%s):\n%s\n' "$missing" "$(cat "$missing")"
    exit 1
fi
echo "The floor app built debug and release (R8, no app rules) with no R8 warning."
