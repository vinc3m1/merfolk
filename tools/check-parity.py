#!/usr/bin/env python3
"""Flags Swift core code of the kinds that have made Kotlin and Swift disagree, unless annotated.

The cores must give byte-identical results (conformance/README.md). Swift differs from Kotlin, and
from Mermaid's JavaScript, in ways that compile and pass every test until an input finds them:

  string-key   `[String: ...]`, `Set<String>` (and keys that hold a String, `TextRequest`): Swift's
               String equality is canonical equivalence, so `é` (U+00E9) and `e` + U+0301, or `K`
               and the Kelvin sign U+212A, are one key; Kotlin and JavaScript keep them apart. Key by
               the UTF-16 units (`[[UInt16]: ...]`) instead, or say why the keys cannot be told apart
               that way (fixed ASCII names without `K`, `;` or a backquote, which have canonical
               twins; ids an ASCII-only terminal reads; generated ids).
  double-key   `[Double: ...]`, `Set<Double>`: Swift's `-0.0 == 0.0` and `NaN != NaN` make one key
               and no key where Kotlin's `Double.equals` makes two and one.
  sort         `.sort`/`.sorted` (not `StableSort.sort`): Swift does not promise a stable sort, and
               `String <` is not Kotlin's UTF-16 order. Use `StableSort`, or say why the order is
               total (an index tie-break) or ties cannot be told apart.
  int-of-double `Int(x)`, `Int32(x)`, `Int64(x)` of a Double: traps on NaN and out of range, where
               Kotlin's `toInt()` gives 0 or saturates (and saturates to 32 bits). Use a saturating
               helper (`kotlinInt`, `kotlinLong`), or say why the value is in range. Flagged when the
               argument is not plainly an integer (a character, a code unit, a count).
  characters   `hasPrefix`, `hasSuffix`, `split(separator:)`, `String(x.dropFirst/dropLast/prefix/
               suffix(...))`: Characters (grapheme clusters), so a combining mark after the boundary
               changes the answer (`"participant:\\u{301}"` lacks the prefix `"participant:"`). Use
               `utf16HasPrefix`, `utf16HasSuffix`, `utf16Split`, `utf16DropFirst`, `utf16DropLast`.
  case-map     `lowercased()`, `uppercased()`: Swift lowercases `Σ` at the end of a word to `σ`,
               Kotlin to `ς`. Fine for matching ASCII words; say so.
  graph-copy   In Layout/Pele/PeleLayered.swift, one of the arrays the layered layout changes in place
               (`g.EFD`, `g.ETD`, `g.succE`, `g.predE`, `g.order`, `g.pos`) taken whole: a Swift local
               or argument is a snapshot where Kotlin's is the same array, so a helper that later
               writes it would read the old values in Swift only. Read it through `g` at each use, or
               say why a copy is meant (Kotlin copies too) or nothing can write it meanwhile.

An annotation is a comment containing `parity:` on the line or the line before, with the reason.
Usage: tools/check-parity.py (from anywhere; Python 3 standard library only). Run by CI.
"""

import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SWIFT = os.path.join(ROOT, "swift", "Sources", "MerfolkCore")

RULES = [
    ("string-key", re.compile(r"\[String\s*:|Set<String>|Dictionary<String\b|\[TextRequest\s*:|Set<TextRequest>")),
    ("double-key", re.compile(r"\[Double\s*:|Set<Double>|Dictionary<Double\b")),
    ("sort", re.compile(r"(?<!StableSort)\.sort(ed)?\s*(\(|\{)")),
    ("characters", re.compile(r"\.has(Prefix|Suffix)\(|\.split\(separator:|String\([^()]*\.(dropFirst|dropLast|prefix|suffix)\(")),
    ("case-map", re.compile(r"\.(lowercased|uppercased)\(\)")),
]

# Rules for one file: (the file under SWIFT, name, pattern).
FILE_RULES = [
    (os.path.join("Layout", "Pele", "PeleLayered.swift"), "graph-copy",
     re.compile(r"(?<![&\w.])g\.(EFD|ETD|succE|predE|order|pos)\b(?!\s*\[)(?!\s*=[^=])")),
]

CONVERSION = re.compile(r"(?<![A-Za-z0-9_.])(Int|Int32|Int64)\(")
# Arguments that are plainly integers: a character, code unit or code point; a count; another integer type.
INTEGRAL = re.compile(
    r"^(exactly:|truncatingIfNeeded:|clamping:|bitPattern:)"
    r"|\bch\(|\.value\b|\bUInt(8|16|32|64)?\b|\bInt32\.max\b|\.utf16\b|\.count\b|\blimbs\b"
    r"|^\s*(c|u|cp|unit|next|one|seq|carry|rest|digit|ch0)\s*(&?[-+]\s*.*)?$"
    r"|^\s*(text|s|u|units|t)\[[^\]]*\]\s*$|^\s*(at|v)\([^)]*\)\s*$|^\s*\(bits\b|^\s*String\("
)


def argument(line, start):
    """The text inside the parentheses that open at line[start - 1]."""
    depth = 1
    i = start
    while i < len(line) and depth:
        if line[i] == "(":
            depth += 1
        elif line[i] == ")":
            depth -= 1
        i += 1
    return line[start:i - 1] if depth == 0 else line[start:]


def annotated(lines, i):
    return "parity:" in lines[i] or (i > 0 and "parity:" in lines[i - 1])


def check_file(path):
    problems = []
    lines = open(path, encoding="utf-8").read().split("\n")
    rel = os.path.relpath(path, ROOT)
    for i, line in enumerate(lines):
        code = line.split("//", 1)[0] if not line.lstrip().startswith("///") else ""
        if not code.strip() or annotated(lines, i):
            continue
        for name, pattern in RULES:
            if pattern.search(code):
                problems.append("%s:%d: %s: %s" % (rel, i + 1, name, line.strip()))
        for file, name, pattern in FILE_RULES:
            if os.path.relpath(path, SWIFT) == file and pattern.search(code):
                problems.append("%s:%d: %s: %s" % (rel, i + 1, name, line.strip()))
        for m in CONVERSION.finditer(code):
            arg = argument(code, m.end())
            if not INTEGRAL.search(arg):
                problems.append("%s:%d: int-of-double: %s" % (rel, i + 1, line.strip()))
                break
    return problems


def main():
    if not os.path.isdir(SWIFT):
        print("error: no %s; update tools/check-parity.py" % os.path.relpath(SWIFT, ROOT), file=sys.stderr)
        return 1
    files = sorted(os.path.join(d, f) for d, _, fs in os.walk(SWIFT) for f in fs if f.endswith(".swift"))
    problems = []
    for f in files:
        problems += check_file(f)
    if problems:
        print("\n".join(problems))
        print("error: %d places of the kinds that have made Kotlin and Swift disagree; fix them, or add a "
              "`// parity: <why it is safe>` comment (see tools/check-parity.py)" % len(problems), file=sys.stderr)
        return 1
    print("check-parity: %d Swift core files, every flagged construct annotated" % len(files))
    return 0


if __name__ == "__main__":
    sys.exit(main())
