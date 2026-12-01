"""Candidates for the core group: Gantt dates and axis, flowchart parser, planner, scene builder, text."""

import os

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def gantt():
    out = []
    # GanttDates.compile: for every '[' scans to the next ']' (none) -> O(L^2) per parse() of a task field.
    out.append(("gantt-dateformat-unclosed-brackets",
                "gantt\ndateFormat " + "[" * 48_000 + "\nsection s\na :2020-01-01, 1d\n"))
    # GanttDates.find(R_WORD): from every offset scans the digit run to the end -> O(len^2) per parse;
    # strict fails (invalid date), tolerant re-parses the task in each of its 11 passes.
    out.append(("gantt-word-token-long-digits",
                "gantt\ndateFormat MMMM\nsection s\na :" + "1" * 45_000 + ", 1d\n"))
    # GanttDayTest.isInvalid -> GanttDates.format (O(L^2) with unclosed '[') once per day walked:
    # the schedule's excluded-day walk, then excludeRanges' walk of up to 2,200 days.
    out.append(("gantt-excludes-walk-bracket-format",
                "gantt\ndateFormat " + "[" * 2_000 + "\nexcludes weekends\nsection s\na :2020-01-01, 1200d\n"))
    # 20,000 axis ticks (tickInterval whose estimate passes the 10,000 guard but whose ticks are monthly),
    # each formatted from a long axisFormat, measured and drawn: none of it charged.
    out.append(("gantt-axis-20000-long-ticks",
                "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + "%c" * 91 + "\ntickInterval 1000day\nsection s\n"
                "a :0500-01-01, 2500-01-01\n"))
    # The same ticks with a long axisFormat: each tick's d3 format expands every %c to ~22 characters.
    out.append(("gantt-axis-format-expansion",
                "gantt\ndateFormat YYYY-MM-DD\naxisFormat " + "%c" * 2_000 + "\ntickInterval 1day\nsection s\n"
                "a :2000-01-01, 9999d\n"))
    # GanttLayout.excludeRanges alone (an `includes` entry, no excludes): up to 2,200 days, each formatted
    # with the O(L^2) template; cost grows as days x L^2 (L = 48,000 would run for hours).
    out.append(("gantt-includes-walk-bracket-format",
                "gantt\ndateFormat " + "[" * 3_000 + "\nincludes 2099-01-01\nsection s\na :2020-01-01, 1800d\n"))
    # GanttAxis.Interval for a week step: floor() and offset() walk one week per iteration (guard
    # 100,000) because the test is weeks-since-epoch % step; a task over JavaScript's whole positive
    # date range gives ~142 ticks of ~100,000 date steps each. 5 lines of source.
    out.append(("gantt-week-tick-interval-walk",
                "gantt\ndateFormat x\ntickInterval 99999week\nsection s\na :0, 8640000000000000\n"))
    # GanttParser click ... call: CallbackArgs.split (a suffix-count array, a scan and a copy of the
    # whole argument text) once per id, ids may repeat: K ids x L units of arguments, one statement.
    out.append(("gantt-click-callback-repeated-ids",
                "gantt\ndateFormat YYYY-MM-DD\nsection s\na :a, 2020-01-01, 1d\nclick " + ",".join(["a"] * 12_000) +
                " call f(" + "x" * 25_000 + ")\n"))
    # (Checked and dropped: GanttParser.mergeTokens' `token !in into` per excludes token is O(E^2) but
    # 8,200 tokens take ~0.15 s.)
    return out


def config_and_source():
    out = []
    # ParseContext.readConfig -> ThemeResolver.rejectedByMermaid: one full ThemeDerivation.calculate per
    # themeVariables entry whose value is empty after sanitising ("!") or a CSS-only colour; and
    # ConfigReader.addTheme's linear search per entry (O(T^2)). All before the parse's first charge.
    # Map members are sanitised against Mermaid's config keys, but a list's items are not: each item of
    # a known variable's list is its own theme variable (`pie1[0]`, `pie1[1]`, ...).
    n = 12_000
    body = ",".join(['"!"'] * n)
    out.append(("config-theme-variable-probes", '%%{init: {"themeVariables": {"pie1": [' + body + "]}}}%%\npie\n\"a\" : 1\n"))
    # The same through YAML frontmatter: `nodeColors` is not sanitised, so its members are theme
    # variables too; js-yaml's duplicate-key check per flow-map entry (O(K^2)) on top of the probes.
    n = 3_700
    body = ", ".join(f"v{i}: '!'" for i in range(n))
    out.append(("config-yaml-flow-map-keys", "---\nconfig:\n  themeVariables:\n    nodeColors: {" + body + "}\n---\npie\n\"a\" : 1\n"))
    # MermaidSource.styleSemicolons -> matchEnd: from every ':' after `style`/`classDef` scans to the
    # line's last ';' (no '#', no space): O(L^2) per line, in preprocessing, for every family.
    out.append(("source-style-colons-no-hash", "flowchart TD\nA\nstyle A classDef" + ":" * 49_900 + ";\n"))
    # The same line as a pie chart's title: one token, so the parse charges almost nothing for it.
    out.append(("source-style-colons-pie-title", "pie title style classDef" + ":" * 49_900 + ";\n\"a\" : 1\n"))
    return out


def sources():
    return gantt() + config_and_source()
