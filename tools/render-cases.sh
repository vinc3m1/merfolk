#!/usr/bin/env bash
# The renderer's test set, conformance/render/ (its README.md): each case's scene.json is a frozen copy
# of a conformance fixture's scene (the case.json's "from"; with "fromAdapt": N, the scene of the
# fixture's adapt.json viewport case N), so core changes never move the renderer goldens.
#
#   tools/render-cases.sh status             lists the cases whose fixture's scene has changed since the copy
#   tools/render-cases.sh refresh [CASE...]  copies the fixtures' scenes again (every case, or the named ones)
#   tools/render-cases.sh add CASE FIXTURE "DESCRIPTION" [ADAPT_INDEX]
#                                            makes a new case from a fixture (light and dark, scale 2)
#
# `status` exits 0 either way: a changed fixture is expected after a core change, and the case keeps
# drawing its frozen scene. After a refresh or an add, record the goldens on both platforms
# (docs/testing.md, "Golden images").
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
render="$root/conformance/render"
fixtures="$root/conformance/fixtures"

key_of() {
  sed -n 's/^ *"'"$2"'": *"\{0,1\}\([^",]*\)"\{0,1\},\{0,1\}$/\1/p' "$render/$1/case.json"
}

all_cases() {
  (cd "$render" && find . -name case.json | sed 's|^\./||; s|/case.json$||' | LC_ALL=C sort)
}

# The fixture's current scene for a case, on stdout: its scene.json, or the scene of viewport case N of
# its adapt.json (the canonical writer indents it by four spaces there).
current_scene() {
  local from=$1 adapt=$2
  if [ -z "$adapt" ]; then
    cat "$fixtures/$from/scene.json"
  else
    awk -v want="$adapt" '
      /^    "scene": \{$/ { n++; if (n - 1 == want) { inside = 1; print "{"; next } }
      inside && /^    \},?$/ { print "}"; exit }
      inside { print substr($0, 5) }
    ' "$fixtures/$from/adapt.json"
  fi
}

cmd=${1:-status}
shift || true

case "$cmd" in
  status)
    stale=0
    for c in $(all_cases); do
      from=$(key_of "$c" from)
      adapt=$(key_of "$c" fromAdapt)
      if [ -z "$from" ]; then
        echo "hand-made  $c"
      elif ! current_scene "$from" "$adapt" 2>/dev/null | cmp -s - "$render/$c/scene.json"; then
        echo "changed    $c (from $from${adapt:+ adapt case $adapt})"
        stale=$((stale + 1))
      fi
    done
    echo "$stale of $(all_cases | wc -l | tr -d ' ') cases differ from their fixture's current scene"
    ;;
  refresh)
    if [ $# -eq 0 ]; then set -- $(all_cases); fi
    for c in "$@"; do
      from=$(key_of "$c" from)
      adapt=$(key_of "$c" fromAdapt)
      if [ -z "$from" ]; then
        echo "skipped    $c (hand-made, no \"from\")"
        continue
      fi
      current_scene "$from" "$adapt" > "$render/$c/scene.json.tmp"
      mv "$render/$c/scene.json.tmp" "$render/$c/scene.json"
      echo "refreshed  $c from $from${adapt:+ adapt case $adapt}"
    done
    ;;
  add)
    if [ $# -lt 3 ] || [ $# -gt 4 ]; then
      echo "usage: tools/render-cases.sh add CASE FIXTURE \"DESCRIPTION\" [ADAPT_INDEX]" >&2
      exit 2
    fi
    c=$1 from=$2 description=$3 adapt=${4:-}
    mkdir -p "$render/$c"
    if [ -z "$adapt" ]; then
      printf '{\n  "description": "%s",\n  "from": "%s"\n}\n' "$description" "$from" > "$render/$c/case.json"
    else
      printf '{\n  "description": "%s",\n  "from": "%s",\n  "fromAdapt": %s\n}\n' "$description" "$from" "$adapt" > "$render/$c/case.json"
    fi
    current_scene "$from" "$adapt" > "$render/$c/scene.json"
    if [ ! -s "$render/$c/scene.json" ]; then
      echo "no scene in conformance/fixtures/$from" >&2
      rm -r "$render/$c"
      exit 1
    fi
    echo "added      $c from $from${adapt:+ adapt case $adapt}"
    ;;
  *)
    echo "usage: tools/render-cases.sh status | refresh [CASE...] | add CASE FIXTURE \"DESCRIPTION\" [ADAPT_INDEX]" >&2
    exit 2
    ;;
esac
