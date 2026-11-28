#!/usr/bin/env python3
"""Prints the CHANGELOG.md section of one version, for its GitHub release (docs/RELEASING.md).

usage: tools/release/release-notes.py X.Y.Z [CHANGELOG]

The section starts at the `## X.Y.Z` heading (anything may follow the version on that line, such as
the date) and ends before the next `## ` heading. Relative links are made absolute against the
repository at that tag, so they still work on the release page. Exits 1 when there is no such
section or it is empty: a release needs its notes written first.
"""
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
REPO = "https://github.com/vinc3m1/merfolk"


def section(text, version):
    lines = text.splitlines()
    start = None
    heading = re.compile(r"^## " + re.escape(version) + r"(\s|$)")
    for i, line in enumerate(lines):
        if start is None:
            if heading.match(line):
                start = i + 1
        elif line.startswith("## "):
            return lines[start:i]
    return lines[start:] if start is not None else None


def absolute_links(markdown, version):
    # [text](path) where path is relative (no scheme, no #anchor-only, no leading /).
    def fix(m):
        target = m.group(2)
        if re.match(r"^[a-z][a-z0-9+.-]*:", target, re.I) or target.startswith(("#", "/")):
            return m.group(0)
        return f"[{m.group(1)}]({REPO}/blob/{version}/{target})"

    return re.sub(r"\[([^\]]*)\]\(([^)\s]+)\)", fix, markdown)


def main(argv):
    if not argv or argv[0] in ("-h", "--help"):
        print(__doc__)
        return 0 if argv else 2
    version = argv[0]
    path = argv[1] if len(argv) > 1 else os.path.join(ROOT, "CHANGELOG.md")
    with open(path, encoding="utf-8") as f:
        lines = section(f.read(), version)
    if lines is None:
        print(f"release-notes: no '## {version}' section in {path}", file=sys.stderr)
        return 1
    body = "\n".join(lines).strip()
    if not body:
        print(f"release-notes: the '## {version}' section of {path} is empty", file=sys.stderr)
        return 1
    print(absolute_links(body, version))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
