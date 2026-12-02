#!/usr/bin/env python3
"""Turns the profile ART recorded for the demo into Baseline Profiles of merfolk's own code.

    split.py <dumped profile> <merfolk-android baseline-prof.txt> <merfolk-compose baseline-prof.txt>

The input is the text `pm dump-profiles --dump-classes-and-methods` writes (baseline-profile.sh
record). Kept: merfolk's own classes and methods (com/makeramen/merfolk/, not the demo's). merfolk-core
is a plain JVM jar, which cannot carry a profile, so its rules go in merfolk-android's (every app with
merfolk-android has merfolk-core, and the app's build merges the rules of all its libraries). Dropped:
the classes D8 makes in the app's build (`$$ExternalSynthetic...`, `-$$Nest$...`), named by that build;
D8 and R8 add their methods back for the methods kept here.

Every method kept is marked hot, startup and post-startup (HSP, as androidx's own profiles mark
theirs): ART compiles only the methods marked hot, and ART marks most of merfolk's as run, not hot,
though a method a diagram runs once (a family's parser, say) is as slow in the interpreter on the first
render as one it runs many times.
"""
import re
import sys

PREFIX = "Lcom/makeramen/merfolk/"
DEMO = PREFIX + "demo/"
SYNTHETIC = re.compile(r"\$\$ExternalSynthetic|-\$\$Nest\$")
RULE = re.compile(r"^([HSP]*)(L[^;]+;)(->.*)?$")

HEADER = """\
# What ran of {what} in the demo's instrumented tests (every family's samples, streaming, the
# lists, zoom and the viewer), recorded by tools/baseline-profile/baseline-profile.sh: a narrower
# profile than the wildcard merfolk ships (docs/testing.md, "Baseline Profile").
"""

WHAT = {"android": "merfolk-android and merfolk-core", "compose": "merfolk-compose"}


def main(src: str, android_out: str, compose_out: str) -> None:
    rules = {"android": set(), "compose": set()}
    with open(src, encoding="utf-8") as f:
        for line in f:
            m = RULE.match(line.strip())
            if not m:
                continue
            cls, member = m.group(2), m.group(3)
            if not cls.startswith(PREFIX) or cls.startswith(DEMO) or SYNTHETIC.search(line):
                continue
            module = "compose" if cls.startswith(PREFIX + "compose/") else "android"
            rules[module].add(cls + (member or ""))
    for module, out in (("android", android_out), ("compose", compose_out)):
        classes = sorted(r for r in rules[module] if "->" not in r)
        methods = sorted("HSP" + r for r in rules[module] if "->" in r)
        if not methods:
            sys.exit(f"no {module} methods in {src}: was the profile recorded and saved?")
        with open(out, "w", encoding="utf-8") as f:
            f.write(HEADER.format(what=WHAT[module]))
            f.writelines(r + "\n" for r in classes + methods)
        print(f"{out}: {len(classes)} classes, {len(methods)} methods")


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(*sys.argv[1:])
