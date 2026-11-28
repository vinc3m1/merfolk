#!/usr/bin/env python3
"""Summarises a PIT mutations.xml (docs/testing.md, "Performance, size, coverage and mutation gates").

usage: tools/mutation/pit-summary.py <mutations.xml> [--survivors N]

Prints Markdown: the mutation score (killed, timed out or crashed, over all mutants), test strength
(the same over mutants some test covers), a table per source file, and the methods with the most
surviving mutants, each with its lines and what was changed, which is where a test is worth adding.
"""
import collections
import sys
import xml.etree.ElementTree as ET

KILLED = ("KILLED", "TIMED_OUT", "MEMORY_ERROR", "RUN_ERROR")


def main(argv):
    if len(argv) < 2:
        print(__doc__.strip().splitlines()[2], file=sys.stderr)
        return 2
    count = 25
    if len(argv) == 4 and argv[2] == "--survivors":
        count = int(argv[3])
    root = ET.parse(argv[1]).getroot()
    status = collections.Counter()
    files = collections.defaultdict(collections.Counter)
    methods = collections.defaultdict(list)
    for m in root.iter("mutation"):
        s = m.get("status")
        status[s] += 1
        source = m.findtext("sourceFile") or "?"
        files[source][s] += 1
        if s == "SURVIVED":
            cls = (m.findtext("mutatedClass") or "").rsplit(".", 1)[-1]
            key = f"{source} `{cls}.{m.findtext('mutatedMethod')}`"
            methods[key].append((int(m.findtext("lineNumber") or 0), m.findtext("description") or ""))
    total = sum(status.values())
    killed = sum(status[k] for k in KILLED)
    covered = total - status["NO_COVERAGE"]
    print(f"**Mutation score {pct(killed, total)}** ({killed} of {total} mutants killed); "
          f"test strength {pct(killed, covered)} ({covered} covered by a test); "
          f"{status['SURVIVED']} survived, {status['NO_COVERAGE']} not covered, {status['TIMED_OUT']} timed out.")
    print()
    print("| File | Mutants | Killed | Survived | No coverage | Score |")
    print("|---|---|---|---|---|---|")
    for source, c in sorted(files.items()):
        t = sum(c.values())
        k = sum(c[x] for x in KILLED)
        print(f"| {source} | {t} | {k} | {c['SURVIVED']} | {c['NO_COVERAGE']} | {pct(k, t)} |")
    print()
    print(f"Methods with the most surviving mutants (top {count}):")
    print()
    print("| Method | Survived | Lines | Mutations |")
    print("|---|---|---|---|")
    for key, items in sorted(methods.items(), key=lambda kv: -len(kv[1]))[:count]:
        lines = sorted({n for n, _ in items})
        kinds = collections.Counter(d for _, d in items).most_common(2)
        what = "; ".join(f"{d} ({n})" for d, n in kinds)
        print(f"| {key} | {len(items)} | {', '.join(map(str, lines[:8]))}{'…' if len(lines) > 8 else ''} | {what} |")
    return 0


def pct(a, b):
    return f"{100.0 * a / b:.0f}%" if b else "n/a"


if __name__ == "__main__":
    sys.exit(main(sys.argv))
