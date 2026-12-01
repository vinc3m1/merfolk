#!/usr/bin/env python3
"""Reads what the render-limits probe wrote (Budget.kt, Budget.swift) and reports, as Markdown tables:

  - the largest work units of a legitimate diagram (the conformance corpus less its fuzz regressions)
    and of the hostile inputs, against the views' budget of 50,000,000;
  - time per unit, per stage, over the inputs slow enough to time (the fixed cost of a stage on a
    tiny input says nothing about the budget), and the outliers: work the budget does not see;
  - the longest stretch of work between two checks (and after the last), with the units charged
    around it: what a deadline or a budget cannot interrupt;
  - the text measured per unit charged (the platform measurer's work, which the budget charges one
    unit per request);
  - with --parity, every input and stage whose units, checks, requests or measured text differ
    between two runs (the Kotlin and Swift probes on the same bundle).

    python3 tools/perf/budget/report.py <run.tsv> [<run.tsv> ...] [--parity A.tsv B.tsv] [--min-us N]

Each run's first line names its language and platform. Times are the fastest of the probe's rounds.
"""

import argparse
import collections
import statistics
import sys

INT_COLS = ["length", "units", "checks", "requests", "measured", "wall_ns", "cpu_ns", "gap_ns", "gap_units", "tail_ns", "tail_units"]
BUDGET = 50_000_000


def load(path):
    title = ""
    rows = []
    header = None
    notes = []
    with open(path, encoding="utf-8") as fh:
        for line in fh:
            line = line.rstrip("\n")
            if line.startswith("#"):
                if title:
                    notes.append(line[1:].strip())
                else:
                    title = line[1:].strip()
                continue
            cols = line.split("\t")
            if header is None:
                header = cols
                continue
            r = dict(zip(header, cols))
            for k in INT_COLS:
                r[k] = int(r[k])
            rows.append(r)
    NOTES[path] = notes
    return title, rows


NOTES = {}


def legit(group):
    return group.startswith("corpus/") and group != "corpus/fuzz-regressions"


def kind(group):
    if legit(group):
        return "legitimate"
    if group == "scale":
        return "scale"
    return "hostile"


def totals(rows):
    """Per input: units, wall, cpu over its stages, and whether any stage stopped."""
    t = collections.OrderedDict()
    for r in rows:
        key = (r["group"], r["name"])
        e = t.setdefault(key, {"units": 0, "wall": 0, "cpu": 0, "stopped": "", "length": r["length"], "measured": 0, "requests": 0})
        e["units"] += r["units"]
        e["wall"] += r["wall_ns"]
        e["cpu"] += max(r["cpu_ns"], 0)
        e["measured"] += r["measured"]
        e["requests"] += r["requests"]
        if r["stopped"]:
            e["stopped"] = r["stopped"]
    return t


def q(values, p):
    if not values:
        return float("nan")
    s = sorted(values)
    return s[min(len(s) - 1, int(p * len(s)))]


def ms(ns):
    return f"{ns / 1e6:,.2f}"


def fmt(n):
    return f"{n:,}"


def short(name, n=48):
    return name if len(name) <= n else name[: n - 1] + "…"


def report(path, min_us, top):
    title, rows = load(path)
    print(f"## {title}\n")
    if NOTES.get(path):
        print("Inputs that did not finish:\n")
        for n in NOTES[path]:
            print(f"- {n}")
        print()
    t = totals(rows)
    for label, pred in [("legitimate", lambda g: legit(g)), ("hostile and scale", lambda g: not legit(g))]:
        items = [(k, v) for k, v in t.items() if pred(k[0])]
        items.sort(key=lambda kv: -kv[1]["units"])
        print(f"### Largest units, {label} ({len(items)} inputs)\n")
        print("| input | source units | work units | % of budget | wall ms | CPU ms | ns per unit | stopped |")
        print("|---|---:|---:|---:|---:|---:|---:|---|")
        for (g, n), v in items[:top]:
            print(f"| {short(g.removeprefix('corpus/') + '/' + n, 60)} | {fmt(v['length'])} | {fmt(v['units'])} | {100 * v['units'] / BUDGET:.2f} | {ms(v['wall'])} | {ms(v['cpu'])} | {v['wall'] / max(v['units'], 1):,.0f} | {v['stopped']} |")
        print()
    for label, pred in [("legitimate", lambda g: legit(g)), ("hostile and scale", lambda g: not legit(g))]:
        items = [(k, v) for k, v in t.items() if pred(k[0])]
        items.sort(key=lambda kv: -kv[1]["wall"])
        print(f"### Slowest {label} inputs\n")
        print("| input | work units | wall ms | CPU ms | ns per unit | measured text units | stopped |")
        print("|---|---:|---:|---:|---:|---:|---|")
        for (g, n), v in items[:top]:
            print(f"| {short(g.removeprefix('corpus/') + '/' + n, 60)} | {fmt(v['units'])} | {ms(v['wall'])} | {ms(v['cpu'])} | {v['wall'] / max(v['units'], 1):,.0f} | {fmt(v['measured'])} | {v['stopped']} |")
        print()
    # Time per unit, per stage, over stages slow enough to time.
    print(f"### Time per unit, per stage (stages of at least {min_us} µs)\n")
    print("| stage | kind | stages | median ns/unit | p90 | p99 | max | max input |")
    print("|---|---|---:|---:|---:|---:|---:|---|")
    worst = []
    for stage in ["parse", "scene", "adaptive"]:
        for k in ["legitimate", "hostile", "scale"]:
            sel = [r for r in rows if r["stage"] == stage and kind(r["group"]) == k and r["wall_ns"] >= min_us * 1000 and r["units"] > 0]
            if not sel:
                continue
            per = [r["wall_ns"] / r["units"] for r in sel]
            m = max(sel, key=lambda r: r["wall_ns"] / r["units"])
            worst.extend(sel)
            print(f"| {stage} | {k} | {len(sel)} | {statistics.median(per):,.0f} | {q(per, 0.9):,.0f} | {q(per, 0.99):,.0f} | {max(per):,.0f} | {short(m['name'], 40)} |")
    print()
    worst.sort(key=lambda r: -r["wall_ns"] / max(r["units"], 1))
    print(f"### Outliers: most time per unit (stages of at least {min_us} µs)\n")
    print("| input | stage | units | wall ms | ns per unit | requests | measured text units |")
    print("|---|---|---:|---:|---:|---:|---:|")
    for r in worst[:top]:
        print(f"| {short(r['group'].removeprefix('corpus/') + '/' + r['name'], 60)} | {r['stage']} | {fmt(r['units'])} | {ms(r['wall_ns'])} | {r['wall_ns'] / r['units']:,.0f} | {fmt(r['requests'])} | {fmt(r['measured'])} |")
    print()
    # Gaps between checks.
    gaps = sorted(rows, key=lambda r: -r["gap_ns"])
    print("### Longest stretches between two checks (one instrumented run)\n")
    print("| input | stage | gap ms | units charged at its two checks | ns per unit in the gap | tail ms | units |")
    print("|---|---|---:|---:|---:|---:|---:|")
    for r in gaps[:top]:
        print(f"| {short(r['group'].removeprefix('corpus/') + '/' + r['name'], 60)} | {r['stage']} | {ms(r['gap_ns'])} | {fmt(r['gap_units'])} | {r['gap_ns'] / max(r['gap_units'], 1):,.0f} | {ms(r['tail_ns'])} | {fmt(r['units'])} |")
    print()
    sel = [r for r in rows if r["gap_ns"] >= 100_000]
    sel.sort(key=lambda r: -r["gap_ns"] / max(r["gap_units"], 1))
    print("### Gaps of at least 0.1 ms with the fewest units (uncharged work)\n")
    print("| input | stage | gap ms | units charged around it | ns per unit in the gap | stage units |")
    print("|---|---|---:|---:|---:|---:|")
    for r in sel[:top]:
        print(f"| {short(r['group'].removeprefix('corpus/') + '/' + r['name'], 60)} | {r['stage']} | {ms(r['gap_ns'])} | {fmt(r['gap_units'])} | {r['gap_ns'] / max(r['gap_units'], 1):,.0f} | {fmt(r['units'])} |")
    print()
    tails = sorted(rows, key=lambda r: -r["tail_ns"])
    print("### Longest tails after the last check\n")
    print("| input | stage | tail ms | stage wall ms | stage units |")
    print("|---|---|---:|---:|---:|")
    for r in tails[:8]:
        print(f"| {short(r['group'].removeprefix('corpus/') + '/' + r['name'], 60)} | {r['stage']} | {ms(r['tail_ns'])} | {ms(r['wall_ns'])} | {fmt(r['units'])} |")
    print()
    # Text measured per unit.
    sel = [r for r in rows if r["stage"] != "parse" and r["requests"] > 0]
    sel.sort(key=lambda r: -r["measured"] / max(r["units"], 1))
    print("### Most text measured per unit charged (scene stages)\n")
    print("| input | stage | requests | measured text units | stage units | text units per work unit |")
    print("|---|---|---:|---:|---:|---:|")
    for r in sel[:top]:
        print(f"| {short(r['group'].removeprefix('corpus/') + '/' + r['name'], 60)} | {r['stage']} | {fmt(r['requests'])} | {fmt(r['measured'])} | {fmt(r['units'])} | {r['measured'] / max(r['units'], 1):,.1f} |")
    print()
    big = sorted(rows, key=lambda r: -r["measured"])[:5]
    print("Most text measured in one stage: " + "; ".join(f"{short(r['name'], 40)} {r['stage']} {fmt(r['measured'])} in {fmt(r['requests'])} requests" for r in big) + "\n")
    # Units to time.
    allper = [r["wall_ns"] / r["units"] for r in rows if r["wall_ns"] >= min_us * 1000 and r["units"] > 0]
    if allper:
        med, p99, mx = statistics.median(allper), q(allper, 0.99), max(allper)
        print(f"Budget of {fmt(BUDGET)} units at the median {med:,.0f} ns/unit: {BUDGET * med / 1e9:,.1f} s; at p99 {p99:,.0f}: {BUDGET * p99 / 1e9:,.1f} s; at the worst {mx:,.0f}: {BUDGET * mx / 1e9:,.1f} s.\n")


def parity(a, b):
    ta, ra = load(a)
    tb, rb = load(b)
    ka = {(r["group"], r["name"], r["stage"]): r for r in ra}
    kb = {(r["group"], r["name"], r["stage"]): r for r in rb}
    common = sorted(set(ka) & set(kb))
    print(f"## Parity: {ta} against {tb}\n")
    print(f"{len(common)} stages in both; {len(set(ka) - set(kb))} only in the first, {len(set(kb) - set(ka))} only in the second.\n")
    diffs = collections.Counter()
    shown = 0
    lines = []
    for k in common:
        x, y = ka[k], kb[k]
        for col in ["units", "checks", "requests", "measured", "stopped"]:
            if x[col] != y[col]:
                diffs[col] += 1
                if shown < 40:
                    lines.append(f"| {short(k[0] + '/' + k[1], 60)} | {k[2]} | {col} | {x[col]} | {y[col]} |")
                    shown += 1
    for col in ["units", "checks", "requests", "measured", "stopped"]:
        print(f"- {col}: {diffs[col]} stages differ")
    if lines:
        print("\n| input | stage | column | first | second |\n|---|---|---|---:|---:|")
        print("\n".join(lines))
    only = sorted(set(ka) ^ set(kb))
    if only:
        print("\nIn one run only: " + ", ".join(f"{g}/{n} {s}" for g, n, s in only[:20]))
    print()


REFERENCE = [
    "platform-knsv-4442-005",
    "gantt 1500 chained four-year tasks without weekends",
    "nested activations",
    "long edges over a 250-rank chain",
    "three ranks of crossings",
    "packet 2000 fields",
]


def summary(paths, min_us):
    """One row per run: the extremes, and the same reference inputs everywhere (they are in every bundle)."""
    print("## Summary across runs\n")
    print("| run | inputs | largest legitimate units | slowest legitimate ms | slowest hostile ms | stages ≥ 1 ms: ns/unit min / median / max |")
    print("|---|---:|---|---|---|---|")
    refs = []
    for p in paths:
        title, rows = load(p)
        t = totals(rows)
        lg = [(k, v) for k, v in t.items() if legit(k[0])]
        ho = [(k, v) for k, v in t.items() if not legit(k[0])]
        big = max(lg, key=lambda kv: kv[1]["units"])
        slow = max(lg, key=lambda kv: kv[1]["wall"])
        hslow = max(ho, key=lambda kv: kv[1]["wall"])
        per = [r["wall_ns"] / r["units"] for r in rows if r["wall_ns"] >= 1_000_000 and r["units"] > 0]
        spread = f"{min(per):,.1f} / {statistics.median(per):,.0f} / {max(per):,.0f}" if per else "-"
        print(f"| {title} | {len(t)} | {fmt(big[1]['units'])} ({short(big[0][1], 28)}) | {ms(slow[1]['wall'])} ({short(slow[0][1], 28)}) | {ms(hslow[1]['wall'])} ({short(hslow[0][1], 28)}) | {spread} |")
        refs.append((title, {k[1]: v for k, v in t.items()}))
    print()
    print("Reference inputs, wall ms (work units):\n")
    print("| run | " + " | ".join(short(r, 30) for r in REFERENCE) + " |")
    print("|---|" + "---:|" * len(REFERENCE))
    for title, by in refs:
        cells = []
        for r in REFERENCE:
            v = by.get(r)
            cells.append(f"{ms(v['wall'])} ({fmt(v['units'])}{', ' + v['stopped'] if v['stopped'] else ''})" if v else "-")
        print(f"| {short(title, 60)} | " + " | ".join(cells) + " |")
    print()


def ratio(a, b, col_a, col_b):
    """How much longer the same stages take in run B than in run A (stages of at least 1 ms in A)."""
    ta, ra = load(a)
    tb, rb = load(b)
    kb = {(r["group"], r["name"], r["stage"]): r for r in rb}
    rs = []
    for r in ra:
        k = (r["group"], r["name"], r["stage"])
        if k in kb and r[col_a] >= 1_000_000 and kb[k][col_b] > 0:
            rs.append((kb[k][col_b] / r[col_a], k))
    rs.sort()
    v = [x for x, _ in rs]
    print(f"## {col_b} of {tb}\n## against {col_a} of {ta}\n")
    if not v:
        print("no stages in common\n")
        return
    print(f"{len(v)} stages: lowest {v[0]:.2f}, p10 {q(v, 0.1):.2f}, median {statistics.median(v):.2f}, p90 {q(v, 0.9):.2f}, highest {v[-1]:.2f}")
    print("lowest: " + "; ".join(f"{k[1]} {k[2]} {x:.2f}" for x, k in rs[:3]))
    print("highest: " + "; ".join(f"{k[1]} {k[2]} {x:.2f}" for x, k in rs[-3:]) + "\n")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--ratio", nargs=2, action="append", default=[], metavar=("A", "B"),
                    help="B's time over A's for the same stages (wall time; --ratio-of cpu_ns for CPU time)")
    ap.add_argument("--ratio-of", nargs=2, default=["wall_ns", "wall_ns"], metavar=("COL_A", "COL_B"))
    ap.add_argument("runs", nargs="*")
    ap.add_argument("--summary", action="store_true", help="one table across the runs instead of a report per run")
    ap.add_argument("--parity", nargs=2, action="append", default=[])
    ap.add_argument("--min-us", type=int, default=200)
    ap.add_argument("--top", type=int, default=12)
    args = ap.parse_args()
    if args.summary:
        summary(args.runs, args.min_us)
    else:
        for p in args.runs:
            report(p, args.min_us, args.top)
    for a, b in args.parity:
        parity(a, b)
    for a, b in args.ratio:
        ratio(a, b, *args.ratio_of)


if __name__ == "__main__":
    sys.exit(main())
