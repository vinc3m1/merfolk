#!/usr/bin/env python3
"""The README's table of diagram families, made from the cores' family registry, the corpus and the
feature pages; and the counts in the feature pages' index.

usage: tools/readme-families.py --check | --write

The tables between `<!-- families:begin -->` and `<!-- families:end -->` in README.md list every
family of the cores' family registry (`Families.ALL` in kotlin/merfolk-core/.../families/Families.kt,
each family's `diagramType` in its <Name>Family.kt; `Families.all` in
swift/Sources/MerfolkCore/Families/Families.swift, which must list the same families in the same order;
each file is found by its name anywhere in its core), each with:

- how many of the family's harvested Mermaid sources (conformance/fixtures/mermaid-<family>/) each core
  reads the same as Mermaid 12.2.0: the same accept or reject verdict and, when both accept, the same
  parsed diagram. A fixture counts unless it is pending in that language (`pendingIn`) or marked as a
  deliberate difference (`mermaidException`). This is reading only: nothing about drawing.
- the counts of its feature page, docs/features/<family>.md (the corpus name, lower case): how many
  rows of its `| Feature | Example | Status | Details |` tables have each status (STATUSES), with the
  Supported rows about a source Mermaid rejects, which merfolk's strict parser rejects too, counted
  apart as "rejected by both" (REJECTED: their Details start "Rejected, as in Mermaid", "Mermaid
  rejects", "Mermaid fails" or "Mermaid finds no diagram"), so that "supported" counts only what works. Every
  registered family must have a page, so a new family must write one; a family that is not registered
  needs none.

The words of each row (name, first words, a short note) are in FAMILIES below; a family in the registry
but not here, or here but not in the registry, is an error.

There are two tables, one for the families Mermaid 12.2.0 calls stable and one for those it still calls
beta. Which is which is MERMAID_MATURITY below, the one place it is recorded
(docs/decisions/0013-mermaid-beta-diagram-types.md). A family with no entry there is an error too, so
a new family must choose.

The index of the feature pages (docs/features/README.md) has a table of the diagram types with the same
counts: for each row whose first cell links a page (`[Name](page.md)`), the corpus figure and the five
status counts are written by this script too. Every registered family, and the common features page,
must have a row there, and no row may link a page that does not exist.

Every row of a feature page's tables must have four cells and one of the five statuses, spelled exactly
as the index defines them. Each type page's header table sums up what is not Supported in four rows, one per
status (SUMMARY_ROWS), each "None." exactly when the page has no row with that status.

--check (the CI stage-map job, every run) fails when the README's tables or the index's counts are not
what --write would write, when a page is missing or has a row it cannot read, or when the README still
calls merfolk flowchart-only. --write rewrites the tables and the counts.
"""
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
README = os.path.join(ROOT, "README.md")
FEATURES = os.path.join(ROOT, "docs", "features")
INDEX = os.path.join(FEATURES, "README.md")
KOTLIN_CORE = os.path.join(ROOT, "kotlin", "merfolk-core", "src", "main", "kotlin", "com", "makeramen", "merfolk", "core")
SWIFT_CORE = os.path.join(ROOT, "swift", "Sources", "MerfolkCore")
FIXTURES = os.path.join(ROOT, "conformance", "fixtures")
BEGIN = "<!-- families:begin -->"
END = "<!-- families:end -->"

# The statuses of the feature pages, in the index's order (docs/features/README.md, "Statuses").
STATUSES = ["Supported", "Drawn differently", "Data only", "Ignored", "Not supported"]
# A Supported row about a source both Mermaid and merfolk's strict parser reject: the index's definition of
# Supported says how such a row's Details start. Counted apart from the other Supported rows.
REJECTED = re.compile(r"(Rejected, as in Mermaid|Mermaid rejects|Mermaid fails|Mermaid finds no diagram)")
# The columns of the counts, in the index's order: Supported less the rejected rows, then those, then the rest.
COLUMNS = ["Supported", "Rejected by both", "Drawn differently", "Data only", "Ignored", "Not supported"]
FEATURE_HEADER = ["Feature", "Example", "Status", "Details"]
COMMON_PAGE = "common"

# modelType: (name, first words, note). In the registry's order. The note is one short line for what the
# feature counts cannot say (a layout of merfolk's own, a warning on Mermaid's page), or "" for none. It
# must not contradict the family's page, which lists every feature.
OWN_LAYERED = "Positions come from merfolk's own layered layout, not dagre or ELK."
FAMILIES = {
    "flowchart": ("Flowchart", ["flowchart", "graph"], OWN_LAYERED),
    "sequence": ("Sequence", ["sequenceDiagram"], ""),
    "state": ("State", ["stateDiagram", "stateDiagram-v2"], OWN_LAYERED),
    "class": ("Class", ["classDiagram", "classDiagram-v2"], OWN_LAYERED),
    "er": ("Entity relationship", ["erDiagram"], OWN_LAYERED),
    "pie": ("Pie", ["pie"], ""),
    "gantt": ("Gantt", ["gantt"], ""),
    "mindmap": ("Mindmap", ["mindmap"], "Positions come from merfolk's own tree layout, not Mermaid's force layout."),
    "timeline": ("Timeline", ["timeline"], "Positions come from Pele's timeline layout, not Mermaid's renderer."),
    "gitGraph": ("Git graph", ["gitGraph"], "Commits are spaced as Pele spaces them, not at Mermaid's fixed steps."),
    "journey": ("User journey", ["journey"], ""),
    "quadrant": ("Quadrant chart", ["quadrantChart"], ""),
    "xychart": ("XY chart", ["xychart", "xychart-beta"], ""),
    "radar": ("Radar", ["radar-beta"], ""),
    "sankey": ("Sankey", ["sankey", "sankey-beta"], ""),
    "block": ("Block", ["block", "block-beta"], ""),
    "packet": ("Packet", ["packet", "packet-beta"], ""),
    "architecture": ("Architecture", ["architecture-beta"], "Positions come from a grid, not Mermaid's force layout."),
    "kanban": ("Kanban", ["kanban"], ""),
    "requirement": ("Requirement", ["requirementDiagram"], OWN_LAYERED),
    "c4": ("C4", ["C4Context", "C4Container", "C4Component", "C4Dynamic", "C4Deployment"], ""),
    "info": ("Info", ["info"], ""),
    "ishikawa": ("Ishikawa (fishbone)", ["ishikawa", "ishikawa-beta"],
                 "Mermaid's page warns that the syntax may change in a later Mermaid release."),
    "eventmodeling": ("Event modeling", ["eventmodeling"], ""),
    "treemap": ("Treemap", ["treemap", "treemap-beta"],
                "Mermaid's page warns that the syntax may change in a later Mermaid release."),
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
    # `treemap`; `treemap-beta` is accepted too, and Mermaid's beta-policy test lists treemap as
    # graduated. A close call all the same: Mermaid's treemap page still warns that the syntax may
    # evolve, as the beta types' pages do (docs/decisions/0013-mermaid-beta-diagram-types.md).
    "treemap": STABLE,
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


def page_name(model_type):
    """The family's corpus name, which names its corpus folder and its feature page."""
    return model_type.lower()


def reads_the_same(model_type):
    """(corpus folder, sources, Kotlin's count, Swift's count): the sources each core reads as Mermaid does."""
    folder = "mermaid-" + page_name(model_type)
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


def corpus_figure(model_type):
    """`1,500 of 1,500`, or `k / s of n` where the two cores differ, and the corpus folder."""
    folder, total, k, s = reads_the_same(model_type)
    counts = f"{k:,} / {s:,}" if k != s else f"{k:,}"
    return f"{counts} of {total:,}", folder


def cells(line):
    """A Markdown table row's cells, split as GitHub splits them: at every `|` not escaped with `\\`."""
    parts = re.split(r"(?<!\\)\|", line.strip())
    return [p.strip() for p in parts[1:-1]]


def row_text(row):
    """A Markdown table row from its cells, an empty cell written `| |`."""
    return "|" + "|".join(f" {c} " if c else " " for c in row) + "|"


def page_counts(name, problems):
    """{status: rows} for docs/features/<name>.md, or None when there is no such page."""
    path = os.path.join(FEATURES, name + ".md")
    if not os.path.isfile(path):
        return None
    counts = {s: 0 for s in COLUMNS}
    in_table = False
    with open(path, encoding="utf-8") as f:
        for number, line in enumerate(f, 1):
            if not line.startswith("|"):
                in_table = False
                continue
            row = cells(line)
            if row == FEATURE_HEADER:
                in_table = True
                continue
            if not in_table or all(c and set(c) <= set("-:") for c in row):
                continue
            where = f"docs/features/{name}.md:{number}"
            if len(row) != len(FEATURE_HEADER):
                problems.append(f"{where}: a row with {len(row)} cells, not 4 (an unescaped `|`? write it `\\|`)")
            elif row[2] not in STATUSES:
                problems.append(f"{where}: the status {row[2]!r} is none of {STATUSES}")
            elif row[2] == "Supported" and REJECTED.match(row[3]):
                counts["Rejected by both"] += 1
            else:
                counts[row[2]] += 1
    return counts


# The rows of a type page's header table (the table under `| | |`) that sum up what is not Supported: one per
# status, named exactly by it, in this order, each "None." when the page has no row with that status.
SUMMARY_ROWS = ["Drawn differently", "Data only", "Ignored", "Not supported"]


def check_summary(name, counts, problems):
    """Problems with docs/features/<name>.md's summary rows (a type page; the common page has none)."""
    with open(os.path.join(FEATURES, name + ".md"), encoding="utf-8") as f:
        lines = f.read().split("\n")
    if "| | |" not in lines:
        problems.append(f"docs/features/{name}.md has no header table (`| | |`)")
        return
    i = lines.index("| | |") + 2
    labels = {}
    while i < len(lines) and lines[i].startswith("|"):
        row = cells(lines[i])
        if len(row) == 2:
            labels[row[0]] = row[1]
        i += 1
    found = [l for l in labels if l in SUMMARY_ROWS]
    if found != SUMMARY_ROWS:
        problems.append(f"docs/features/{name}.md: the header table's summary rows are {found}, not {SUMMARY_ROWS}")
        return
    for s in SUMMARY_ROWS:
        if (labels[s] == "None.") != (counts[s] == 0):
            problems.append(f"docs/features/{name}.md: the header's {s!r} row says {labels[s][:30]!r}, "
                            f"but the page has {counts[s]} such rows")


def features_cell(name, counts):
    """The README's link to a page, with its counts per status (statuses with no rows left out)."""
    parts = [f"{counts[s]:,} {s.lower()}" for s in COLUMNS if counts[s]]
    return f"[{', '.join(parts)}](docs/features/{name}.md)"


def table(families, counts):
    rows = [
        "| Diagram | Starts with | Reads the same as Mermaid 12.2.0 (Kotlin / Swift) | Features: what merfolk does with each | Note |",
        "|---|---|---|---|---|",
    ]
    for t in families:
        name, words, note = FAMILIES[t]
        figure, folder = corpus_figure(t)
        link = f"[{figure}](conformance/fixtures/{folder}/)"
        rows.append(row_text([name, ", ".join("`" + w + "`" for w in words), link,
                              features_cell(page_name(t), counts[t]), note]))
    return "\n".join(rows)


def tables(families, counts):
    """Both tables, each under its heading and line, with the families in the registry's order."""
    parts = []
    for maturity, heading, line in GROUPS:
        group = [f for f in families if MERMAID_MATURITY[f] == maturity]
        parts.append(f"### {heading}\n\n{line}\n\n{table(group, counts)}")
    return "\n\n".join(parts)


INDEX_ROW = re.compile(r"^\| \[[^\]]+\]\((\w+)\.md\) \|")


def index_text(index, families, counts, common, problems):
    """docs/features/README.md with each linked row's corpus figure and status counts rewritten."""
    by_page = {page_name(t): t for t in families}
    seen = set()
    out = []
    for line in index.split("\n"):
        m = INDEX_ROW.match(line)
        if not m:
            out.append(line)
            continue
        page = m.group(1)
        row = cells(line)
        if page == COMMON_PAGE:
            page_counts_ = common
            figure = None
        elif page in by_page:
            page_counts_ = counts[by_page[page]]
            figure = corpus_figure(by_page[page])
        else:
            problems.append(f"docs/features/README.md: a row for {page}.md, which is no registered family's page")
            out.append(line)
            continue
        if len(row) != 10:
            problems.append(f"docs/features/README.md: the row for {page}.md has {len(row)} cells, not 10")
            out.append(line)
            continue
        seen.add(page)
        if figure is not None:
            text, folder = figure
            row[3] = f"[{text}](../../conformance/fixtures/{folder}/)"
        row[4:10] = [str(page_counts_[s]) for s in COLUMNS]
        out.append(row_text(row))
    for page in [COMMON_PAGE] + [page_name(t) for t in families]:
        if page not in seen:
            problems.append(f"docs/features/README.md has no row linking {page}.md in its table of diagram types")
    return "\n".join(out)


def main(argv):
    if argv not in (["--check"], ["--write"]):
        print(__doc__)
        return 2
    families, problems = registry()
    with open(README, encoding="utf-8") as f:
        readme = f.read()
    with open(INDEX, encoding="utf-8") as f:
        index = f.read()
    if BEGIN not in readme or END not in readme:
        problems.append(f"README.md has no {BEGIN} … {END} block")
    if re.search(r"flowcharts? only", readme, re.I):
        problems.append("README.md still says 'flowcharts only'")
    counts = {}
    for t in families:
        if t not in FAMILIES:
            continue
        c = page_counts(page_name(t), problems)
        if c is None:
            problems.append(f"the family {t} has no feature page, docs/features/{page_name(t)}.md: write one, "
                            "following docs/features/README.md")
        counts[t] = c
        if c is not None:
            check_summary(page_name(t), c, problems)
    common = page_counts(COMMON_PAGE, problems)
    if common is None:
        problems.append(f"docs/features/{COMMON_PAGE}.md is missing")
    if problems:
        for p in problems:
            print("readme-families: " + p)
        return 1
    start = readme.index(BEGIN) + len(BEGIN)
    end = readme.index(END)
    want_readme = readme[:start] + "\n" + tables(families, counts) + "\n" + readme[end:]
    want_index = index_text(index, families, counts, common, problems)
    if problems:
        for p in problems:
            print("readme-families: " + p)
        return 1
    stale = [path for path, have, want in ((README, readme, want_readme), (INDEX, index, want_index)) if have != want]
    if not stale:
        print(f"readme-families: README.md and docs/features/README.md list the {len(families)} families of the "
              "registry, counts current")
        return 0
    if argv == ["--write"]:
        for path, want in ((README, want_readme), (INDEX, want_index)):
            if path in stale:
                with open(path, "w", encoding="utf-8") as f:
                    f.write(want)
        print(f"readme-families: wrote {', '.join(os.path.relpath(p, ROOT) for p in stale)}")
        return 0
    print("readme-families: " + " and ".join(os.path.relpath(p, ROOT) for p in stale) + " out of date "
          "(a family, its maturity in Mermaid, a corpus's count, or a feature page's rows changed).")
    print("readme-families: run tools/readme-families.py --write and commit the result.")
    return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
