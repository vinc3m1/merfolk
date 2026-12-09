#!/usr/bin/env python3
"""The README's table of diagram families, made from the cores' family registry and the corpus.

usage: tools/readme-families.py --check | --write

The table between `<!-- families:begin -->` and `<!-- families:end -->` in README.md lists every
family of the cores' family registry (`Families.ALL` in kotlin/merfolk-core/.../families/Families.kt,
each family's `diagramType` in its <Name>Family.kt; `Families.all` in
swift/Sources/MerfolkCore/Families/Families.swift, which must list the same families in the same order;
each file is found by its name anywhere in its core),
with how many of the family's harvested Mermaid sources (conformance/fixtures/mermaid-<family>/)
each core agrees with Mermaid 12.2.0 on: a fixture agrees unless it is pending in that language
(`pendingIn`) or marked as a deliberate difference (`mermaidException`). The words of each row (name,
headers, notes) are in FAMILIES below; a family in the registry but not here, or here but not in the
registry, is an error.

--check (the CI stage-map job, every run) fails when the README's table is not what --write would
write, or when the README still calls merfolk flowchart-only. --write rewrites the table.
"""
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
README = os.path.join(ROOT, "README.md")
KOTLIN_CORE = os.path.join(ROOT, "kotlin", "merfolk-core", "src", "main", "kotlin", "com", "makeramen", "merfolk", "core")
SWIFT_CORE = os.path.join(ROOT, "swift", "Sources", "MerfolkCore")
FIXTURES = os.path.join(ROOT, "conformance", "fixtures")
BEGIN = "<!-- families:begin -->"
END = "<!-- families:end -->"

# modelType: (name, first words, notes and known gaps). In the registry's order.
FAMILIES = {
    "flowchart": ("Flowchart", ["flowchart", "graph"],
                  "Every node shape, edge kind, subgraphs, `classDef`/`style`/`linkStyle`, `click` (as data), Markdown labels. Laid out with Pele's layered layout, not dagre, so positions differ from Mermaid's. `flowchart-elk` and `layout: elk` get the same layout, with a note: ELK is not ported. Not yet: icons and images are drawn as placeholder boxes."),
    "sequence": ("Sequence", ["sequenceDiagram"],
                 "The whole syntax: participant types, boxes, every arrow, activations, notes, every block, `autonumber`, `create`/`destroy`. On a phone the participant row stays pinned. Link menus are kept as data."),
    "state": ("State", ["stateDiagram", "stateDiagram-v2"],
              "Composite states, regions, fork/join/choice, notes. One harvested source's model differs from Mermaid's."),
    "class": ("Class", ["classDiagram", "classDiagram-v2"],
              "Members, generics, every relation, lollipops, namespaces, notes."),
    "er": ("Entity relationship", ["erDiagram"],
           "Attributes, keys, every cardinality, subgraphs, styles. `er:` settings are not used yet."),
    "pie": ("Pie", ["pie"],
            "`showData`, donut, legend position, highlighted slice."),
    "gantt": ("Gantt", ["gantt"],
              "Every setting Mermaid reads, `after`/`until`, excludes. The today line only when the app passes the time. Frontmatter with multi-line quoted values is not read yet."),
    "mindmap": ("Mindmap", ["mindmap"],
                "Every node shape, Markdown labels. `::icon()` is kept as data, not drawn."),
    "timeline": ("Timeline", ["timeline"],
                 "Sections, periods with many events, left to right or down."),
    "gitGraph": ("Git graph", ["gitGraph"],
                 "Commits, branches, merges, cherry-picks, tags, `LR`/`TB`/`BT`."),
    "journey": ("User journey", ["journey"],
                "Sections, scores, people; on a phone the tasks stack as cards. `journey:` settings are not used yet."),
    "quadrant": ("Quadrant chart", ["quadrantChart"],
                 "Axes, quadrants, styled points."),
    "xychart": ("XY chart", ["xychart", "xychart-beta"],
                "Bars, lines, horizontal charts, Mermaid's axes and ticks."),
    "radar": ("Radar", ["radar-beta"],
              "Curves, axes, graticules, legend."),
    "sankey": ("Sankey", ["sankey", "sankey-beta"],
               "d3-sankey's layout, every link colour mode. A link that would close a loop is left out (Mermaid fails)."),
    "block": ("Block", ["block", "block-beta"],
              "Columns, spans, nested blocks, every block shape and arrow."),
    "packet": ("Packet", ["packet", "packet-beta"],
               "Fields by range or `+bits`, Mermaid's row packing."),
    "architecture": ("Architecture", ["architecture-beta"],
                     "Groups, services, junctions, edges between named sides. A deterministic grid in place of Mermaid's force layout; Mermaid's built-in icons only (others are labelled placeholders, never fetched)."),
    "kanban": ("Kanban", ["kanban"],
               "Columns, cards with ticket, assignee and priority; a card's tap carries its ticket link."),
    "requirement": ("Requirement", ["requirementDiagram"],
                    "Every requirement kind, elements, the seven relationships, styles."),
    "c4": ("C4", ["C4Context", "C4Container", "C4Component", "C4Dynamic", "C4Deployment"],
           "Every element, boundary and relationship, Mermaid's C4 grid and shapes."),
}


def core_file(core, name):
    """The text of the file called `name` in the core under `core`, in whichever folder it is."""
    found = [os.path.join(d, name) for d, _, files in os.walk(core) if name in files]
    if len(found) != 1:
        raise SystemExit("error: %d files named %s under %s" % (len(found), name, os.path.relpath(core, ROOT)))
    with open(found[0], encoding="utf-8") as f:
        return f.read()


def kotlin_registry():
    """The model types of Families.ALL, in its order: each family object's `diagramType` constant's name."""
    def read(name):
        return core_file(KOTLIN_CORE, name)
    families = read("Families.kt")
    body = families[families.index("val ALL: List<DiagramFamily<*>> = listOf("):]
    body = body[:body.index("\n    )")]
    names = re.findall(r"^\s+(\w+Family),$", body, re.M)
    constants = dict(re.findall(r'@JvmField public val (\w+): DiagramType = DiagramType\("([^"]+)"\)', read("DiagramType.kt")))
    types = []
    for n in names:
        m = re.search(r"override val diagramType: DiagramType = DiagramType\.(\w+)", read(n + ".kt"))
        types.append(constants[m.group(1)] if m else "?" + n)
    return types


def swift_registry():
    """The model types of Families.all, in its order: each family enum's `diagramType` constant's name."""
    def read(name):
        return core_file(SWIFT_CORE, name)
    families = read("Families.swift")
    body = families[families.index("static let all: [any DiagramFamily.Type] = ["):]
    body = body[:body.index("\n    ]")]
    names = re.findall(r"^\s+(\w+Family)\.self,$", body, re.M)
    constants = dict(re.findall(r'public static let (\w+) = DiagramType\("([^"]+)"\)', read("DiagramType.swift")))
    types = []
    for n in names:
        m = re.search(r"static let diagramType = DiagramType\.(\w+)", read(n + ".swift"))
        types.append(constants[m.group(1)] if m else "?" + n)
    return types


def registry():
    kotlin = kotlin_registry()
    swift = swift_registry()
    problems = []
    if kotlin != swift:
        problems.append(f"the family registry differs between Kotlin {kotlin} and Swift {swift}")
    missing = [f for f in kotlin if f not in FAMILIES]
    extra = [f for f in FAMILIES if f not in kotlin]
    if missing:
        problems.append(f"families in the registry with no row in tools/readme-families.py: {missing}")
    if extra:
        problems.append(f"rows in tools/readme-families.py for no family in the registry: {extra}")
    return kotlin, problems


def agreement(model_type):
    folder = "mermaid-" + model_type.lower()
    path = os.path.join(FIXTURES, folder)
    total = 0
    pending = {"kotlin": 0, "swift": 0}
    exceptions = 0
    for name in sorted(os.listdir(path)):
        fixture = os.path.join(path, name, "fixture.json")
        if not os.path.isfile(fixture):
            continue
        total += 1
        with open(fixture, encoding="utf-8") as f:
            d = json.load(f)
        for lang in pending:
            if lang in d.get("pendingIn", []):
                pending[lang] += 1
        if "mermaidException" in d and not d.get("pendingIn"):
            exceptions += 1
    return folder, total, total - pending["kotlin"] - exceptions, total - pending["swift"] - exceptions


def table(families):
    rows = [
        "| Diagram | Starts with | Agrees with Mermaid 12.2.0 (Kotlin / Swift) | Notes and known gaps |",
        "|---|---|---|---|",
    ]
    for t in families:
        name, words, notes = FAMILIES[t]
        folder, total, k, s = agreement(t)
        counts = f"{k:,} / {s:,}" if k != s else f"{k:,}"
        link = f"[{counts} of {total:,}](conformance/fixtures/{folder}/)"
        rows.append(f"| {name} | {', '.join('`' + w + '`' for w in words)} | {link} | {notes} |")
    return "\n".join(rows)


def main(argv):
    if argv not in (["--check"], ["--write"]):
        print(__doc__)
        return 2
    families, problems = registry()
    with open(README, encoding="utf-8") as f:
        readme = f.read()
    if BEGIN not in readme or END not in readme:
        problems.append(f"README.md has no {BEGIN} … {END} block")
    if re.search(r"flowcharts? only", readme, re.I):
        problems.append("README.md still says 'flowcharts only'")
    if problems:
        for p in problems:
            print("readme-families: " + p)
        return 1
    start = readme.index(BEGIN) + len(BEGIN)
    end = readme.index(END)
    want = "\n" + table(families) + "\n"
    if readme[start:end] == want:
        print(f"readme-families: README.md lists the {len(families)} families of the registry, counts current")
        return 0
    if argv == ["--write"]:
        with open(README, "w", encoding="utf-8") as f:
            f.write(readme[:start] + want + readme[end:])
        print(f"readme-families: wrote the table of {len(families)} families to README.md")
        return 0
    print("readme-families: README.md's family table is out of date (a family, or a corpus's agreement, changed).")
    print("readme-families: run tools/readme-families.py --write and commit README.md.")
    return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
