#!/usr/bin/env bash
# Redraws the pictures of docs/differences-from-mermaid.md (tools/differences/README.md): Mermaid's
# side with mermaid.mjs, merfolk's with the Gradle task differenceImages, then each picture reduced to
# a 256-colour palette PNG with ffmpeg into docs/images/differences/.
#
# Usage: tools/differences/generate.sh <oracle modules dir> <playwright dir> [case ...]
set -euo pipefail

if [ $# -lt 2 ]; then
  echo "usage: $0 <oracle modules dir> <playwright dir> [case ...]" >&2
  exit 2
fi
modules=$(cd "$1" && pwd)
playwright=$(cd "$2" && pwd)
shift 2

root=$(cd "$(dirname "$0")/../.." && pwd)
raw=$(mktemp -d "${TMPDIR:-/tmp}/merfolk-differences.XXXXXX")
trap 'rm -rf "$raw"' EXIT
out="$root/docs/images/differences"
mkdir -p "$out"

node "$root/tools/differences/mermaid.mjs" --modules "$modules" --playwright "$playwright" --out "$raw" "$@"
only=$(IFS=,; echo "$*")
(cd "$root/kotlin" && ./gradlew -q :merfolk-android:differenceImages "-Pmerfolk.differencesOut=$raw" "-Pmerfolk.differencesOnly=$only")

for png in "$raw"/*.png; do
  ffmpeg -loglevel error -y -i "$png" \
    -vf "split[a][b];[a]palettegen=max_colors=256:stats_mode=full[p];[b][p]paletteuse=dither=none" \
    "$out/$(basename "$png")"
done
ls -l "$out"
