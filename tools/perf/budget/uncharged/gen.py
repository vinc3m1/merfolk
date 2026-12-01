#!/usr/bin/env python3
"""Writes the uncharged-work candidates: sources within merfolk's input limits that take far more time
than the work units they charge (an audit of the Kotlin core on 2026-12-01, for
docs/design/2026-12-01-render-limits.md). Each names, in a comment beside it, the loop it drives.

Each module in parts/ defines sources() -> [(short_name, source_text), ...]:
  parts/core.py          Gantt dates and axis, config/theme, source preprocessing
  parts/flow.py          flowchart / Pele / platform-measurer cases
  parts/textfamilies.py  sequence, timeline, journey, kanban, mindmap
  parts/charts.py        xychart, radar, quadrant, pie, sankey, packet, gitgraph
  parts/graphs.py        architecture, block, C4, state, class, ER, requirement

    python3 tools/perf/budget/uncharged/gen.py <dir>      # writes <short_name>.mmd into <dir>
    python3 tools/perf/budget/uncharged/gen.py --list     # names and lengths only

Then time them, each in its own process (some run for many seconds, two run out of a 2 GB heap):

    python3 tools/perf/budget/inputs.py bundle.tsv --no-corpus --no-hostile --extra <dir>
    python3 tools/perf/budget/each.py bundle.tsv out.tsv -- tools/perf/budget/jvm.sh {bundle} {out} 1
"""

import importlib.util
import os
import sys

sys.dont_write_bytecode = True  # no __pycache__ beside the parts

HERE = os.path.dirname(os.path.abspath(__file__))
LIMIT = 50_000


def load(path):
    spec = importlib.util.spec_from_file_location(os.path.splitext(os.path.basename(path))[0], path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def main():
    only_list = "--list" in sys.argv
    out_dir = None if only_list else sys.argv[1]
    if out_dir:
        os.makedirs(out_dir, exist_ok=True)
    parts = os.path.join(HERE, "parts")
    seen = set()
    for fn in sorted(os.listdir(parts)):
        if not fn.endswith(".py"):
            continue
        for name, text in load(os.path.join(parts, fn)).sources():
            assert name not in seen, f"duplicate name {name}"
            seen.add(name)
            units = len(text.encode("utf-16-le")) // 2
            flag = "" if units <= LIMIT else "  OVER THE SOURCE LIMIT"
            print(f"{fn[:-3]:13} {name:52} {units:6}{flag}")
            if not only_list:
                with open(os.path.join(out_dir, name + ".mmd"), "w", encoding="utf-8") as f:
                    f.write(text)


if __name__ == "__main__":
    main()
