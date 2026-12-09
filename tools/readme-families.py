#!/usr/bin/env python3
"""The README's table of diagram families, made from the cores' family registry and the corpus.

usage: tools/readme-families.py --check | --write

The tables between `<!-- families:begin -->` and `<!-- families:end -->` in README.md list every
family of the cores' family registry (`Families.ALL` in kotlin/merfolk-core/.../families/Families.kt,
each family's `diagramType` in its <Name>Family.kt; `Families.all` in
swift/Sources/MerfolkCore/Families/Families.swift, which must list the same families in the same order;
each file is found by its name anywhere in its core),
with how many of the family's harvested Mermaid sources (conformance/fixtures/mermaid-<family>/)
each core agrees with Mermaid 12.2.0 on: a fixture agrees unless it is pending in that language
(`pendingIn`) or marked as a deliberate difference (`mermaidException`). The words of each row (name,
headers, notes) are in FAMILIES below; a family in the registry but not here, or here but not in the
registry, is an error.

There are two tables, one for the families Mermaid 12.2.0 calls stable and one for those it still calls
beta. Which is which is MERMAID_MATURITY below, the one place it is recorded
(docs/decisions/0013-mermaid-beta-diagram-types.md). A family with no entry there is an error too, so
a new family must choose.

--check (the CI stage-map job, every run) fails when the README's tables are not what --write would
write, or when the README still calls merfolk flowchart-only. --write rewrites the tables.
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
              "Composite states, regions, fork/join/choice, notes."),
    "class": ("Class", ["classDiagram", "classDiagram-v2"],
              "Members, generics, every relation, lollipops, namespaces, notes."),
    "er": ("Entity relationship", ["erDiagram"],
           "Attributes, keys, every cardinality, subgraphs, styles. The `er:` settings Mermaid's renderer reads: the entity paddings, minimum width and spacing."),
    "pie": ("Pie", ["pie"],
            "`showData`, donut, legend position, highlighted slice."),
    "gantt": ("Gantt", ["gantt"],
              "Every setting Mermaid reads, `after`/`until`, excludes. The today line only when the app passes the time."),
    "mindmap": ("Mindmap", ["mindmap"],
                "Every node shape, Markdown labels. `::icon()` is kept as data, not drawn."),
    "timeline": ("Timeline", ["timeline"],
                 "Sections, periods with many events, left to right or down."),
    "gitGraph": ("Git graph", ["gitGraph"],
                 "Commits, branches, merges, cherry-picks, tags, `LR`/`TB`/`BT`."),
    "journey": ("User journey", ["journey"],
                "Sections, scores, people; on a phone the tasks stack as cards. The `journey:` settings Mermaid's renderer reads: margins, box sizes, the title's size and colour, `textPlacement`."),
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
    "info": ("Info", ["info"],
             "The Mermaid version merfolk follows, drawn as Mermaid draws its own; `showInfo` changes nothing, as in Mermaid."),
    "ishikawa": ("Ishikawa (fishbone)", ["ishikawa", "ishikawa-beta"],
                 "The effect and causes nested by indentation, Mermaid's fishbone geometry; on a phone the causes run down as an outline. The hand-drawn look is not drawn. Mermaid's page warns that the syntax may change in a later Mermaid release."),
    "eventmodeling": ("Event modeling", ["eventmodeling"],
                      "Every frame and entity type, namespaced streams, data blocks and inline values, Mermaid's swimlanes and arrows; on a phone the timeline runs down. Notes, entities and given-when-then lists are kept as data, not drawn, as in Mermaid."),
}


# Whether Mermaid 12.2.0 calls each family stable or beta: the README's two tables. The test
# (docs/decisions/0013-mermaid-beta-diagram-types.md): a family is beta when Mermaid takes it only
# under a keyword ending in `-beta`. A type that graduated and still takes its old `-beta` keyword as
# an alias (sankey, xychart, block, packet) is stable; so are C4, mindmap and timeline, whose
# documentation pages keep an old "experimental" note but whose keywords have no `-beta` form.
# Re-check on every Mermaid upgrade (tools/oracle/README.md, "Upgrading Mermaid").
STABLE = "stable"
BETA = "beta"
MERMAID_MATURITY = {
    "flowchart": STABLE,
    "sequence": STABLE,
    "state": STABLE,
    "class": STABLE,
    "er": STABLE,
    "pie": STABLE,
    "gantt": STABLE,
    "mindmap": STABLE,
    "timeline": STABLE,
    "gitGraph": STABLE,
    "journey": STABLE,
    "quadrant": STABLE,
    "xychart": STABLE,      # `xychart`; `xychart-beta` is an old alias
    "radar": BETA,          # only `radar-beta`: `radar` is no diagram type
    "sankey": STABLE,       # `sankey`; `sankey-beta` is an old alias
    "block": STABLE,        # `block`; `block-beta` is an old alias
    "packet": STABLE,       # `packet`; `packet-beta` is an old alias
    "architecture": BETA,   # the detector matches `architecture`, but the grammar takes only `architecture-beta`
    "kanban": STABLE,
    "requirement": STABLE,
    "c4": STABLE,           # the docs' "experimental" note is old; the keywords have no `-beta` form
    "info": STABLE,
    "ishikawa": STABLE,     # `ishikawa` and `ishikawa-beta` both, from its first commit; but Mermaid's page warns
                            # "Its syntax may evolve" and its examples use `ishikawa-beta`: a close call the owner
                            # may overturn (docs/decisions/0013-mermaid-beta-diagram-types.md)
    "eventmodeling": STABLE,  # only `eventmodeling`: the keyword has no `-beta` form
}

# Each table's heading and the line under it, in the README's order.
GROUPS = [
    (STABLE, "Stable in Mermaid",
     "Diagram types Mermaid 12.2.0 calls stable. Where Mermaid still takes an old `-beta` keyword too, merfolk reads both."),
    (BETA, "Beta in Mermaid",
     "Diagram types Mermaid 12.2.0 still calls beta: it takes them only under a keyword ending in `-beta`. "
     "merfolk follows Mermaid's beta grammar, which may change in a later Mermaid release."),
]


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
    unsorted = [f for f in kotlin if f not in MERMAID_MATURITY]
    if unsorted:
        problems.append("families with no MERMAID_MATURITY entry in tools/readme-families.py (stable or beta "
                        f"in Mermaid; see docs/decisions/0013-mermaid-beta-diagram-types.md): {unsorted}")
    stray = [f for f in MERMAID_MATURITY if f not in kotlin]
    if stray:
        problems.append(f"MERMAID_MATURITY entries in tools/readme-families.py for no family in the registry: {stray}")
    bad = [f for f, m in MERMAID_MATURITY.items() if m not in (STABLE, BETA)]
    if bad:
        problems.append(f"MERMAID_MATURITY entries in tools/readme-families.py that are neither stable nor beta: {bad}")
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


def tables(families):
    """Both tables, each under its heading and line, with the families in the registry's order."""
    parts = []
    for maturity, heading, line in GROUPS:
        group = [f for f in families if MERMAID_MATURITY[f] == maturity]
        parts.append(f"### {heading}\n\n{line}\n\n{table(group)}")
    return "\n\n".join(parts)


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
    want = "\n" + tables(families) + "\n"
    if readme[start:end] == want:
        print(f"readme-families: README.md lists the {len(families)} families of the registry, counts current")
        return 0
    if argv == ["--write"]:
        with open(README, "w", encoding="utf-8") as f:
            f.write(readme[:start] + want + readme[end:])
        print(f"readme-families: wrote the tables of {len(families)} families to README.md")
        return 0
    print("readme-families: README.md's family tables are out of date "
          "(a family, its maturity in Mermaid, or a corpus's agreement, changed).")
    print("readme-families: run tools/readme-families.py --write and commit README.md.")
    return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
