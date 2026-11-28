#!/usr/bin/env python3
"""Cross-language differential: Kotlin and Swift must agree byte for byte on generated diagrams.

Each round, the Kotlin generator writes inputs (tools/xfuzz/README.md), both cores run every input
through every conformance stage and write per-stage digests of the canonical JSON, and this script
compares them. A difference is a divergence: its input and both languages' full JSON are kept in
<out>/divergences/<id>/ with a summary of the differing paths, and the run fails.

  xfuzz.py run [--seed N] [--count N] [--rounds N | --minutes M] [--families a,b] [--out DIR]
  xfuzz.py replay PATH...       inputs (directories with source.mmd, or .mmd files): both languages in full
  xfuzz.py minimise DIR         shrinks a divergence's source.mmd while the same stage still differs
  xfuzz.py check-swift DIR      CI: Swift on DIR/inputs against DIR/kotlin.tsv made on another machine

MERFOLK_FAMILIES=a,b (or --families) keeps the generated inputs to those families. Needs Java (for
Gradle) and Swift on the same machine (check-swift: Swift only); only the Python standard library.
"""

import argparse
import json
import os
import shutil
import subprocess
import sys
import time

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
KOTLIN = os.path.join(ROOT, "kotlin")
LANGS = ("kotlin", "swift")


def log(msg):
    print(msg, flush=True)


def gradle(tasks, props):
    # XFUZZ_GRADLE_ARGS: more arguments for every Gradle call (for example --offline).
    extra = os.environ.get("XFUZZ_GRADLE_ARGS", "").split()
    cmd = ["./gradlew", "-q", "--console=plain"] + extra + tasks + ["-P%s=%s" % kv for kv in props.items()]
    r = subprocess.run(cmd, cwd=KOTLIN)
    if r.returncode != 0:
        raise SystemExit("xfuzz: gradle %s failed (exit %d)" % (" ".join(tasks), r.returncode))


def swift_flags(config):
    return ["-c", "release", "-Xswiftc", "-enable-testing"] if config == "release" else []


def swift_build(config):
    log("xfuzz: building the Swift tests (%s)" % config)
    r = subprocess.run(["swift", "build", "--build-tests"] + swift_flags(config), cwd=ROOT, stdout=subprocess.DEVNULL)
    if r.returncode != 0:
        raise SystemExit("xfuzz: swift build failed")


def swift_dump(round_dir, config, full=False):
    """Runs the Swift dump; returns the ids of inputs that were running when it trapped (empty if none)."""
    env = dict(os.environ, MERFOLK_XFUZZ_DIR=round_dir)
    if full:
        env["MERFOLK_XFUZZ_FULL"] = "1"
    out = os.path.join(round_dir, "swift")
    trapped = []
    for _ in range(4):
        r = subprocess.run(
            ["swift", "test", "--skip-build"] + swift_flags(config) + ["--filter", "DifferentialTests/dump"],
            cwd=ROOT, env=env, capture_output=True, text=True,
        )
        for line in r.stdout.splitlines():
            if line.startswith("xfuzz dump"):
                log(line)
        if r.returncode == 0 and (full or os.path.exists(os.path.join(round_dir, "swift.tsv"))):
            return trapped
        # A trap: the inputs still marked running are the suspects. Set them aside and go again.
        running = sorted(f[: -len(".running")] for f in os.listdir(out) if f.endswith(".running")) if os.path.isdir(out) else []
        if not running:
            sys.stderr.write(r.stdout[-4000:] + r.stderr[-4000:])
            raise SystemExit("xfuzz: the Swift dump failed without a running input")
        for id_ in running:
            trapped.append(id_)
            shutil.move(os.path.join(round_dir, "inputs", id_), os.path.join(round_dir, "trapped-" + id_))
            os.remove(os.path.join(out, id_ + ".running"))
    raise SystemExit("xfuzz: the Swift dump kept trapping")


def read_tsv(path):
    result = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            id_, stage, digest = line.rstrip("\n").split("\t")
            result.setdefault(id_, {})[stage] = digest
    return result


def input_meta(input_dir):
    with open(os.path.join(input_dir, "input.json"), encoding="utf-8") as f:
        return json.load(f)


def json_diffs(a, b, path="$", out=None, limit=40):
    """The paths where two JSON values differ, at most `limit` of them."""
    if out is None:
        out = []
    if len(out) >= limit:
        return out
    if isinstance(a, dict) and isinstance(b, dict):
        for k in sorted(set(a) | set(b)):
            if k not in a:
                out.append("%s.%s: only in swift" % (path, k))
            elif k not in b:
                out.append("%s.%s: only in kotlin" % (path, k))
            else:
                json_diffs(a[k], b[k], "%s.%s" % (path, k), out, limit)
    elif isinstance(a, list) and isinstance(b, list):
        if len(a) != len(b):
            out.append("%s: kotlin has %d items, swift %d" % (path, len(a), len(b)))
        for i in range(min(len(a), len(b))):
            json_diffs(a[i], b[i], "%s[%d]" % (path, i), out, limit)
    elif a != b or type(a) is not type(b):
        out.append("%s: kotlin %s, swift %s" % (path, json.dumps(a, ensure_ascii=False)[:200], json.dumps(b, ensure_ascii=False)[:200]))
    return out


def full_dump(dir_, config):
    """Both languages' full JSON for every input in dir_/inputs."""
    for lang in LANGS:
        shutil.rmtree(os.path.join(dir_, lang), ignore_errors=True)
    gradle([":merfolk-core:xfuzzDump"], {"xfuzz.dir": dir_, "xfuzz.full": "true"})
    trapped = swift_dump(dir_, config, full=True)
    return trapped


def describe(dir_, id_):
    """The differing paths of one input after a full dump, per stage."""
    docs = {}
    for lang in LANGS:
        p = os.path.join(dir_, lang, id_ + ".json")
        docs[lang] = json.load(open(p, encoding="utf-8")) if os.path.exists(p) else None
    if docs["kotlin"] is None or docs["swift"] is None:
        return ["missing output: " + ", ".join(lang for lang in LANGS if docs[lang] is None)]
    return json_diffs(docs["kotlin"], docs["swift"])


def keep_divergences(round_dir, ids, trapped, out, config):
    """Copies diverging inputs to out/divergences with both languages' JSON and a summary."""
    ddir = os.path.join(out, "divergences")
    work = os.path.join(out, "work-divergences")
    shutil.rmtree(work, ignore_errors=True)
    os.makedirs(os.path.join(work, "inputs"))
    for id_ in ids:
        shutil.copytree(os.path.join(round_dir, "inputs", id_), os.path.join(work, "inputs", id_))
    if ids:
        full_dump(work, config)
    os.makedirs(ddir, exist_ok=True)
    lines = []
    for id_ in ids:
        target = os.path.join(ddir, id_)
        shutil.rmtree(target, ignore_errors=True)
        shutil.copytree(os.path.join(work, "inputs", id_), target)
        for lang in LANGS:
            for ext in (".json", ".errors.txt"):
                p = os.path.join(work, lang, id_ + ext)
                if os.path.exists(p):
                    shutil.copy(p, os.path.join(target, lang + ext))
        diffs = describe(work, id_) or [
            "the full outputs agree: the digest run differed only because a dump failed there (see the round's log, "
            "for example a Kotlin worker out of memory)"]
        with open(os.path.join(target, "diff.txt"), "w", encoding="utf-8") as f:
            f.write("\n".join(diffs) + "\n")
        meta = input_meta(target)
        lines.append("%s (%s, %s):\n    %s" % (id_, meta.get("family"), meta.get("origin"), "\n    ".join(diffs[:8])))
    for id_ in trapped:
        target = os.path.join(ddir, "trap-" + id_)
        shutil.rmtree(target, ignore_errors=True)
        shutil.copytree(os.path.join(round_dir, "trapped-" + id_), target)
        lines.append("%s: Swift trapped (or was running it when another input trapped)" % id_)
    shutil.rmtree(work, ignore_errors=True)
    return lines


def compare(round_dir):
    k = read_tsv(os.path.join(round_dir, "kotlin.tsv"))
    s = read_tsv(os.path.join(round_dir, "swift.tsv"))
    return sorted(id_ for id_ in set(k) | set(s) if k.get(id_) != s.get(id_)), k, s


def cmd_run(args):
    out = os.path.abspath(args.out)
    os.makedirs(out, exist_ok=True)
    families = args.families if args.families is not None else os.environ.get("MERFOLK_FAMILIES", "")
    if not args.skip_swift_build:
        swift_build(args.swift_config)
    deadline = time.time() + args.minutes * 60 if args.minutes else None
    total = 0
    by_family = {}
    report = []
    r = 0
    started = time.time()
    while (deadline is None and r < args.rounds) or (deadline is not None and (r == 0 or time.time() < deadline)):
        seed = args.seed + r
        round_dir = os.path.join(out, "round-%d" % seed)
        shutil.rmtree(round_dir, ignore_errors=True)
        os.makedirs(round_dir)
        t0 = time.time()
        props = {"xfuzz.dir": round_dir, "xfuzz.seed": str(seed), "xfuzz.count": str(args.count), "xfuzz.families": families}
        gradle([":merfolk-core:xfuzzGenerate", ":merfolk-core:xfuzzDump"], props)
        trapped = swift_dump(round_dir, args.swift_config)
        diverging, k, _ = compare(round_dir)
        diverging = [i for i in diverging if os.path.isdir(os.path.join(round_dir, "inputs", i))]
        for id_ in k:
            fam = input_meta(os.path.join(round_dir, "inputs", id_)).get("family") if os.path.isdir(os.path.join(round_dir, "inputs", id_)) else "?"
            by_family[fam] = by_family.get(fam, 0) + 1
        total += len(k) + len(trapped)
        log("xfuzz: round seed %d: %d inputs, %d diverging, %d trapped (%.0f s)" % (seed, len(k) + len(trapped), len(diverging), len(trapped), time.time() - t0))
        if diverging or trapped:
            report += keep_divergences(round_dir, diverging, trapped, out, args.swift_config)
        if not args.keep:
            shutil.rmtree(round_dir, ignore_errors=True)
        r += 1
    summary = "xfuzz: %d rounds, %d inputs in %.0f s (%s); %d divergences" % (
        r, total, time.time() - started, ", ".join("%s %d" % kv for kv in sorted(by_family.items())), len(report))
    log(summary)
    with open(os.path.join(out, "summary.txt"), "w", encoding="utf-8") as f:
        f.write(summary + "\n" + "\n".join(report) + ("\n" if report else ""))
    if report:
        log("\n".join(report))
        log("xfuzz: divergences kept in %s" % os.path.join(out, "divergences"))
        return 1
    return 0


DEFAULT_STEPS = '{\n  "steps": [\n    {\n      "isFinal": true\n    }\n  ]\n}\n'
DEFAULT_VIEWPORTS = '[\n  {"width": 358},\n  {"width": null, "policy": "asAuthored"}\n]\n'


def stage_inputs(paths, dir_):
    """Copies inputs (directories, or bare .mmd files given default steps and viewports) into dir_/inputs."""
    os.makedirs(os.path.join(dir_, "inputs"), exist_ok=True)
    ids = []
    for p in paths:
        p = os.path.abspath(p)
        id_ = os.path.basename(p.rstrip("/")).replace(".mmd", "")
        target = os.path.join(dir_, "inputs", id_)
        if os.path.isdir(p):
            os.makedirs(target)
            for name in ("source.mmd", "steps.json", "viewports.json", "input.json"):
                src = os.path.join(p, name)
                if os.path.exists(src):
                    shutil.copy(src, target)
        else:
            os.makedirs(target)
            shutil.copy(p, os.path.join(target, "source.mmd"))
        for name, text in (("steps.json", DEFAULT_STEPS), ("viewports.json", DEFAULT_VIEWPORTS),
                           ("input.json", '{"family": null, "now": null, "origin": "replay"}\n')):
            if not os.path.exists(os.path.join(target, name)):
                open(os.path.join(target, name), "w", encoding="utf-8").write(text)
        ids.append(id_)
    return ids


def cmd_replay(args):
    dir_ = os.path.abspath(os.path.join(args.out, "replay"))
    shutil.rmtree(dir_, ignore_errors=True)
    ids = stage_inputs(args.paths, dir_)
    if not args.skip_swift_build:
        swift_build(args.swift_config)
    trapped = full_dump(dir_, args.swift_config)
    failed = bool(trapped)
    for id_ in ids:
        if id_ in trapped:
            log("%s: Swift trapped" % id_)
            continue
        diffs = describe(dir_, id_)
        log("%s: %s" % (id_, "agree" if not diffs else "DIFFER\n    " + "\n    ".join(diffs)))
        failed |= bool(diffs)
    log("xfuzz: full outputs in %s/{kotlin,swift}" % dir_)
    return 1 if failed else 0


def cmd_minimise(args):
    src_dir = os.path.abspath(args.path)
    source = open(os.path.join(src_dir, "source.mmd"), encoding="utf-8", newline="").read()
    work = os.path.abspath(os.path.join(args.out, "minimise"))
    if not args.skip_swift_build:
        swift_build(args.swift_config)

    def diverging_stages(candidates):
        """For each candidate source, the set of stages whose digests differ (or None after a trap)."""
        shutil.rmtree(work, ignore_errors=True)
        os.makedirs(os.path.join(work, "inputs"))
        for i, text in enumerate(candidates):
            d = os.path.join(work, "inputs", "c%05d" % i)
            os.makedirs(d)
            open(os.path.join(d, "source.mmd"), "w", encoding="utf-8", newline="").write(text)
            for name in ("steps.json", "viewports.json", "input.json"):
                shutil.copy(os.path.join(src_dir, name), d)
            if name_steps_use_ends(src_dir):
                open(os.path.join(d, "steps.json"), "w", encoding="utf-8").write('{\n  "everyPrefix": true\n}\n')
        gradle([":merfolk-core:xfuzzDump"], {"xfuzz.dir": work})
        trapped = swift_dump(work, args.swift_config)
        k = read_tsv(os.path.join(work, "kotlin.tsv"))
        s = read_tsv(os.path.join(work, "swift.tsv"))
        result = []
        for i in range(len(candidates)):
            id_ = "c%05d" % i
            if id_ in trapped:
                result.append(None)
                continue
            a, b = k.get(id_, {}), s.get(id_, {})
            result.append({st for st in set(a) | set(b) if a.get(st) != b.get(st)})
        return result

    first = diverging_stages([source])[0]
    if not first:
        log("xfuzz: %s does not diverge" % src_dir)
        return 1
    target = sorted(first)[0] if args.stage is None else args.stage
    log("xfuzz: minimising on stage %s (differing: %s), %d UTF-16 units" % (target, ", ".join(sorted(first)), utf16_len(source)))

    def still(cands):
        res = diverging_stages(cands)
        for c, r in zip(cands, res):
            if r is not None and target in r:
                return c
        return None

    # Delta debugging, first on lines, then on characters (never splitting a surrogate pair).
    for unit in ("line", "char"):
        parts = source.split("\n") if unit == "line" else list(source)
        joiner = "\n" if unit == "line" else ""
        n = 2
        while len(parts) >= 2:
            size = max(1, len(parts) // n)
            cands = []
            for start in range(0, len(parts), size):
                rest = parts[:start] + parts[start + size:]
                if rest:
                    cands.append(joiner.join(rest))
            found = still(cands[:400])
            if found is not None:
                parts = found.split("\n") if unit == "line" else list(found)
                n = max(n - 1, 2)
                log("xfuzz: %d %ss" % (len(parts), unit))
            elif size == 1:
                break
            else:
                n = min(n * 2, len(parts))
        source = joiner.join(parts)
    out_path = os.path.join(src_dir, "minimised.mmd")
    open(out_path, "w", encoding="utf-8", newline="").write(source)
    log("xfuzz: %d UTF-16 units, written to %s:\n%s" % (utf16_len(source), out_path, source))
    return 0


def cmd_check_swift(args):
    """CI's Swift half: DIR holds inputs and kotlin.tsv from another machine; run Swift and compare."""
    dir_ = os.path.abspath(args.dir)
    if not args.skip_swift_build:
        swift_build(args.swift_config)
    trapped = swift_dump(dir_, args.swift_config)
    diverging, k, _ = compare(dir_)
    diverging = [i for i in diverging if os.path.isdir(os.path.join(dir_, "inputs", i))]
    report = os.path.join(dir_, "divergences")
    shutil.rmtree(report, ignore_errors=True)
    if diverging:
        # Keep the inputs and Swift's full JSON; the Kotlin side's comes from `replay` on a machine with both.
        work = os.path.join(dir_, "work")
        shutil.rmtree(work, ignore_errors=True)
        os.makedirs(os.path.join(work, "inputs"))
        for id_ in diverging:
            shutil.copytree(os.path.join(dir_, "inputs", id_), os.path.join(work, "inputs", id_))
        swift_dump(work, args.swift_config, full=True)
        for id_ in diverging:
            target = os.path.join(report, id_)
            shutil.copytree(os.path.join(work, "inputs", id_), target)
            p = os.path.join(work, "swift", id_ + ".json")
            if os.path.exists(p):
                shutil.copy(p, os.path.join(target, "swift.json"))
            stages = sorted(st for st in set(k.get(id_, {})) if k.get(id_, {}).get(st) != read_tsv(os.path.join(dir_, "swift.tsv")).get(id_, {}).get(st))
            log("%s (%s): stages %s differ" % (id_, input_meta(target).get("family"), ", ".join(stages)))
    for id_ in trapped:
        shutil.copytree(os.path.join(dir_, "trapped-" + id_), os.path.join(report, "trap-" + id_))
        log("%s: Swift trapped" % id_)
    log("xfuzz: %d inputs, %d diverging, %d trapped" % (len(k), len(diverging), len(trapped)))
    if diverging or trapped:
        log("xfuzz: kept in %s; see what differs with: python3 tools/xfuzz/xfuzz.py replay <that directory>/<id>" % report)
        return 1
    return 0


def name_steps_use_ends(src_dir):
    try:
        return '"end"' in open(os.path.join(src_dir, "steps.json"), encoding="utf-8").read()
    except OSError:
        return False


def utf16_len(s):
    return len(s.encode("utf-16-le")) // 2


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--out", default=os.path.join(ROOT, "build", "xfuzz"), help="working and findings directory (default build/xfuzz)")
    p.add_argument("--swift-config", choices=("release", "debug"), default="release", help="Swift build (default release)")
    p.add_argument("--skip-swift-build", action="store_true", help="the Swift tests are already built for --swift-config")
    sub = p.add_subparsers(dest="cmd", required=True)
    r = sub.add_parser("run", help="generate, run both languages, compare")
    r.add_argument("--seed", type=int, default=1, help="first round's seed; round r uses seed + r (default 1)")
    r.add_argument("--count", type=int, default=2000, help="inputs per round (default 2000)")
    r.add_argument("--rounds", type=int, default=1, help="rounds to run (default 1)")
    r.add_argument("--minutes", type=float, default=0, help="run rounds until this many minutes have passed (overrides --rounds)")
    r.add_argument("--families", default=None, help="comma-separated families (default MERFOLK_FAMILIES, else all)")
    r.add_argument("--keep", action="store_true", help="keep each round's inputs and digests")
    rp = sub.add_parser("replay", help="run inputs through both languages in full and show what differs")
    rp.add_argument("paths", nargs="+")
    m = sub.add_parser("minimise", help="shrink a divergence's source")
    m.add_argument("path")
    m.add_argument("--stage", default=None, help="the stage that must keep differing (default the first that does)")
    c = sub.add_parser("check-swift", help="CI: run Swift on DIR's inputs and compare with DIR/kotlin.tsv made elsewhere")
    c.add_argument("dir")
    args = p.parse_args()
    return {"run": cmd_run, "replay": cmd_replay, "minimise": cmd_minimise, "check-swift": cmd_check_swift}[args.cmd](args)


if __name__ == "__main__":
    sys.exit(main())
