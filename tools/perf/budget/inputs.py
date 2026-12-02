#!/usr/bin/env python3
"""Builds the input bundle for the render-limits probe (docs/design/2026-12-01-render-limits.md).

One file, read the same way by the Kotlin probe (merfolk-core's bench source set, Budget.kt) and the
Swift probe (swift/Bench/Budget.swift), on the JVM, macOS, Android emulators and the iOS Simulator:

    group <TAB> name <TAB> source

one input per line, the source escaped as \\\\, \\n, \\r and \\t. The groups:

  - corpus/<fixture dir>  every conformance/fixtures/*/*/source.mmd (legitimate diagrams, the Mermaid
                          oracle corpora among them, plus merfolk's own fixtures and fuzz regressions);
  - hostile               the worst inputs we know: the cases of AdversarialInputTest and its Swift twin
                          (same strings), validate's many-diagnostics cases, and shapes at the limits
                          (most nodes, edges, nesting, label length, sequence messages, Gantt walks);
  - extra/<dir>           any directories of .mmd files given with --extra (for example candidates from
                          an audit of uncharged loops).

With --gate, the performance gate's bundle (Gate.kt, swift/Bench/Gate.swift; docs/testing.md): the
corpus and the hostile set as above, the hostile set with the inputs of the worst-case tests that used
to bound CPU time (now each bounds its work units), and:

  - audit                 the render-limits audit's inputs (tools/perf/budget/uncharged/), fixed;
  - chat                  the chat set (tools/perf/budget/chat/): diagrams of the kind a model writes
                          in a chat reply, whose renders the budget's headroom test holds to a
                          twentieth of it (RenderPipelineTest);
  - lexer, validate,      work that is not a render, each a coverage entry of its own: the Markdown
    markdown              lexer alone on texts past the label limit (MarkedInline.lex, which charges a
                          unit per UTF-16 unit), `validate` and its two texts, and the Markdown splitter
                          (MermaidMarkdown.split); for the last two the units are the text's length.

The probes and the gate add each language's Scale inputs (group scale) themselves; the gate its
Regressions (group regression) too.

    python3 tools/perf/budget/inputs.py <out.tsv> [--extra DIR ...] [--no-corpus] [--no-hostile] [--every N] [--gate]

--every N keeps every Nth corpus fixture (a quicker run on a slow target); hostile and extra inputs
are always kept.
"""

import argparse
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))
LIMIT = 50_000


def md(body):
    return 'graph TD\nA["`' + body + '`"]'


def class_defs(header, node, nodes, declaration="stroke-width:1px"):
    return header + "\nclassDef c " + ",".join([declaration] * 1_400) + "\n" + "".join(node(i) for i in range(nodes))


def link_styles(edges, declaration, count, default=False):
    s = "graph TD\n" + "".join(f"a{i}-->b{i}\n" for i in range(edges))
    if default:
        s += "linkStyle default " + ",".join([declaration] * count) + "\n"
    return s + "linkStyle " + ",".join(str(i) for i in range(edges)) + " " + ",".join([declaration] * count)


def adversarial():
    """AdversarialInputTest.cases (Kotlin) and AdversarialInputTests (Swift), in the same order."""
    return [
        ("emphasis that never closes", md("**a " * 12_000)),
        ("single emphasis", md("*a " * 16_000)),
        ("underscores", md("_a " * 16_000)),
        ("nested emphasis", md("*" * 20_000 + "a" + "*" * 20_000)),
        ("HTML comments never closed", md("<!--" * 12_000)),
        ("processing instructions", md("<?" * 20_000)),
        ("strikethrough never closed", md("~~a~ " * 9_000)),
        ("links never closed", md("[a](" * 12_000)),
        ("a link title of escaped quotes", 'stateDiagram-v2\ns1: [a](x "' + '\\"' * 20_000),
        ("code spans in link labels", "stateDiagram-v2\ns1: " + "[`a" * 15_000),
        ("escapes", md("\\!" * 20_000)),
        ("URL trailing punctuation", md("www.a" + ")" * 40_000)),
        ("an address domain", md("a@" + "a.-" * 15_000)),
        ("autolink addresses", md("<a@" * 15_000)),
        ("address characters", md("~" * 45_000 + "a")),
        ("many long Markdown labels", "graph TD\n" + "".join(f'n{i}["`' + "**a " * 600 + '`"]\n' for i in range(20))),
        ("a state label read as Markdown", "stateDiagram-v2\ns1: " + "**a " * 12_000),
        ("a requirement text read as Markdown", 'requirementDiagram\nrequirement r {\n  text: "' + "**a " * 12_000 + '"\n}'),
        ("a long plain label", 'graph TD\nA["' + "x " * 24_000 + '"]'),
        ("flowchart classDef", class_defs("graph TD", lambda i: f"n{i}:::c\n", 1_900)),
        ("class diagram classDef", class_defs("classDiagram", lambda i: f"class n{i}:::c\n", 1_500, "fill:#fff")),
        ("state classDef", class_defs("stateDiagram-v2", lambda i: f"n{i}\nclass n{i} c\n", 1_200)),
        ("ER classDef", class_defs("erDiagram", lambda i: f"n{i}:::c\n", 1_900)),
        ("block classDef", class_defs("block-beta", lambda i: f"n{i}\nclass n{i} c\n", 1_000)),
        ("requirement classDef", class_defs("requirementDiagram", lambda i: f"element n{i} {{\n}}\nclass n{i} c\n", 700)),
        ("linkStyle on many edges", link_styles(490, "stroke:#000", 1_500)),
        ("linkStyle of widths on many edges", link_styles(490, "stroke-width:1px", 1_000, default=True)),
        ("a task with thousands of actors", "journey\nsection S\nTask: 5: " + ",".join(f"a{i}" for i in range(7_000))),
        ("many tasks with many actors", "journey\nsection S\n" + "".join(f"T{t}: 5: " + ",".join(f"a{a}{t}" for a in range(20)) + "\n" for t in range(300))),
        ("nested activations", "sequenceDiagram\n" + "A->>+B: x\n" * 4_900),
        ("activations between messages", "sequenceDiagram\n" + "activate B\nA->>B: x\n" * 2_400),
        ("activations ended in the middle", "sequenceDiagram\nA->>B: x\n" + "activate A\nactivate B\n" * 1_100 + "A->>B: y\n" + "deactivate A\n" * 1_100),
        ("activations and deactivations", "sequenceDiagram\n" + "A->>+B: x\nB-->>-A: y\n" * 2_300),
    ]


def validate_cases():
    """AdversarialInputTest.validateCases: sources with thousands of diagnostics."""
    return [
        ("validate: many unquoted labels", "flowchart TD\n" + "A[foo (bar)] --> B\n" * 2_600),
        ("validate: one long line of icons", "flowchart TD\n" + "".join(f"n{i}@{{ icon: 'x' }};" for i in range(2_000))),
        ("validate: many smart quotes", "flowchart TD\n" + "A[\u201cx (y)\u201d] --> B\n" * 2_700),
        ("validate: many sequence messages with pipe labels", "sequenceDiagram\n" + "A->>|x| B\n" * 4_900),
        ("validate: many sequence messages cut by a semicolon", "sequenceDiagram\n" + "A->>B: x; y\n" * 4_000),
        ("validate: many code fences drawn as a node", "flowchart TD\n" + "```\n" * 12_000),
    ]


def words(n, seed=7):
    """n pseudo-random words of 2 to 9 letters, the same every run."""
    x = seed
    out = []
    for _ in range(n):
        x = (x * 1103515245 + 12345) & 0x7FFFFFFF
        length = 2 + x % 8
        w = ""
        for _ in range(length):
            x = (x * 1103515245 + 12345) & 0x7FFFFFFF
            w += chr(ord("a") + x % 26)
        out.append(w)
    return out


def at_the_limits():
    """Shapes at merfolk's limits (native architecture doc, section 10): what a hostile or careless source can reach."""
    cases = []
    # Most nodes: 2,000 single-letter-ish nodes, no edges; and a chain of 500 edges.
    cases.append(("2000 nodes", "flowchart TD\n" + "".join(f"n{i}\n" for i in range(2_000))))
    cases.append(("500-edge chain", "flowchart TD\n" + "".join(f"n{i}-->n{i + 1}\n" for i in range(500))))
    # A complete bipartite graph between two ranks: the most crossings 500 edges can make.
    k = 22
    cases.append(("bipartite 22x22", "flowchart TD\n" + "".join(f"a{i}-->b{j}\n" for i in range(k) for j in range(k))))
    # Three ranks of crossings, and long edges through many ranks (dummy nodes).
    cases.append(("three ranks of crossings", "flowchart TD\n" + "".join(f"a{i}-->b{(i * 7 + j) % 16}\nb{i}-->c{(i * 5 + j) % 16}\n" for i in range(16) for j in range(15))))
    chain = "".join(f"c{i}-->c{i + 1}\n" for i in range(250))
    cases.append(("long edges over a 250-rank chain", "flowchart TD\n" + chain + "".join(f"c0-->c{249 - i}\n" for i in range(0, 248))))
    # Subgraphs nested 64 deep, each with a node and an edge to the next level.
    nest = "flowchart TD\n"
    for i in range(64):
        nest += f"subgraph s{i}\nn{i}-->n{i + 1}\n"
    nest += "end\n" * 64
    cases.append(("subgraphs nested 64 deep", nest))
    # 500 edges into one subgraph tree, 40 sibling subgraphs.
    sib = "flowchart LR\n" + "".join(f"subgraph g{g}\n" + "".join(f"g{g}n{i}\n" for i in range(12)) + "end\n" for g in range(40))
    sib += "".join(f"g{i % 40}n{i % 12}-->g{(i * 7 + 1) % 40}n{(i * 5) % 12}\n" for i in range(490))
    cases.append(("490 edges between 40 subgraphs", sib))
    # Labels at the length limit: 24 labels of 2,000 units, as words, so they wrap at a phone width.
    w = words(6_000)
    labels = []
    pos = 0
    for i in range(24):
        text = ""
        while len(text) < 1_990:
            text += w[pos % len(w)] + " "
            pos += 1
        labels.append(text[:1_990].strip())
    cases.append(("24 labels of 2000 units", "flowchart TD\n" + "".join(f'n{i}["{t}"]\n' for i, t in enumerate(labels)) + "".join(f"n{i}-->n{i + 1}\n" for i in range(23))))
    cases.append(("24 edge labels of 2000 units", "flowchart TD\n" + "".join(f'n{i} -- "{t}" --> n{i + 1}\n' for i, t in enumerate(labels))))
    # One unbroken 2,000-unit word per label: wraps by breaking the word.
    cases.append(("24 unbroken 2000-unit words", "flowchart TD\n" + "".join(f'n{i}["{"x" * 1_990}"]\n' for i in range(24)) + "".join(f"n{i}-->n{i + 1}\n" for i in range(23))))
    # Many short labels that wrap: 1,000 nodes of 40 units.
    short = []
    for i in range(1_000):
        t = " ".join(w[(i * 7 + j) % len(w)] for j in range(6))[:40]
        short.append(f'n{i}["{t}"]\n')
    cases.append(("1000 wrapping labels", "flowchart TD\n" + "".join(short) + "".join(f"n{i}-->n{(i * 13 + 1) % 1000}\n" for i in range(490))))
    # Sequence diagrams at the source limit: messages, long wrapped messages, notes, loops.
    cases.append(("4900 sequence messages", "sequenceDiagram\n" + "A->>B: x\n" * 4_900))
    cases.append(("sequence of 2000-unit wrapped messages", "sequenceDiagram\n" + "".join(f"A->>B: {t}\n" for t in labels)))
    cases.append(("sequence with 1600 nested loops", "sequenceDiagram\n" + "loop x\nA->>B: y\n" * 1_600 + "end\n" * 1_600))
    cases.append(("sequence with 40 participants and notes", "sequenceDiagram\n" + "".join(f"participant p{i}\n" for i in range(40)) + "".join(f"Note over p{i % 40},p{(i * 7) % 40}: {' '.join(w[i:i + 6])}\n" for i in range(800))))
    # Gantt: long tasks with excluded days (the walk is bounded inside the schedule).
    g = "gantt\ndateFormat YYYY-MM-DD\nexcludes weekends\nsection A\n"
    g += "".join(f"t{i} :t{i}, 2000-01-03, 1460d\n" for i in range(150))
    cases.append(("gantt 150 four-year tasks without weekends", g))
    g = "gantt\ndateFormat YYYY-MM-DD\nexcludes weekends\nsection A\nt0 :t0, 2000-01-03, 3d\n"
    g += "".join(f"t{i} :t{i}, after t{i - 1}, 1460d\n" for i in range(1, 1_500))
    cases.append(("gantt 1500 chained four-year tasks without weekends", g))
    g = "gantt\ndateFormat YYYY-MM-DD\nsection A\n" + "".join(f"t{i} :t{i}, after t{i - 1}, 1d\n" if i else "t0 :t0, 2020-01-01, 1d\n" for i in range(2_000))
    cases.append(("gantt 2000 chained tasks", g))
    g = "gantt\ndateFormat YYYY-MM-DD\nsection A\n" + "".join(f"t{i} :t{i}, after t{(i * 7919) % max(i, 1)}, 1d\n" if i else "t0 :t0, 2020-01-01, 1d\n" for i in range(2_000))
    cases.append(("gantt 2000 tasks after scattered tasks", g))
    # Class, state, ER at the node and edge limits.
    cases.append(("class diagram 500 relations", "classDiagram\n" + "".join(f"class C{i} {{\n+int f{i}\n+m{i}()\n}}\n" for i in range(300)) + "".join(f"C{i % 300} --> C{(i * 7 + 1) % 300}\n" for i in range(500))))
    cases.append(("state diagram 500 transitions", "stateDiagram-v2\n" + "".join(f"s{i % 300} --> s{(i * 7 + 1) % 300}: e{i}\n" for i in range(500))))
    cases.append(("ER 500 relations", "erDiagram\n" + "".join(f"E{i % 300} ||--o{{ E{(i * 7 + 1) % 300} : r{i}\n" for i in range(500))))
    # Mindmap and kanban at the node limit.
    mm = "mindmap\nroot\n" + "".join("  " * (1 + (i % 12)) + f"n{i}\n" for i in range(2_000))
    cases.append(("mindmap 2000 nodes", mm))
    cases.append(("kanban 2000 items", "kanban\n" + "".join(f"c{c}[Column {c}]\n" + "".join(f"  i{c}_{i}[{' '.join(w[i:i + 4])}]\n" for i in range(100)) for c in range(20))))
    # Charts with many points.
    cases.append(("xychart 5000 points", "xychart-beta\nx-axis [" + ",".join(f"x{i}" for i in range(2_500)) + "]\nline [" + ",".join(str(i % 97) for i in range(2_500)) + "]\n"))
    cases.append(("pie 2000 slices", "pie\n" + "".join(f'"s{i}" : {1 + i % 17}\n' for i in range(2_000))))
    cases.append(("sankey 490 links", "sankey-beta\n" + "".join(f"n{i % 60},n{60 + (i * 7) % 60},{1 + i % 9}\n" for i in range(490))))
    cases.append(("gitgraph 1500 commits on 30 branches", "gitGraph\n" + "".join(f"branch b{b}\ncheckout b{b}\n" + "commit\n" * 50 + "checkout main\n" for b in range(30))))
    cases.append(("timeline 1500 events", "timeline\n" + "".join(f"section s{s}\n" + "".join(f"  p{s}_{i} : {' '.join(w[i:i + 3])}\n" for i in range(50)) for s in range(30))))
    cases.append(("block 1000 blocks", "block-beta\ncolumns 40\n" + "".join(f"b{i}\n" for i in range(1_000))))
    cases.append(("architecture 300 services", "architecture-beta\n" + "".join(f"service s{i}(server)[S{i}]\n" for i in range(300)) + "".join(f"s{i}:R --> L:s{i + 1}\n" for i in range(299))))
    cases.append(("C4 300 elements", "C4Context\n" + "".join(f'Person(p{i}, "P{i}", "d")\n' for i in range(300)) + "".join(f'Rel(p{i}, p{i + 1}, "r")\n' for i in range(299))))
    cases.append(("requirement 500 elements", "requirementDiagram\n" + "".join(f"requirement r{i} {{\nid: {i}\ntext: t\n}}\n" for i in range(400)) + "".join(f"r{i} - satisfies -> r{i + 1}\n" for i in range(399))))
    cases.append(("journey 2000 tasks", "journey\n" + "".join(f"section S{s}\n" + "".join(f"T{s}_{t}: {1 + t % 5}: a,b\n" for t in range(100)) for s in range(20))))
    cases.append(("packet 2000 fields", "packet-beta\n" + "".join(f"{i * 4}-{i * 4 + 3}: \"f{i}\"\n" for i in range(2_000))))
    cases.append(("quadrant 2000 points", "quadrantChart\n" + "".join(f"p{i}: [0.{(i * 37) % 100:02d}, 0.{(i * 53) % 100:02d}]\n" for i in range(2_000))))
    cases.append(("radar 500 axes", "radar-beta\naxis " + ",".join(f"a{i}" for i in range(500)) + "\ncurve c{" + ",".join(str(1 + i % 9) for i in range(500)) + "}\n"))
    return cases


def lst(item, n):
    """n copies of item joined with commas (AdversarialInputTest's list)."""
    return ",".join([item] * n)


def packet(bits, label):
    """One field of bits bits labelled label, in rows of 4,096 bits 1,000 points apart: no row fits a phone."""
    return "---\nconfig:\n  packet:\n    bitsPerRow: 4096\n    bitWidth: 1000\n---\npacket\n0-" + str(bits - 1) + ': "' + label + '"\n'


def participant_lookups():
    """2,000 participants named by 1,000 messages, then messages from the last to itself up to the limit."""
    ids = []
    for a in "abcdefghijklmnopqrstuvwxyz":
        for b in "abcdefghijklmnopqrstuvwxyz":
            for c in "abcdefghijklmnopqrstuvwxyz":
                if len(ids) < 2_000:
                    ids.append("p" + a + b + c)
    s = "sequenceDiagram\n"
    for k in range(0, 2_000, 2):
        s += ids[k] + "->" + ids[k + 1] + ":\n"
    line = ids[1_999] + "->" + ids[1_999] + ":\n"
    lines = 1_001
    while len(s) + len(line) <= 50_000 - 10 and lines < 4_991:
        s += line
        lines += 1
    return s


def b36(n):
    digits = "0123456789abcdefghijklmnopqrstuvwxyz"
    out = ""
    while True:
        out = digits[n % 36] + out
        n //= 36
        if n == 0:
            return out


def architecture_group_slide(line=1_150, groups=48, arm=9):
    lines = ["architecture-beta"]
    lines += ["service l" + b36(i) for i in range(line)]
    lines += ["group g" + b36(g) for g in range(groups)]
    lines += [f"service m{b36(g)}_{b36(j)} in g{b36(g)}" for g in range(groups) for j in range(2 * arm - 1)]
    lines.append("align row " + " ".join("l" + b36(i) for i in range(line)))
    for g in range(groups):
        lines.append("align row " + " ".join(f"m{b36(g)}_{b36(i)}" for i in range(arm)))
        lines.append("align column " + " ".join(f"m{b36(g)}_{b36(i)}" for i in range(arm - 1, 2 * arm - 1)))
    lines += [f"l{b36(g)}:T -- T:m{b36(g)}_0" for g in range(groups)]
    return "\n".join(lines) + "\n"


def worst_case_tests():
    """The inputs of the worst-case tests that bounded CPU time and now bound work units, the same
    strings: the rest of AdversarialInputTest.cases (after those in adversarial()) and its charged
    cases, then FlowParserTest's, SubgraphParserTest's, GanttSceneTest's and SequenceInputTest's (and
    their Swift twins'), so the coverage gate checks that their units track their time."""
    legend_head = "journey\n  title T\n  section S\n    Task: 5: "
    out = [
        ("packet pieces split again for a phone", packet(4_096 * 100, "x" * 2_000)),
        ("packet pieces of a label of many lines", packet(4_096 * 6, "x\n" * 1_000)),
        ("a packet of 2,000 rows split again for a phone", packet(4_096 * 2_000, "x")),
        ("a journey legend cut a character at a time", legend_head + "a" * 50 + "́" * (50_000 - len(legend_head) - 60) + "\n"),
        ("participants named by thousands of messages", participant_lookups()),
        ("thousands of theme variables in one list", '%%{init: {"themeVariables": {"pie1": [' + ",".join(['"!"'] * 12_000) + ']}}}%%\npie\n"a" : 1\n'),
        ("a click naming one node thousands of times with a long link", "flowchart TD\nA\nclick " + lst("A", 12_000) + ' href "https://a.example/' + "%2541" * 5_000 + '"\n'),
        ("a classDef naming one class many times", "flowchart TD\nclassDef " + lst("a", 300) + " " + lst("x:1", 300) + "\nA:::a\n"),
        ("a cssClass naming one class many times", 'classDiagram\nclass a\ncssClass "' + lst("a", 1_000) + '" ' + "x" * 1_000 + "\n"),
        ("a classDef against long class lists", "classDiagram\n" + "".join(f"class c{i}\n" for i in range(300)) + 'cssClass "'
            + ",".join(f"c{i}" for i in range(300)) + '" ' + "x" * 4_000 + "\nclassDef " + lst("y", 2_000) + " fill:#f00\n"),
        ("a state style of many ids and styles", "stateDiagram-v2\nstyle a" + "," * 24_900 + " x" + "," * 24_900 + "x\n"),
        ("many state keywords on one line", "stateDiagram-v2\n" + "state a " * 6_200 + "\n"),
        ("a state with thousands of classes visited thousands of times", "stateDiagram-v2\nclass " + lst("a", 3_000) + " " + "c" * 500 + "\n" + "a\n" * 3_000),
        ("a state described thousands of times", "stateDiagram-v2\n" + "a:x\n" * 6_000),
        ("an ER class naming one entity many times", "erDiagram\na\nclass " + lst("a", 300) + " " + lst("x", 300) + "\n"),
        ("a requirement classDef against long class lists", "requirementDiagram\nelement a {\n}\nclass " + lst("a", 400) + " " + lst("x", 400)
            + "\nclassDef " + lst("y", 200) + " fill:#f00\n"),
        ("thousands of quadrant classDefs", "quadrantChart\n" + "".join(f"classDef c{i} radius:1\n" for i in range(2_000))),
        ("a Gantt date format of unclosed brackets", "gantt\ndateFormat " + "[" * 48_000 + "\nsection s\na :2020-01-01, 1d\n"),
        ("a Gantt date of 45,000 digits", "gantt\ndateFormat MMMM\nsection s\na :" + "1" * 45_000 + ", 1d\n"),
        ("Gantt days excluded with a long format", "gantt\ndateFormat " + "[" * 2_000 + "\nexcludes weekends\nsection s\na :2020-01-01, 1200d\n"),
        ("Gantt days included with a long format", "gantt\ndateFormat " + "[" * 3_000 + "\nincludes 2099-01-01\nsection s\na :2020-01-01, 1800d\n"),
        ("Gantt week ticks far apart", "gantt\ndateFormat x\ntickInterval 99999week\nsection s\na :0, 8640000000000000\n"),
        ("a Gantt click naming one task thousands of times", "gantt\ndateFormat YYYY-MM-DD\nsection s\na :a, 2020-01-01, 1d\nclick " + lst("a", 12_000)
            + " call f(" + "x" * 25_000 + ")\n"),
        ("Gantt axis labels of 2,000 units", "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + "%c" * 91 + "\ntickInterval 1000day\nsection s\na :0500-01-01, 0516-09-01\n"),
        ("Gantt axis labels written from 2,000 directives", "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + "%c" * 2_000 + "\ntickInterval 1day\nsection s\na :2000-01-01, 199d\n"),
        # AdversarialInputTest's charged cases (workTheBudgetDidNotSeeIsCharged).
        ("a pie title of colons", "pie title style classDef" + ":" * 49_900 + ';\n"a" : 1\n'),
        ("a style line of colons", "flowchart TD\nA\nstyle A classDef" + ":" * 49_900 + ";\n"),
        ("kanban ticket patterns", "---\nconfig:\n  kanban:\n    ticketBaseUrl: 'https://e.x/" + "a" * 24_000 + "#TICKET#'\n---\nkanban\n  todo[Todo]\n"
            + "".join(f'    c{i}[C]@{{ ticket: "' + "$`" * 300 + '" }\n' for i in range(38))),
        ("kanban cards sharing a long link", "---\nconfig:\n  kanban:\n    ticketBaseUrl: 'https://e.x/&" + "#38;" * 40 + "a" * 20_000
            + "'\n---\nkanban\ntodo\n" + " a@{ticket: x}\n" * 1_980),
        ("sankey prefix and suffix", "---\nconfig:\n  sankey:\n    prefix: '" + "p" * 23_800 + "'\n    suffix: '" + "s" * 23_800 + "'\n---\nsankey-beta\n"
            + "".join(f"a{i},b{i},1\n" for i in range(100))),
        ("architecture groups sliding along a row", architecture_group_slide()),
        ("git graph quotes never closed", "gitGraph\n" + '"\\' * ((50_000 - 20 - 9) // 2)),
        ("a YAML flow map of many keys", "---\nconfig:\n  extra: {" + ", ".join(f"v{i}: 1" for i in range(4_500)) + '}\n---\npie\n"a" : 1\n'),
    ]
    head = "radar-beta\nticks 0\naxis " + ",".join(["a"] * 2_000) + "\ncurve c{"
    out.append(("radar entries by name", head + "z 1," * ((50_000 - 10 - len(head) - 5) // 4) + "a 1}\n"))
    curves = "curve " + ",".join(f"c{i}{{1}}" for i in range(1_999)) + "\n"
    out.append(("radar axis label in every curve", 'radar-beta\naxis a["' + "x" * (50_000 - 10 - 11 - len(curves) - 20) + '"]\n' + curves))
    out += [
        ("mindmap blank lines", "mindmap\nroot\n" + ":::%\n:::\n \n" * ((50_000 - 13) // 11)),
        ("xy chart category in every bar", "xychart-beta\nx-axis [" + "a" * 33_500 + "]\n" + "bar [1]\n" * 1_990),
        ("sequence transcript of many blocks", "sequenceDiagram\nA->B:x\nalt\n" + "else\n" * ((50_000 - 27 - 4 - 9 * 999) // 5) + "end\n" + "loop\nend\n" * 999),
        ("sequence activations ended out of order", "sequenceDiagram\nparticipant a\nparticipant b\n" + "activate a\n" * 520 + "activate b\n" * 1_135 + "deactivate a\n" * 520),
    ]
    # FlowParserTest.worstCaseInputsChargeTheirUnits.
    flow = [
        "graph TD\n" + "\n " * 24_000,
        "graph TD\n" + "a@" * 24_000,
        "graph TD\n" + "direction " * 4_900,
        "graph TD\nA -- " + "x" * 49_000,
        "graph TD\n" + "-" * 49_000,
        "graph TD\n" + "A-" * 24_000,
        "graph TD\n" + "#a" * 24_000,
        "graph TD\n" + "A -- x\n" * 7_000,
        "graph TD\n" + "A[x\n" * 12_000,
        "graph TD\n" + 'A["x\n' * 9_000,
        "graph TD\n" + "A -. x\n" * 7_000,
        "graph TD\nA[" + "x\n" * 24_000,
        "graph TD\n" + "A-.\n" * 12_000 + '"',
        "graph TD\n" + "A-.x\n" * 9_900 + ".->",
        "graph TD\n" + "G -->\n" * 8_300,
        "graph TD\n" + "G --\nG -->\n" * 4_100,
        "graph TD\n" + "A & " * 12_000 + "B",
        "graph TD\n" + "A & " * 6_000 + "X --> " + "B & " * 6_000 + "C",
        "graph TD\n" + "A & B -->\n" * 4_900,
        "graph TD\nA e1@--> B\n" + "e1@{ animate: true }\n" * 2_000,
    ]
    out += [(f"flowchart parse {i}", s) for i, s in enumerate(flow)]
    # SubgraphParserTest.deepNestingIsBoundedAndChargesItsUnits.
    sub = [
        "graph TD\n" + "subgraph a\n" * 4_500,
        "graph TD\n" + "subgraph a\n" * 60 + "x\n" + "end\n" * 60,
        "graph TD\n" + "subgraph\n" * 3_000 + "x\n" + "end\n" * 3_000,
        "graph TD\n" + "subgraph a\nend\n" * 3_000,
        "graph TD\n" + 'subgraph "a b"\nend\n' * 2_400,
        "graph TD\n" + "end\n" * 12_000,
        "graph TD\n" + "".join(f"subgraph s{i}\ns{i + 1}\nend\n" for i in range(1_800)),
        "graph TD\n" + "".join(f"subgraph s{i}\n" for i in range(1_500)) + "".join(f"s{i}\n" for i in range(1_500)) + "end\n" * 1_500,
        "graph TD\nsubgraph p\n" + "".join(f"subgraph c{i}\nend\n" for i in range(900)) + "end\n" + "".join(f"subgraph q{i}\nc{i}\nend\n" for i in range(900)),
    ]
    out += [(f"subgraph nesting {i}", s) for i, s in enumerate(sub)]
    # GanttSceneTest.worstCaseInputsChargeTheirUnits: its excluded dates are the 4,000 days from 2014-01-01.
    import datetime
    day = datetime.date(2014, 1, 1)
    dates = []
    for _ in range(4_000):
        dates.append(day.isoformat())
        day += datetime.timedelta(days=1)
    gantt = [
        "gantt\n    dateFormat YYYY-MM-DD\n    excludes not a date\n    section A\n    Long task :a1, 2014-01-06, 8000005d\n    Next :after a1, 5d\n",
        "gantt\n    dateFormat DD.MM.YYYY HH:mm\n    excludes weekends, not a date\n    section A\n    Long task :a1, 06.01.2014 10:30, 8000005d\n    Next :after a1, 5d\n",
        "gantt\n    dateFormat YYYY-MM-DD\n    excludes weekends\n    section A\n" + "".join(f"    T{i} :2014-01-06, 14000d\n" for i in range(21)),
        "gantt\n    dateFormat YYYY-MM-DD\n    excludes " + ",".join(dates) + "\n    section A\n    Long task :a1, 2014-01-06, 30000d\n    Next :after a1, 5d\n",
        "gantt\n    dateFormat YYYY-MM-DD\n" + "".join(f"section S{i}\nT{i} :t{i}, 2014-01-01, 1d\n" for i in range(1_100)),
        "---\nconfig:\n  gantt:\n    displayMode: compact\n---\ngantt\n    dateFormat YYYY-MM-DD\n"
        + "".join(f"section S{i % 40}\nT{i} :t{i}, 2014-01-01, {i % 7 + 1}d\n" for i in range(1_100)),
    ]
    out += [(f"gantt scene {i}", s) for i, s in enumerate(gantt)]
    # SequenceInputTest.oneStatementWithManyKeys.
    out.append(("sequence properties of one long string", 'sequenceDiagram\nproperties A: "' + "x" * 49_000 + '"\n'))
    out.append(("sequence properties of a wide list", "sequenceDiagram\nproperties A: [" + "1," * 24_900 + "1]\n"))
    return out


def work_entries():
    """Work that is not a render, each a coverage entry of the gate's own, as (group, name, text):
    the texts of AdversarialInputTest.theLexerStaysNearLinearOnTextPastTheLimit, the sources of
    validateFindsThousandsOfDiagnosticsAndWritesThem and the message of MermaidMarkdownTest.aHostileMessageIsOneText
    (and their Swift twins)."""
    lexer = [
        ("emphasis that never closes", "**a " * 12_000),
        ("single emphasis", "*a " * 16_000),
        ("underscores", "_a " * 16_000),
        ("nested emphasis", "*" * 20_000 + "a" + "*" * 20_000),
        ("HTML comments never closed", "<!--" * 12_000),
        ("processing instructions", "<?" * 20_000),
        ("strikethrough never closed", "~~a~ " * 9_000),
        ("links never closed", "[a](" * 12_000),
        ("images never closed", "![a](" * 9_600),
        ("a link title of escaped quotes", '[a](x "' + '\\"' * 20_000),
        ("code spans in link labels", "[`a" * 15_000),
        ("escapes", "\\!" * 20_000),
        ("URL trailing punctuation", "www.a" + ")" * 40_000),
        ("an address domain", "a@" + "a.-" * 15_000),
        ("autolink addresses", "<a@" * 15_000),
        ("address characters", "~" * 45_000 + "a"),
    ]
    validate = [
        ("many unquoted labels", "flowchart TD\n" + "A[foo (bar)] --> B\n" * 2_600),
        ("one long line of icons", "flowchart TD\n" + "".join(f"n{i}@{{ icon: 'x' }};" for i in range(2_000))),
        ("many smart quotes", "flowchart TD\n" + "A[“x (y)”] --> B\n" * 2_700),
        ("many sequence messages with pipe labels", "sequenceDiagram\n" + "A->>|x| B\n" * 4_900),
        ("many sequence messages cut by a semicolon", "sequenceDiagram\n" + "A->>B: x; y\n" * 4_000),
        ("many code fences drawn as a node", "flowchart TD\n" + "```\n" * 12_000),
        ("many code fences the parse rejects", "sequenceDiagram\n" + "```\n" * 12_000),
    ]
    markdown = [
        ("deeply nested Markdown containers", "- " * 25_000 + "x\n" + "\n" * 25_000 + "> " * 25_000 + "```mermaid\n"),
    ]
    return [("lexer", n, t) for n, t in lexer] + [("validate", n, t) for n, t in validate] + [("markdown", n, t) for n, t in markdown]


def chat():
    """The chat set (tools/perf/budget/chat/), by file name less `.mmd`."""
    d = os.path.join(os.path.dirname(os.path.abspath(__file__)), "chat")
    out = []
    for fn in sorted(os.listdir(d)):
        if fn.endswith(".mmd"):
            with open(os.path.join(d, fn), encoding="utf-8") as fh:
                out.append((fn[:-4], fh.read()))
    return out


def audit():
    """The render-limits audit's inputs (tools/perf/budget/uncharged/gen.py's parts), fixed on 2026-12-01."""
    import importlib.util
    sys.dont_write_bytecode = True  # no __pycache__ beside the parts
    parts = os.path.join(os.path.dirname(os.path.abspath(__file__)), "uncharged", "parts")
    out = []
    for fn in sorted(os.listdir(parts)):
        if not fn.endswith(".py"):
            continue
        spec = importlib.util.spec_from_file_location("uncharged_" + fn[:-3], os.path.join(parts, fn))
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        out += module.sources()
    return out


def hostile(tests=False):
    out = []
    for name, source in adversarial() + validate_cases() + at_the_limits() + (worst_case_tests() if tests else []):
        # Over the source limit a source is rejected at once, so it would be no test of the work bound:
        # cut it to the limit (all of these are BMP text, so a code point is a UTF-16 unit).
        out.append((name, source[:LIMIT]))
    return out


def escape(s):
    return s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("out")
    ap.add_argument("--extra", action="append", default=[])
    ap.add_argument("--no-corpus", action="store_true")
    ap.add_argument("--no-hostile", action="store_true")
    ap.add_argument("--every", type=int, default=1)
    ap.add_argument("--gate", action="store_true", help="the performance gate's bundle (above)")
    args = ap.parse_args()
    rows = []
    if not args.no_corpus:
        fixtures = os.path.join(ROOT, "conformance", "fixtures")
        k = 0
        for d in sorted(os.listdir(fixtures)):
            dd = os.path.join(fixtures, d)
            if not os.path.isdir(dd):
                continue
            for f in sorted(os.listdir(dd)):
                p = os.path.join(dd, f, "source.mmd")
                if not os.path.isfile(p):
                    continue
                if k % args.every == 0:
                    with open(p, encoding="utf-8") as fh:
                        rows.append(("corpus/" + d, f, fh.read()))
                k += 1
    if not args.no_hostile:
        for name, source in hostile(args.gate):
            rows.append(("hostile", name, source))
    if args.gate:
        for name, source in audit():
            rows.append(("audit", name, source))
        for name, source in chat():
            rows.append(("chat", name, source))
        rows += work_entries()
    for extra in args.extra:
        tag = os.path.basename(os.path.normpath(extra))
        for f in sorted(os.listdir(extra)):
            if f.endswith(".mmd"):
                with open(os.path.join(extra, f), encoding="utf-8") as fh:
                    rows.append(("extra/" + tag, f[:-4], fh.read()))
    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    with open(args.out, "w", encoding="utf-8", newline="\n") as out:
        for group, name, source in rows:
            out.write(f"{group}\t{escape(name)}\t{escape(source)}\n")
    print(f"{args.out}: {len(rows)} inputs", file=sys.stderr)


if __name__ == "__main__":
    main()
