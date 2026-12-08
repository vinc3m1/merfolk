#!/usr/bin/env python3
"""Peak memory of a view render against its work units, one input per process
(docs/design/2026-12-01-render-limits.md, section "Sizing the budget").

    python3 tools/perf/budget/memory.py jvm <bundle.tsv> <out.tsv> [selection] [--jobs N]
        The smallest Java heap (-Xmx, serial GC, a 1 MB young generation) in which Peak.java runs the
        input's parse and both scenes, found by bisection to 1% or 256 KB, less the smallest for a
        trivial input: the most a render keeps alive at once, as a phone's heap limit sees it. HotSpot
        on macOS arm64 sizes the heap in 8 MB steps (512 times the 16 KB page), so that is the
        resolution there.
    python3 tools/perf/budget/memory.py android <serial> <bundle.tsv> <out.tsv> [selection]
        The same on an Android device or emulator, with dalvikvm (ART, JIT on) and its -Xmx; one
        process at a time (an emulator of one core).
    python3 tools/perf/budget/memory.py cold <serial or jvm> <bundle.tsv> <out.tsv> [selection] [--interpret]
        Not memory: each input's view render (parse and adaptive scene, one Control) as a fresh
        process's first and then its second, thread CPU and wall time: a first render before merfolk's
        code is compiled (Android: app_process, JIT on; --interpret: dalvikvm -Xint).
    python3 tools/perf/budget/memory.py swift <MerfolkBench> <bundle.tsv> <out.tsv> [selection] [--jobs N]
        The process's peak memory footprint (`/usr/bin/time -l`) running the Swift probe on the input
        alone (MERFOLK_BUDGET_QUICK=1, one round), less the same for a trivial input. The probe adds its
        Scale inputs on macOS, so a few MB is the resolution.

selection: --groups hostile,extra/chat,... (inputs of these groups), --top N (the N largest
legitimate renders of tools/perf/work-units.tsv), --every-corpus N (every Nth corpus fixture).

Output: input, units of a view render (the parse and its larger scene, from the run itself), peak
bytes above the trivial input's (-1: did not fit under the cap or did not finish). `sizing.py memory`
prints bytes a unit.
"""

import argparse
import concurrent.futures
import os
import re
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))
sys.path.insert(0, HERE)
import sizing  # noqa: E402

TRIVIAL = "baseline\ttrivial\tpie\\n    \"a\" : 1\n"


def bundle_lines(path):
    with open(path, encoding="utf-8") as fh:
        return [l for l in fh if l.strip()]


def select(lines, args):
    groups = set(g for g in (args.groups or "").split(",") if g)
    top = set()
    if args.top:
        rows = [r for r in sizing.load_work_units() if r["group"] not in sizing.NOT_LEGITIMATE]
        top = {r["key"] for r in sorted(rows, key=lambda r: -r["render"])[: args.top]}
    picked = []
    k = 0
    for i, line in enumerate(lines):
        group, name, _ = line.split("\t", 2)
        key = None
        if group.startswith("corpus/"):
            key = group[len("corpus/"):].removeprefix("mermaid-") + "/" + name
            if args.every_corpus and group != "corpus/fuzz-regressions":
                if k % args.every_corpus == 0:
                    picked.append(i)
                    k += 1
                    continue
                k += 1
        if group in groups or (key and key in top):
            picked.append(i)
    return picked


def bisect(fits, lo=0, hi=8192, cap=8 << 20):
    """The smallest heap in KB for which fits(KB) is true (at most cap), to 1% or 256 KB; in MB."""
    while not fits(hi):
        lo, hi = hi, hi * 2
        if hi > cap:
            return None
    while hi - lo > max(256, hi * 0.01):
        mid = (lo + hi) // 2
        if fits(mid):
            hi = mid
        else:
            lo = mid
    return hi / 1024


def jvm_classpath():
    stdlib = subprocess.run(["find", os.path.expanduser("~/.gradle/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib"),
                             "-name", "kotlin-stdlib-2.3.21.jar"], capture_output=True, text=True).stdout.split()[0]
    core = os.path.join(ROOT, "kotlin", "merfolk-core", "build", "classes", "kotlin")
    return f"{core}/main:{core}/bench:{stdlib}"


def run_jvm(args):
    lines = bundle_lines(args.bundle)
    picked = select(lines, args)
    cp = jvm_classpath()
    with tempfile.TemporaryDirectory() as tmp:
        subprocess.run(["javac", "-cp", cp, "-d", tmp, os.path.join(HERE, "Peak.java")], check=True)
        all_lines = [TRIVIAL] + lines

        def measure(index):
            units = [0]
            # The input alone in a file, so reading the bundle costs no heap.
            one = os.path.join(tmp, f"one-{index}.tsv")
            with open(one, "w", encoding="utf-8") as w:
                w.write(all_lines[index])

            def fits(kb):
                # A young generation of 1 MB, so the heap is the old generation plus 1 MB: the smallest
                # heap is then what the render keeps alive at its peak (a full collection runs before
                # an out-of-memory error), not that times the generations' ratio. Peak keeps a 16 MB
                # ballast, since HotSpot rounds a heap under 8 MB up to 8 MB.
                p = subprocess.run(["java", f"-Xmx{kb + 1024}k", "-Xmn1m", "-XX:+UseSerialGC", "-Xss8m", "-cp", f"{tmp}:{cp}",
                                    "Peak", one, "0"], capture_output=True, text=True, timeout=args.timeout)
                ok = p.returncode == 0 and p.stdout.startswith("ok")
                if ok:
                    units[0] = int(p.stdout.split()[1])
                return ok

            mb = bisect(fits, lo=16 << 10, hi=24 << 10)
            os.remove(one)
            return mb, units[0]

        base, _ = measure(0)
        print(f"baseline (trivial input): {base} MB", file=sys.stderr)
        write(args.out, f"jvm, smallest -Xmx less {base} MB for a trivial input", picked, lines,
              lambda i: measure(i + 1), args.jobs, base)


def android_setup(args, lines, tmp):
    """Dexes the core, the bench classes and Peak, and pushes them and the bundle (a trivial input first)."""
    sdk = os.environ.get("ANDROID_HOME", os.path.expanduser("~/Library/Android/sdk"))
    adb = [os.path.join(sdk, "platform-tools", "adb"), "-s", args.serial]
    d8 = sorted(subprocess.run(f"ls -d {sdk}/build-tools/*/d8", shell=True, capture_output=True, text=True).stdout.split())[-1]
    cp = jvm_classpath()
    subprocess.run(["javac", "--release", "8", "-cp", cp, "-d", os.path.join(tmp, "c"), os.path.join(HERE, "Peak.java")], check=True)
    core = os.path.join(ROOT, "kotlin", "merfolk-core", "build", "classes", "kotlin")
    jar = os.path.join(tmp, "classes.jar")
    subprocess.run(["jar", "cf", jar, "-C", f"{core}/main", ".", "-C", f"{core}/bench", ".", "-C", os.path.join(tmp, "c"), "."], check=True)
    dex = os.path.join(tmp, "peak.jar")
    subprocess.run([d8, "--release", "--min-api", "24", "--output", dex, jar, cp.split(":")[-1]], check=True)
    all_ = os.path.join(tmp, "all.tsv")
    with open(all_, "w", encoding="utf-8") as w:
        w.write(TRIVIAL)
        w.writelines(lines)
    subprocess.run(adb + ["push", dex, "/data/local/tmp/merfolk-peak.jar"], check=True, capture_output=True)
    subprocess.run(adb + ["push", all_, "/data/local/tmp/merfolk-peak.tsv"], check=True, capture_output=True)
    return adb


def run_android(args):
    lines = bundle_lines(args.bundle)
    picked = select(lines, args)
    with tempfile.TemporaryDirectory() as tmp:
        adb = android_setup(args, lines, tmp)

        def measure(index):
            units = [0]

            def fits(kb):
                cmd = ("vm=$(command -v dalvikvm64 || command -v dalvikvm); $vm -Xusejit:true "
                       f"-Xmx{kb}k -cp /data/local/tmp/merfolk-peak.jar Peak /data/local/tmp/merfolk-peak.tsv {index}")
                p = subprocess.run(adb + ["shell", cmd], capture_output=True, text=True, timeout=args.timeout)
                ok = p.stdout.startswith("ok")
                if ok:
                    units[0] = int(p.stdout.split()[1])
                return ok

            return bisect(fits, cap=args.cap << 10), units[0]

        base, _ = measure(0)
        print(f"baseline (trivial input): {base} MB", file=sys.stderr)
        write(args.out, f"android {args.serial}, dalvikvm -Xusejit:true, smallest -Xmx less {base} MB for a trivial input",
              picked, lines, lambda i: measure(i + 1), 1, base)


def run_cold(args):
    """Each input's view render as a fresh process's first, then again (Peak.java's cold mode)."""
    lines = bundle_lines(args.bundle)
    picked = select(lines, args)
    with tempfile.TemporaryDirectory() as tmp:
        if args.serial == "jvm":
            cp = jvm_classpath()
            subprocess.run(["javac", "-cp", cp, "-d", tmp, os.path.join(HERE, "Peak.java")], check=True)
            all_ = os.path.join(tmp, "all.tsv")
            with open(all_, "w", encoding="utf-8") as w:
                w.write(TRIVIAL)
                w.writelines(lines)

            def command(i):
                return ["java", "-Xss8m", "-cp", f"{tmp}:{cp}", "Peak", all_, str(i + 1), "cold"]
        else:
            adb = android_setup(args, lines, tmp)

            def command(i):
                vm = ("vm=$(command -v dalvikvm64 || command -v dalvikvm); $vm -Xint -cp /data/local/tmp/merfolk-peak.jar"
                      if args.interpret else "CLASSPATH=/data/local/tmp/merfolk-peak.jar app_process /data/local/tmp")
                return adb + ["shell", f"{vm} Peak /data/local/tmp/merfolk-peak.tsv {i + 1} cold"]

        with open(args.out, "w", encoding="utf-8") as out:
            mode = ", interpreted" if args.interpret else ""
            out.write(f"# cold view renders, {args.serial}{mode}: a fresh process's first render, then its second\n")
            out.write("input\tunits\tfirst_cpu_ns\tfirst_wall_ns\tsecond_cpu_ns\tsecond_wall_ns\n")
            for i in picked:
                group, name, _ = lines[i].split("\t", 2)
                p = subprocess.run(command(i), capture_output=True, text=True, timeout=args.timeout)
                rows = [l.split("\t") for l in p.stdout.splitlines() if l.startswith(("first", "second"))]
                if len(rows) != 2:
                    out.write(f"# {group}/{name}: {p.stdout[-200:]!r} {p.stderr[-200:]!r}\n")
                    continue
                out.write(f"{group}/{name}\t{rows[0][1]}\t{rows[0][2]}\t{rows[0][3]}\t{rows[1][2]}\t{rows[1][3]}\n")
                out.flush()
    print(f"wrote {args.out}", file=sys.stderr)


def run_swift(args):
    lines = bundle_lines(args.bundle)
    picked = select(lines, args)
    env = dict(os.environ, MERFOLK_BUDGET_QUICK="1")

    def footprint(line):
        with tempfile.TemporaryDirectory() as tmp:
            one = os.path.join(tmp, "one.tsv")
            with open(one, "w", encoding="utf-8") as w:
                w.write(line)
            p = subprocess.run(["/usr/bin/time", "-l", args.bench, "budget", one, os.path.join(tmp, "out.tsv"), "1"],
                               capture_output=True, text=True, env=env, timeout=args.timeout)
            m = re.search(r"(\d+)\s+peak memory footprint", p.stderr)
            units = 0
            out = os.path.join(tmp, "out.tsv")
            if os.path.exists(out):
                _, rows = sizing.load_run(out)
                rs = [x for x in sizing.renders(rows) if x["group"] != "scale"]
                units = rs[0]["units"] if rs else 0
            return (int(m.group(1)) if m and p.returncode == 0 else None), units

    base = min(footprint(TRIVIAL)[0] for _ in range(3))
    print(f"baseline (trivial input): {base / 1e6:.1f} MB", file=sys.stderr)

    def measure(i):
        b, units = footprint(lines[i])
        return (None if b is None else b / 2**20), units

    write(args.out, f"swift {args.bench}, peak memory footprint less {base / 2**20:.1f} MB for a trivial input", picked, lines,
          measure, args.jobs, base / 2**20)


def write(path, title, picked, lines, measure, jobs, base):
    results = {}
    with concurrent.futures.ThreadPoolExecutor(max_workers=jobs) as ex:
        futs = {ex.submit(measure, i): i for i in picked}
        for n, f in enumerate(concurrent.futures.as_completed(futs), 1):
            i = futs[f]
            try:
                results[i] = f.result()
            except Exception as e:  # a timeout: no number
                results[i] = (None, 0)
                print(f"{lines[i][:60]!r}: {e}", file=sys.stderr)
            if n % 20 == 0:
                print(f"memory: {n} / {len(picked)}", file=sys.stderr)
    with open(path, "w", encoding="utf-8") as out:
        out.write(f"# {title}\n")
        out.write("input\tunits\tpeak_bytes\n")
        for i in picked:
            group, name, _ = lines[i].split("\t", 2)
            mb, units = results[i]
            peak = -1 if mb is None else int(max(0.0, mb - base) * 2**20)
            out.write(f"{group}/{name}\t{units}\t{peak}\n")
    print(f"wrote {path}", file=sys.stderr)


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    for name in ("jvm", "android", "swift", "cold"):
        p = sub.add_parser(name)
        if name in ("android", "cold"):
            p.add_argument("serial", help="an adb serial (cold: or jvm)")
            p.add_argument("--cap", type=int, default=1024)
            p.add_argument("--interpret", action="store_true", help="cold on Android: dalvikvm -Xint")
        if name == "swift":
            p.add_argument("bench")
        p.add_argument("bundle")
        p.add_argument("out")
        p.add_argument("--groups")
        p.add_argument("--top", type=int, default=0)
        p.add_argument("--every-corpus", type=int, default=0)
        p.add_argument("--jobs", type=int, default=4)
        p.add_argument("--timeout", type=float, default=600)
    args = ap.parse_args()
    {"jvm": run_jvm, "android": run_android, "swift": run_swift, "cold": run_cold}[args.cmd](args)


if __name__ == "__main__":
    main()
