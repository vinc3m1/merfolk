#!/bin/sh
# Re-records Mermaid 12.2.0 for every conformance fixture with a verdict and fails on any change of a
# verdict or a mermaid-db.json (tools/oracle/verify.mjs). Installs mermaid and jsdom from
# tools/oracle's lockfile into MODULES_DIR, outside the repo, without install scripts.
#
#   tools/ci/oracle-verify.sh MODULES_DIR
#
# About 5 minutes on a laptop, timed with 5,889 fixtures with a verdict (6,393 since the page blocks were re-harvested on 2026-12-09). Node runs with a larger stack:
# with the default one, projecting a deeply nested database (a fixture's 2,500-deep JSON) overflows
# in families.mjs's plain().
set -eu
root=$(cd "$(dirname "$0")/../.." && pwd)
modules=${1:?usage: tools/ci/oracle-verify.sh MODULES_DIR}
mkdir -p "$modules"
modules=$(cd "$modules" && pwd)
cp "$root/tools/oracle/package.json" "$root/tools/oracle/package-lock.json" "$modules/"
(cd "$modules" && npm ci --ignore-scripts --no-audit --no-fund)
cd "$root/tools/oracle"
node --stack-size=3900 verify.mjs --modules "$modules" --corpus ../../conformance
