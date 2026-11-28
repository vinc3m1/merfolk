#!/usr/bin/env python3
"""Compares a measured size table with its committed baseline (tools/size/, docs/testing.md).

usage: compare.py <baseline.tsv> <measured.tsv> <update command>

Both files hold `name<TAB>bytes` lines; `#` lines are comments and a `toolchain<TAB>text` line names
the compiler that made the sizes. A size more than MARGIN above its baseline fails (TOOLCHAIN_MARGIN
when the toolchains differ, since another compiler moves every size a little); one more than MARGIN
below it is reported, so the baseline can be lowered and the margin stays tight. A name in one file
but not the other fails.
"""
import os
import sys

MARGIN = 0.05
TOOLCHAIN_MARGIN = 0.15


def read(path):
    sizes = {}
    toolchain = None
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\n")
            if not line or line.startswith("#"):
                continue
            name, value = line.split("\t", 1)
            if name == "toolchain":
                toolchain = value
            else:
                sizes[name] = int(value)
    return sizes, toolchain


def annotate(level, text):
    if os.environ.get("GITHUB_ACTIONS") == "true":
        print(f"::{level} title=size gate::{text}")


def main(argv):
    if len(argv) != 4:
        print(__doc__.strip().splitlines()[2], file=sys.stderr)
        return 2
    baseline_path, measured_path, update = argv[1], argv[2], argv[3]
    if not os.path.isfile(baseline_path):
        print(f"size gate: {baseline_path} is missing; run {update}", file=sys.stderr)
        return 1
    base, base_toolchain = read(baseline_path)
    now, now_toolchain = read(measured_path)
    margin = MARGIN
    if base_toolchain != now_toolchain:
        margin = TOOLCHAIN_MARGIN
        text = (f"the baseline was measured with {base_toolchain}, this run uses {now_toolchain}: "
                f"checking with a {int(margin * 100)}% margin instead of {int(MARGIN * 100)}%")
        annotate("warning", text)
        print(f"size gate: {text}")
    failures = []
    print(f"size gate: {'artifact':<44} {'baseline':>10} {'now':>10} {'change':>8}")
    for name in sorted(set(base) | set(now)):
        if name not in now:
            failures.append(f"{name} is in {baseline_path} but was not measured")
            continue
        if name not in base:
            failures.append(f"{name} ({now[name]} bytes) is not in {baseline_path}")
            continue
        b, n = base[name], now[name]
        change = (n - b) / b if b else 0.0
        print(f"size gate: {name:<44} {b:>10} {n:>10} {change:>+8.1%}")
        if n > b * (1 + margin):
            failures.append(f"{name} grew from {b} to {n} bytes ({change:+.1%}, limit +{int(margin * 100)}%)")
        elif n < b * (1 - MARGIN):
            text = f"{name} shrank from {b} to {n} bytes ({change:+.1%}); run {update} to lower the baseline"
            annotate("notice", text)
            print(f"size gate: {text}")
    if failures:
        for f in failures:
            annotate("error", f)
            print(f"size gate: {f}", file=sys.stderr)
        print(f"size gate: if the growth is intended, run {update} and commit the baseline (docs/testing.md)", file=sys.stderr)
        return 1
    print("size gate: passed")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
