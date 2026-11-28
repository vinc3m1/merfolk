#!/usr/bin/env python3
"""The Android half of the size gate (docs/testing.md, "Performance, size, coverage and mutation gates").

Measures the published artifacts against tools/size/android.tsv: the merfolk-core jar and the
merfolk-android and merfolk-compose release AARs, each as a file and as the uncompressed size of the
classes in it (what R8 starts from in an app). Builds them first with Gradle, unless --no-build.

usage: tools/size/android-size.py --check | --update [--no-build]

MERFOLK_SIZE_OUT=<dir> also writes the measured table there. The sizes depend on the Kotlin compiler
and the Android Gradle plugin, so android.tsv records their versions (from gradle/libs.versions.toml);
with others the check runs with a wider margin and warns (compare.py).
"""
import io
import os
import re
import subprocess
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
KOTLIN = os.path.join(ROOT, "kotlin")
BASELINE = os.path.join(ROOT, "tools", "size", "android.tsv")
UPDATE = "tools/size/android-size.py --update"


def version():
    with open(os.path.join(KOTLIN, "gradle.properties"), encoding="utf-8") as f:
        for line in f:
            m = re.match(r"\s*VERSION_NAME\s*=\s*(\S+)", line) or re.match(r"\s*version\s*=\s*(\S+)", line)
            if m:
                return m.group(1)
    raise SystemExit("android-size: no version in kotlin/gradle.properties")


def toolchain():
    with open(os.path.join(KOTLIN, "gradle", "libs.versions.toml"), encoding="utf-8") as f:
        text = f.read()
    kotlin = re.search(r'^kotlin = "([^"]+)"', text, re.M).group(1)
    agp = re.search(r'^agp = "([^"]+)"', text, re.M).group(1)
    return f"Kotlin {kotlin}, Android Gradle plugin {agp}"


def class_bytes(z):
    return sum(i.file_size for i in z.infolist() if i.filename.endswith(".class"))


def measure():
    v = version()
    rows = []
    jar = os.path.join(KOTLIN, "merfolk-core", "build", "libs", f"merfolk-core-{v}.jar")
    with zipfile.ZipFile(jar) as z:
        rows.append(("merfolk-core.jar", os.path.getsize(jar)))
        rows.append(("merfolk-core.jar classes (uncompressed)", class_bytes(z)))
    for module in ("merfolk-android", "merfolk-compose"):
        aar = os.path.join(KOTLIN, module, "build", "outputs", "aar", f"{module}-release.aar")
        with zipfile.ZipFile(aar) as z:
            rows.append((f"{module}.aar", os.path.getsize(aar)))
            with zipfile.ZipFile(io.BytesIO(z.read("classes.jar"))) as classes:
                rows.append((f"{module}.aar classes (uncompressed)", class_bytes(classes)))
    return rows


def main(argv):
    args = argv[1:]
    if not args or args[0] not in ("--check", "--update") or any(a != "--no-build" for a in args[1:]):
        print("usage: tools/size/android-size.py --check | --update [--no-build]", file=sys.stderr)
        return 2
    if "--no-build" not in args:
        gradlew = os.path.join(KOTLIN, "gradlew")
        subprocess.run([gradlew, "-q", "--console=plain", ":merfolk-core:jar",
                        ":merfolk-android:bundleReleaseAar", ":merfolk-compose:bundleReleaseAar"], cwd=KOTLIN, check=True)
    text = "# Bytes of merfolk's published Android artifacts (tools/size/android-size.py).\n"
    text += f"toolchain\t{toolchain()}\n"
    for name, size in measure():
        text += f"{name}\t{size}\n"
    out = os.environ.get("MERFOLK_SIZE_OUT")
    if out:
        os.makedirs(out, exist_ok=True)
        with open(os.path.join(out, "android.tsv"), "w", encoding="utf-8") as f:
            f.write(text)
    if args[0] == "--update":
        with open(BASELINE, "w", encoding="utf-8") as f:
            f.write(text)
        print(text, end="")
        return 0
    measured = os.path.join(KOTLIN, "build", "size-android.tsv")
    os.makedirs(os.path.dirname(measured), exist_ok=True)
    with open(measured, "w", encoding="utf-8") as f:
        f.write(text)
    sys.dont_write_bytecode = True
    sys.path.insert(0, os.path.join(ROOT, "tools", "size"))
    import compare
    return compare.main(["compare.py", BASELINE, measured, UPDATE])


if __name__ == "__main__":
    sys.exit(main(sys.argv))
