#!/usr/bin/env python3
"""Per-family code coverage tables (docs/testing.md, "Performance, size, coverage and mutation gates").

Reads a Kover (JaCoCo-format) XML report, an llvm-cov JSON export (MerfolkCore, from swift test on
macOS) and an xccov JSON report (MerfolkUIKit and MerfolkSwiftUI, from the iOS Simulator run), any
of them, and prints a Markdown table of line coverage per diagram family and per layer, then the
least-covered files.

usage: tools/coverage/coverage-table.py [--kotlin report.xml] [--swift export.json] [--xccov report.json] [--files N]

A file belongs to a family by its name's prefix (FlowParser.kt and LayoutFlowchart.swift are
flowchart, SequenceLayout.kt is sequence), so both languages land in the same rows; files no family
claims are "shared" (the planner, the scene builder, the theme, text measurement) and the view layers
are "android", "compose", "uikit" and "swiftui".
"""
import json
import os
import sys
import xml.etree.ElementTree as ET

USAGE = "usage: tools/coverage/coverage-table.py [--kotlin report.xml] [--swift export.json] [--xccov report.json] [--files N]"

# Longest prefix first wins. A family's files are named after it in both languages.
FAMILIES = [
    ("architecture", ["Architecture"]),
    ("block", ["Block"]),
    ("c4", ["C4"]),
    ("eventmodeling", ["EventModeling"]),
    ("class", ["Class"]),
    ("er", ["Er", "SceneEr"]),
    ("info", ["Info"]),
    ("flowchart", ["Flow", "LayoutFlowchart", "NodeShapes", "ShapeData", "EdgeData", "LayoutGraph"]),
    ("gantt", ["Gantt"]),
    ("gitgraph", ["GitGraph"]),
    ("ishikawa", ["Ishikawa"]),
    ("journey", ["Journey"]),
    ("kanban", ["Kanban"]),
    ("mindmap", ["Mindmap"]),
    ("packet", ["Packet"]),
    ("pie", ["Pie"]),
    ("quadrant", ["Quadrant"]),
    ("radar", ["Radar"]),
    ("requirement", ["Requirement"]),
    ("sankey", ["Sankey"]),
    ("sequence", ["Sequence"]),
    ("state", ["State"]),
    ("timeline", ["Timeline"]),
    ("treemap", ["Treemap"]),
    ("xychart", ["XyChart"]),
]


def family_of(path):
    """The family or layer a source file belongs to, from its path."""
    norm = path.replace("\\", "/")
    name = os.path.basename(norm)
    if "/merfolk/compose/" in norm or "/MerfolkSwiftUI/" in norm:
        return "compose" if norm.endswith(".kt") else "swiftui"
    if "/merfolk/android/" in norm or "/MerfolkUIKit/" in norm:
        return "android" if norm.endswith(".kt") else "uikit"
    if "/layout/pele/" in norm or "/Layout/Pele/" in norm or name.startswith("Pele"):
        return "pele layout"
    best = None
    for family, prefixes in FAMILIES:
        for prefix in prefixes:
            if name.startswith(prefix) and (best is None or len(prefix) > len(best[1])):
                best = (family, prefix)
    return best[0] if best else "shared"


def kotlin_files(path):
    """{source path: (covered lines, total lines)} from a Kover/JaCoCo XML report."""
    root = ET.parse(path).getroot()
    result = {}
    for package in root.iter("package"):
        pkg = package.get("name")
        for sf in package.findall("sourcefile"):
            covered = missed = 0
            for c in sf.findall("counter"):
                if c.get("type") == "LINE":
                    covered = int(c.get("covered"))
                    missed = int(c.get("missed"))
            result[f"{pkg}/{sf.get('name')}"] = (covered, covered + missed)
    return result


def swift_files(path):
    """{source path: (covered lines, total lines)} from `llvm-cov export` JSON, package sources only."""
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    result = {}
    for d in data["data"]:
        for entry in d["files"]:
            name = entry["filename"]
            if "/swift/Sources/" not in name:
                continue
            lines = entry["summary"]["lines"]
            result[name[name.index("/swift/Sources/") + 1:]] = (lines["covered"], lines["count"])
    return result


def xccov_files(path):
    """{source path: (covered lines, total lines)} from `xccov view --report --json`, the view layers only."""
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    result = {}
    for target in data.get("targets", []):
        for entry in target.get("files", []):
            name = entry["path"]
            if "/swift/Sources/MerfolkUIKit/" not in name and "/swift/Sources/MerfolkSwiftUI/" not in name:
                continue
            result[name[name.index("/swift/Sources/") + 1:]] = (entry["coveredLines"], entry["executableLines"])
    return result


def by_family(files):
    rows = {}
    for path, (covered, total) in files.items():
        f = family_of(path)
        c, t = rows.get(f, (0, 0))
        rows[f] = (c + covered, t + total)
    return rows


def pct(covered, total):
    return f"{100.0 * covered / total:.1f}%" if total else "n/a"


def main(argv):
    kotlin = swift = None
    count = 15
    args = argv[1:]
    while args:
        flag = args.pop(0)
        if flag == "--kotlin" and args:
            kotlin = kotlin_files(args.pop(0))
        elif flag == "--swift" and args:
            swift = {**(swift or {}), **swift_files(args.pop(0))}
        elif flag == "--xccov" and args:
            swift = {**(swift or {}), **xccov_files(args.pop(0))}
        elif flag == "--files" and args:
            count = int(args.pop(0))
        else:
            print(USAGE, file=sys.stderr)
            return 2
    if kotlin is None and swift is None:
        print(USAGE, file=sys.stderr)
        return 2
    sides = [(n, by_family(files)) for n, files in (("Kotlin", kotlin), ("Swift", swift)) if files is not None]
    names = sorted({f for _, rows in sides for f in rows}, key=lambda f: (f in ("shared", "pele layout", "android", "compose", "uikit", "swiftui"), f))
    header = "| Family or layer | " + " | ".join(f"{n} lines | {n} covered" for n, _ in sides) + " |"
    print(header)
    print("|" + "---|" * (1 + 2 * len(sides)))
    totals = [(0, 0) for _ in sides]
    for f in names:
        cells = []
        for i, (_, rows) in enumerate(sides):
            c, t = rows.get(f, (0, 0))
            totals[i] = (totals[i][0] + c, totals[i][1] + t)
            cells.append(f"{t} | {pct(c, t)}" if t else "- | -")
        print(f"| {f} | " + " | ".join(cells) + " |")
    print("| **all** | " + " | ".join(f"{t} | **{pct(c, t)}**" for c, t in totals) + " |")
    for n, files in (("Kotlin", kotlin), ("Swift", swift)):
        if not files:
            continue
        print()
        print(f"Least-covered {n} files (at least 50 lines), by uncovered lines:")
        print()
        print("| File | Lines | Covered | Uncovered |")
        print("|---|---|---|---|")
        ranked = sorted(((t - c, path, c, t) for path, (c, t) in files.items() if t >= 50), reverse=True)
        for missed, path, c, t in ranked[:count]:
            print(f"| {os.path.basename(path)} | {t} | {pct(c, t)} | {missed} |")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
