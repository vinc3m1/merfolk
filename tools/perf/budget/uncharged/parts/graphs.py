"""Hostile sources for the `graphs` group (architecture, block, c4, state, class, er, requirement).

Each source does a lot of work that the work budget does not charge in proportion. Run as a script
to write every source to ../<short_name>.mmd.
"""

import os

LIMIT = 50_000


def _b36(i):
    digits = "0123456789abcdefghijklmnopqrstuvwxyz"
    out = ""
    while True:
        out = digits[i % 36] + out
        i //= 36
        if i == 0:
            return out


def class_cssclass_concat(k=8000, name_len=4000):
    # ClassParser.setCssClass: `c.cssClasses = c.cssClasses + " " + className` once per id in the
    # list; every id is the same class, so its string grows k times: O(k^2 * name_len) chars copied
    # inside one statement (1 unit).
    return ("classDiagram\nclass a\ncssClass \"" + ",".join(["a"] * k) + "\" " + "x" * name_len + "\n")


def class_classdef_scan(classes=1000, name_len=8000, ids=3500):
    # ClassParser.defineClass: for every classDef id, `c.cssClasses.contains(id)` over every class;
    # each class's cssClasses is a long name that never holds the id: ids * classes * name_len chars
    # scanned in one statement.
    names = ["c%d" % i for i in range(classes)]
    return (
        "classDiagram\n"
        + "".join("class %s\n" % n for n in names)
        + "cssClass \"" + ",".join(names) + "\" " + "x" * name_len + "\n"
        + "classDef " + ",".join(["y"] * ids) + " fill:#f00\n"
    )


def requirement_class_scan(ids=4000, names=4000, defs=200):
    # RequirementParser.setClass adds every class name to every listed id uncharged (ids * names
    # entries on one element), then defineClass runs `n.classes.contains(id)` over that list for each
    # classDef id: defs * ids * names comparisons, 1 statement each.
    return (
        "requirementDiagram\nelement a {\n}\n"
        + "class " + ",".join(["a"] * ids) + " " + ",".join(["x"] * names) + "\n"
        + "classDef " + ",".join(["y"] * defs) + " fill:#f00\n"
    )


def er_class_ids_x_names(n=12000):
    # ErParser.setClass: entityClasses[k].addAll(classNames) per id: n * n entries from one statement;
    # SceneEr.style then merges every entry. (`style` ids x styles is the same through addCssStyles.)
    return "erDiagram\na\nclass " + ",".join(["a"] * n) + " " + ",".join(["x"] * n) + "\n"


def state_style_ids_x_styles(n=24900):
    # StateDb.handleStyleDef: for each id, a fresh list of every style (jsTrim + removeSemicolons):
    # ids * styles work in one statement. Empty ids and styles cost one character each.
    return "stateDiagram-v2\nstyle a" + "," * n + " x" + "," * n + "x\n"


def state_class_join(ids=6000, name_len=500, visits=6000):
    # `class a,a,...,a NAME` gives state a `ids` classes; StateDb.visit joins them all
    # (`dbState.classes.joinToString(" ")`) every time a is visited: visits * ids * name_len chars.
    return ("stateDiagram-v2\nclass " + ",".join(["a"] * ids) + " " + "c" * name_len + "\n" + "a\n" * visits)


def state_lexer_state_rescan(k=6200):
    # StateLexer: each `state` keyword enters the STATE condition, whose rules 37-42 (lastOnLine) and 52
    # (notOneWordEnd) scan to the end of the line and back; k keywords on one line: O(k * line).
    return "stateDiagram-v2\n" + "state a " * k + "\n"


def state_descriptions_copy(d=12000):
    # StateDb.visit copies the whole description list (`ArrayList(newNode.description)`) on every visit,
    # and StateScene's spoken label concatenates the descriptions one `s = s + ...` at a time: O(d^2).
    return "stateDiagram-v2\n" + "a:x\n" * d


def architecture_group_slide(line=1150, groups=48, arm=9):
    # ArchitectureLayout.slide/collide: a group of more than 64 cells is checked against every placed
    # item of its container (`for (i in first until order.size)`) at each step of its slide; each group
    # attached to the line by like sides slides past every line node: groups * line^2 / 2 overlap tests.
    lines = ["architecture-beta"]
    for i in range(line):
        lines.append("service l" + _b36(i))
    for g in range(groups):
        lines.append("group g" + _b36(g))
    for g in range(groups):
        for j in range(2 * arm - 1):
            lines.append("service m%s_%s in g%s" % (_b36(g), _b36(j), _b36(g)))
    lines.append("align row " + " ".join("l" + _b36(i) for i in range(line)))
    for g in range(groups):
        lines.append("align row " + " ".join("m%s_%s" % (_b36(g), _b36(j)) for j in range(arm)))
        lines.append("align column " + " ".join("m%s_%s" % (_b36(g), _b36(j)) for j in range(arm - 1, 2 * arm - 1)))
    for g in range(groups):
        lines.append("l%s:T -- T:m%s_0" % (_b36(g), _b36(g)))
    return "\n".join(lines) + "\n"


def sources():
    out = [
        ("class-cssclass-concat", class_cssclass_concat()),
        ("class-classdef-scan", class_classdef_scan()),
        ("requirement-class-scan", requirement_class_scan()),
        ("er-class-ids-x-names", er_class_ids_x_names()),
        ("state-style-ids-x-styles", state_style_ids_x_styles()),
        ("state-class-join", state_class_join()),
        ("state-lexer-state-rescan", state_lexer_state_rescan()),
        ("state-descriptions-copy", state_descriptions_copy()),
        ("architecture-group-slide", architecture_group_slide()),
    ]
    for name, text in out:
        assert len(text) <= LIMIT, (name, len(text))  # ASCII only: chars == UTF-16 units
    return out
