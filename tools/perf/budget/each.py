#!/usr/bin/env python3
"""Runs the render-limits probe on each input of a bundle in its own process, with a time limit, and
merges what they write: for inputs that take seconds, run out of memory or never end, where one bad
input must not lose the rest. docs/design/2026-12-01-render-limits.md.

    python3 tools/perf/budget/each.py <bundle.tsv> <out.tsv> [--timeout S] [--only SUBSTR] [--shard K/N] -- <command ...>

The command gets the one-input bundle and an output path in place of {bundle} and {out}, for example

    ... -- tools/perf/budget/jvm.sh {bundle} {out} 1 "JVM 25"
    ... -- .build/release/MerfolkBench budget {bundle} {out} 1

MERFOLK_BUDGET_QUICK=1 is set (no warm-up pass, one instrumented run). An input that fails is a comment
line in the output: its name, how it ended and after how long, and the wall time it was given.
"""

import argparse
import os
import subprocess
import sys
import tempfile
import time


def main():
    argv = sys.argv[1:]
    if "--" not in argv:
        print(__doc__, file=sys.stderr)
        return 2
    cut = argv.index("--")
    ap = argparse.ArgumentParser()
    ap.add_argument("bundle")
    ap.add_argument("out")
    ap.add_argument("--timeout", type=float, default=300)
    ap.add_argument("--only", action="append", default=[])
    ap.add_argument("--shard", default="1/1", help="K/N: only every Nth input from the Kth, to run N at once")
    args = ap.parse_args(argv[:cut])
    shard, shards = (int(x) for x in args.shard.split("/"))
    command = argv[cut + 1:]
    env = dict(os.environ, MERFOLK_BUDGET_QUICK="1")
    header = None
    rows = []
    title = None
    with open(args.bundle, encoding="utf-8") as fh:
        lines = [l for l in fh if l.strip()]
    with tempfile.TemporaryDirectory() as tmp:
        for i, line in enumerate(lines):
            group, name, _ = line.split("\t", 2)
            if args.only and not any(s in name or s in group for s in args.only):
                continue
            if i % shards != shard - 1:
                continue
            one = os.path.join(tmp, "one.tsv")
            out = os.path.join(tmp, "out.tsv")
            with open(one, "w", encoding="utf-8") as w:
                w.write(line)
            if os.path.exists(out):
                os.remove(out)
            cmd = [c.replace("{bundle}", one).replace("{out}", out) for c in command]
            started = time.monotonic()
            try:
                p = subprocess.run(cmd, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=args.timeout)
                ended = f"exit {p.returncode}"
                tail = p.stdout.decode("utf-8", "replace").strip().splitlines()[-1:] if p.returncode else []
            except subprocess.TimeoutExpired:
                ended = f"timeout after {args.timeout:.0f} s"
                tail = []
            took = time.monotonic() - started
            got = False
            if os.path.exists(out):
                with open(out, encoding="utf-8") as fh:
                    for l in fh:
                        if l.startswith("#"):
                            title = title or l
                            continue
                        if l.startswith("group\t"):
                            header = l
                            continue
                        if l.startswith(group + "\t" + name + "\t"):
                            rows.append(l)
                            got = True
            if not got:
                rows.append(f"# {group}/{name}: {ended} after {took:.1f} s {' '.join(tail)}\n")
            print(f"{i + 1}/{len(lines)} {name}: {'ok' if got else ended} ({took:.1f} s)", file=sys.stderr)
            write(args.out, title, header, rows)  # after every input, so a long run can be read part way
    write(args.out, title, header, rows)
    return 0


def write(path, title, header, rows):
    with open(path, "w", encoding="utf-8") as w:
        w.write(title or "# render-limits probe, one process per input\n")
        w.write(header or "group\tname\tlength\tstage\tunits\tchecks\trequests\tmeasured\tstopped\twall_ns\tcpu_ns\tgap_ns\tgap_units\ttail_ns\ttail_units\n")
        w.writelines(rows)


if __name__ == "__main__":
    sys.exit(main())
