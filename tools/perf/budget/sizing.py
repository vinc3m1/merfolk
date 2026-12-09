#!/usr/bin/env python3
"""Sizing the work budget (docs/design/2026-12-01-render-limits.md, section "Sizing the budget").

Reads what the performance gate and the render-limits probe wrote and prints the tables of that
section as Markdown:

    python3 tools/perf/budget/sizing.py units [--chat CHAT_RUN.tsv]
        Units per view render (the parse and its larger scene, as RenderPipelineTest counts them) from
        tools/perf/work-units.tsv: percentiles over the Mermaid-harvested corpus, over every
        conformance fixture less the fuzz regressions, and by family; the 20 largest; the same for the
        chat set (tools/perf/budget/chat/, the gate's `chat` inputs), or with --chat for a probe run
        over it (through inputs.py --extra).

    python3 tools/perf/budget/sizing.py time RUN.tsv [RUN.tsv ...]
        Time per unit on each probe run (Budget.kt, Budget.swift; one file per target): the median over
        the corpus's stages charging 256 units or more (the gate's), per view render over legitimate
        renders of 1 ms or more, and every hostile, audit and chat input's view render: units, CPU
        time, ns per unit.

    python3 tools/perf/budget/sizing.py memory MEM.tsv [MEM.tsv ...]
        Peak memory per view render against its units (memory.py's output): bytes per unit.

    python3 tools/perf/budget/sizing.py options --run TARGET=RUN.tsv ... [--budget N ...]
        For each budget: which legitimate, chat, hostile and audit inputs fail, the headroom, and the
        time each target takes to reach the budget on the inputs that do.

A view render is the lenient parse and one scene on one Control (the views' render, `validate`'s
too); which scene depends on the view's target (as authored, or the phone fit), so the larger of the
two is taken, as the headroom test does.
"""

import argparse
import collections
import os
import statistics
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
WORK_UNITS = os.path.join(ROOT, "tools", "perf", "work-units.tsv")
FIXTURES = os.path.join(ROOT, "conformance", "fixtures")
NOT_LEGITIMATE = {"hostile", "audit", "regression", "fuzz-regressions", "scale", "chat"}
CHAT_GROUPS = ("extra/chat", "chat")

# The first word of a diagram's header, to its family.
HEADERS = {
    "graph": "flowchart", "flowchart": "flowchart", "flowchart-elk": "flowchart",
    "sequencediagram": "sequence", "classdiagram": "class", "classdiagram-v2": "class",
    "statediagram": "state", "statediagram-v2": "state", "erdiagram": "er", "gantt": "gantt",
    "pie": "pie", "journey": "journey", "gitgraph": "gitgraph", "mindmap": "mindmap",
    "timeline": "timeline", "quadrantchart": "quadrant", "requirementdiagram": "requirement",
    "requirement": "requirement", "sankey-beta": "sankey", "sankey": "sankey",
    "xychart-beta": "xychart", "xychart": "xychart", "block-beta": "block", "block": "block",
    "packet-beta": "packet", "packet": "packet", "architecture-beta": "architecture",
    "architecture": "architecture", "kanban": "kanban", "radar-beta": "radar", "radar": "radar",
    "c4context": "c4", "c4container": "c4", "c4component": "c4", "c4dynamic": "c4", "c4deployment": "c4",
    "eventmodeling": "eventmodeling",
}


def family(source):
    lines = source.replace("\r\n", "\n").split("\n")
    i = 0
    # Front matter.
    while i < len(lines) and not lines[i].strip():
        i += 1
    if i < len(lines) and lines[i].strip() == "---":
        i += 1
        while i < len(lines) and lines[i].strip() != "---":
            i += 1
        i += 1
    directive = False
    for line in lines[i:]:
        s = line.strip()
        if directive:
            directive = "}%%" not in s
            continue
        if s.startswith("%%{") and "}%%" not in s:
            directive = True
            continue
        if not s or s.startswith("%%"):
            continue
        word = s.split()[0].rstrip(":;").lower()
        return HEADERS.get(word, "other")
    return "empty"


def fixture_source(key):
    d, name = key.split("/", 1)
    for dd in ("mermaid-" + d, d):
        p = os.path.join(FIXTURES, dd, name, "source.mmd")
        if os.path.isfile(p):
            with open(p, encoding="utf-8") as fh:
                return dd, fh.read()
    return None, None


def harvested_dirs():
    return {d[len("mermaid-"):] for d in os.listdir(FIXTURES) if d.startswith("mermaid-")}


def load_work_units(path=WORK_UNITS):
    rows = []
    with open(path, encoding="utf-8") as fh:
        for line in fh:
            if line.startswith("#") or line.startswith("input\t") or not line.strip():
                continue
            c = line.rstrip("\n").split("\t")
            parse, scene, adaptive = int(c[1]), int(c[2]), int(c[3])
            rows.append({"key": c[0], "group": c[0].split("/", 1)[0], "parse": parse, "scene": scene,
                         "adaptive": adaptive, "render": parse + max(scene, adaptive)})
    return rows


def pct(sorted_values, p):
    """Nearest rank."""
    if not sorted_values:
        return 0
    k = max(0, min(len(sorted_values) - 1, int(-(-p * len(sorted_values) // 100)) - 1))
    return sorted_values[k]


def summary_row(label, values):
    v = sorted(values)
    return f"| {label} | {len(v):,} | {pct(v, 50):,} | {pct(v, 90):,} | {pct(v, 99):,} | {pct(v, 99.9):,} | {v[-1] if v else 0:,} |"


HEAD = "| Set | Renders | p50 | p90 | p99 | p99.9 | max |\n|---|---:|---:|---:|---:|---:|---:|"


# --- probe runs ---------------------------------------------------------------------------------

def load_run(path):
    title, header, rows = "", None, []
    with open(path, encoding="utf-8") as fh:
        for line in fh:
            line = line.rstrip("\n")
            if line.startswith("#"):
                title = title or line[1:].strip()
                continue
            cols = line.split("\t")
            if header is None:
                header = cols
                continue
            r = dict(zip(header, cols))
            for k in ("length", "units", "checks", "requests", "measured", "wall_ns", "cpu_ns", "gap_ns"):
                r[k] = int(r[k])
            rows.append(r)
    return title, rows


def renders(rows):
    """Per input: the view render (parse + the scene with more units), its CPU and wall time."""
    by = collections.OrderedDict()
    for r in rows:
        by.setdefault((r["group"], r["name"]), {})[r["stage"]] = r
    out = []
    for (group, name), st in by.items():
        p = st.get("parse")
        if p is None:
            continue
        scenes = [st[s] for s in ("scene", "adaptive") if s in st]
        s = max(scenes, key=lambda x: (x["units"], x["cpu_ns"])) if scenes else None
        units = p["units"] + (s["units"] if s else 0)
        cpu = p["cpu_ns"] + (s["cpu_ns"] if s else 0)
        wall = p["wall_ns"] + (s["wall_ns"] if s else 0)
        stopped = p["stopped"] or (s["stopped"] if s else "")
        out.append({"group": group, "name": name, "units": units, "cpu": cpu, "wall": wall, "stopped": stopped,
                    "stages": st})
    return out


def legit_group(group):
    return group.startswith("corpus/") and group != "corpus/fuzz-regressions"


def corpus_median(rows):
    """The gate's median: corpus stages (less fuzz regressions) charging 256 units or more."""
    v = [r["cpu_ns"] / r["units"] for r in rows if legit_group(r["group"]) and r["units"] >= 256 and r["cpu_ns"] > 0]
    return statistics.median(v) if v else float("nan"), len(v)


def cmd_units(args):
    rows = load_work_units(args.work_units)
    harvested = harvested_dirs()
    legit = [r for r in rows if r["group"] not in NOT_LEGITIMATE]
    for r in legit:
        d, src = fixture_source(r["key"])
        r["dir"] = d
        r["family"] = family(src) if src is not None else "?"
        r["length"] = len(src) if src is not None else 0
    harv = [r for r in legit if r["group"] in harvested]
    print("### Units per view render\n")
    print(HEAD)
    print(summary_row("Mermaid-harvested corpus", [r["render"] for r in harv]))
    print(summary_row("Every conformance fixture less the fuzz regressions", [r["render"] for r in legit]))
    print(summary_row("merfolk's own fixtures", [r["render"] for r in legit if r["group"] not in harvested]))
    scale = [r for r in rows if r["group"] == "scale"]
    print(summary_row("Generated scale inputs (40 and 160 elements)", [r["render"] for r in scale]))
    print("\n### By family (every conformance fixture less the fuzz regressions)\n")
    print("| Family | Renders | p50 | p90 | p99 | max | Largest |\n|---|---:|---:|---:|---:|---:|---|")
    fam = collections.defaultdict(list)
    for r in legit:
        fam[r["family"]].append(r)
    for f in sorted(fam, key=lambda f: -max(x["render"] for x in fam[f])):
        v = sorted(x["render"] for x in fam[f])
        top = max(fam[f], key=lambda x: x["render"])
        print(f"| {f} | {len(v):,} | {pct(v, 50):,} | {pct(v, 90):,} | {pct(v, 99):,} | {v[-1]:,} | `{top['key']}` |")
    print("\n### The 20 largest legitimate renders\n")
    print("| # | Input | Family | Source (UTF-16 units) | Parse | Scene / adaptive | Render |\n|---:|---|---|---:|---:|---:|---:|")
    for i, r in enumerate(sorted(legit, key=lambda x: -x["render"])[:20], 1):
        print(f"| {i} | `{r['key']}` | {r['family']} | {r['length']:,} | {r['parse']:,} | {r['scene']:,} / {r['adaptive']:,} | {r['render']:,} |")
    chat = chat_renders(args, rows)
    if chat:
        print("\n### Chat set\n")
        print(HEAD)
        print(summary_row("Chat-reply diagrams", [u for _, u in chat]))
        print("\n| Input | Units |\n|---|---:|")
        for name, units in sorted(chat, key=lambda x: -x[1]):
            print(f"| {name} | {units:,} |")


def chat_renders(args, rows):
    """The chat set's view renders as (name, units): from the probe run --chat names, else the gate's
    `chat` inputs in work-units.tsv."""
    if args.chat:
        _, run = load_run(args.chat)
        return [(x["name"], x["units"]) for x in renders(run) if x["group"] in CHAT_GROUPS]
    return [(r["key"].split("/", 1)[1], r["render"]) for r in rows if r["group"] == CHAT_GROUPS[1]]


def cmd_time(args):
    for path in args.runs:
        title, rows = load_run(path)
        med, n = corpus_median(rows)
        rs = renders(rows)
        leg = [x for x in rs if legit_group(x["group"]) and x["cpu"] >= 1_000_000 and x["units"] > 0]
        per = sorted(x["cpu"] / x["units"] for x in leg)
        print(f"\n### {title}\n")
        print(f"- corpus median per unit (stages of 256 units or more, n = {n}): **{med:.0f} ns**")
        if per:
            print(f"- legitimate view renders of 1 ms or more (n = {len(per)}): ns per unit p10 {pct(per, 10):.0f}, "
                  f"median {pct(per, 50):.0f}, p90 {pct(per, 90):.0f}, max {per[-1]:.0f}")
        big = sorted((x for x in rs if legit_group(x["group"])), key=lambda x: -x["units"])[:5]
        slow = sorted((x for x in rs if legit_group(x["group"])), key=lambda x: -x["cpu"])[:5]
        print("- largest legitimate renders: " + "; ".join(f"`{x['group'][7:]}/{x['name']}` {x['units']:,} units {x['cpu'] / 1e6:.1f} ms" for x in big))
        print("- slowest legitimate renders: " + "; ".join(f"`{x['group'][7:]}/{x['name']}` {x['units']:,} units {x['cpu'] / 1e6:.1f} ms" for x in slow))
        chat = [x for x in rs if x["group"] in CHAT_GROUPS]
        if chat:
            mx = max(chat, key=lambda x: x["cpu"])
            print(f"- chat set: {len(chat)} renders, total {sum(x['cpu'] for x in chat) / 1e6:.1f} ms, slowest `{mx['name']}` {mx['cpu'] / 1e6:.2f} ms ({mx['units']:,} units)")
        print("\n| Input | Units | Stopped | CPU ms | ns/unit | × median |\n|---|---:|---|---:|---:|---:|")
        for x in sorted((x for x in rs if not legit_group(x["group"]) and x["group"] not in CHAT_GROUPS and x["units"] >= 100_000),
                        key=lambda x: -x["units"]):
            print(f"| {x['group']}/{x['name']} | {x['units']:,} | {x['stopped']} | {x['cpu'] / 1e6:.1f} | {x['cpu'] / x['units']:.0f} | {x['cpu'] / x['units'] / med:.2f} |")


def cmd_memory(args):
    for path in args.runs:
        print(f"\n### {path}\n")
        print("| Input | Units | Peak above baseline (MB) | Bytes per unit |\n|---|---:|---:|---:|")
        with open(path, encoding="utf-8") as fh:
            header = None
            for line in fh:
                if line.startswith("#"):
                    continue
                c = line.rstrip("\n").split("\t")
                if header is None:
                    header = c
                    continue
                r = dict(zip(header, c))
                units, peak = int(r["units"]), int(r["peak_bytes"])
                print(f"| {r['input']} | {units:,} | {peak / 1e6:.1f} | {peak / units if units else 0:.0f} |")


def cmd_options(args):
    rows = load_work_units(args.work_units)
    harvested = harvested_dirs()
    legit = [r for r in rows if r["group"] not in NOT_LEGITIMATE]
    harv = [r for r in legit if r["group"] in harvested]
    hostile = [r for r in rows if r["group"] in ("hostile", "audit")]
    chat = [u for _, u in chat_renders(args, rows)]
    lv = sorted(r["render"] for r in legit)
    largest, p999 = lv[-1], pct(lv, 99.9)
    runs = {}
    for spec in args.run:
        name, path = spec.split("=", 1)
        _, rr = load_run(path)
        runs[name] = {(x["group"], x["name"]): x for x in renders(rr)}
    for b in args.budget:
        fail_l = sum(1 for r in legit if r["render"] > b)
        fail_h = sum(1 for r in harv if r["render"] > b)
        fail_c = sum(1 for u in chat if u > b)
        print(f"\n### Budget {b:,}\n")
        print(f"- headroom: {b / largest:.0f}× the largest legitimate render ({largest:,}), {b / p999:.0f}× p99.9 ({p999:,})")
        print(f"- fail: {fail_h} of {len(harv)} harvested, {fail_l} of {len(legit)} conformance fixtures, {fail_c} of {len(chat)} chat")
        stop = [r for r in hostile if r["render"] > b]
        print(f"- hostile and audit inputs that stop: " + ", ".join(f"`{r['key']}` ({r['render']:,})" for r in sorted(stop, key=lambda r: -r["render"])))
        for name, by in runs.items():
            worst = []
            for r in hostile:
                g, n = r["key"].split("/", 1)
                for key in ((g, n), ("extra/uncharged", n)):
                    x = by.get(key)
                    if x and x["units"] > 0:
                        t = x["cpu"] / x["units"] * min(b, r["render"])
                        worst.append((t, r["key"], x["cpu"] / x["units"]))
                        break
            worst.sort(reverse=True)
            print(f"- {name}: slowest to finish or reach the budget: " + "; ".join(f"`{k}` {t / 1e9:.2f} s ({npu:.0f} ns/unit)" for t, k, npu in worst[:4]))


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    u = sub.add_parser("units")
    u.add_argument("--work-units", default=WORK_UNITS)
    u.add_argument("--chat")
    t = sub.add_parser("time")
    t.add_argument("runs", nargs="+")
    m = sub.add_parser("memory")
    m.add_argument("runs", nargs="+")
    o = sub.add_parser("options")
    o.add_argument("--work-units", default=WORK_UNITS)
    o.add_argument("--chat")
    o.add_argument("--run", action="append", default=[])
    o.add_argument("--budget", action="append", type=int, default=[])
    args = ap.parse_args()
    {"units": cmd_units, "time": cmd_time, "memory": cmd_memory, "options": cmd_options}[args.cmd](args)


if __name__ == "__main__":
    main()
