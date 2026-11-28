#!/usr/bin/env python3
"""Checks a staging repository before it becomes a Maven Central bundle (docs/RELEASING.md).

usage: tools/release/check-bundle.py [--signed] [--version X.Y.Z] [DIR]

DIR defaults to kotlin/build/staging-deploy, which
`./gradlew publishAllPublicationsToStagingRepository` writes. For each published module
(merfolk-core, merfolk-android, merfolk-compose) it checks that:

- the POM, the Gradle module metadata, the main archive (jar or AAR), the sources jar and the
  javadoc jar are there, each with its .md5 and .sha1 (and, with --signed, a .asc signature);
- the POM has what the Portal requires: name, description, url, licences, developers and scm;
- every jar and AAR holds META-INF/merfolk/LICENSE-MIT, LICENSE-APACHE and THIRD_PARTY_NOTICES.md,
  byte for byte the files at the repository root;
- with --version, the version is that one (a release tag must match kotlin/gradle.properties).

With --signed it also runs `gpg --verify` on every signature when gpg is on the PATH (the public key
must be in the keyring). Exits 1 and lists every problem when anything is missing.
"""
import hashlib
import os
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
MODULES = ("merfolk-core", "merfolk-android", "merfolk-compose")
LEGAL = ("LICENSE-MIT", "LICENSE-APACHE", "THIRD_PARTY_NOTICES.md")
POM_NS = "{http://maven.apache.org/POM/4.0.0}"


def main(argv):
    signed = "--signed" in argv
    version = None
    rest = []
    i = 0
    while i < len(argv):
        a = argv[i]
        if a == "--signed":
            pass
        elif a == "--version":
            i += 1
            version = argv[i] if i < len(argv) else None
        elif a in ("-h", "--help"):
            print(__doc__)
            return 0
        else:
            rest.append(a)
        i += 1
    staging = rest[0] if rest else os.path.join(ROOT, "kotlin", "build", "staging-deploy")
    group_dir = os.path.join(staging, "com", "makeramen")
    problems = []
    legal = {}
    for name in LEGAL:
        with open(os.path.join(ROOT, name), "rb") as f:
            legal[name] = f.read()
    verify = signed and shutil.which("gpg") is not None
    checked = 0

    for module in MODULES:
        module_dir = os.path.join(group_dir, module)
        if not os.path.isdir(module_dir):
            problems.append(f"{module}: not in {staging}")
            continue
        versions = sorted(d for d in os.listdir(module_dir) if os.path.isdir(os.path.join(module_dir, d)))
        if len(versions) != 1:
            problems.append(f"{module}: expected one version, found {versions or 'none'} (rm -rf the staging folder first)")
            continue
        v = versions[0]
        if version is not None and v != version:
            problems.append(f"{module}: version {v}, expected {version}")
        vdir = os.path.join(module_dir, v)
        files = sorted(os.listdir(vdir))
        # A snapshot's files carry a timestamp in place of the version: find them by suffix.
        def one(suffix):
            found = [f for f in files if f.startswith(module + "-") and f.endswith(suffix)]
            if suffix == ".jar":
                found = [f for f in found if not f.endswith(("-sources.jar", "-javadoc.jar"))]
            if len(found) != 1:
                problems.append(f"{module} {v}: expected one *{suffix}, found {found or 'none'}")
                return None
            return found[0]

        main_suffix = ".jar" if module == "merfolk-core" else ".aar"
        wanted = [one(".pom"), one(".module"), one(main_suffix), one("-sources.jar"), one("-javadoc.jar")]
        for f in [w for w in wanted if w]:
            path = os.path.join(vdir, f)
            for ext in (".md5", ".sha1"):
                if f + ext not in files:
                    problems.append(f"{module}: {f}{ext} missing")
                else:
                    algo = hashlib.md5 if ext == ".md5" else hashlib.sha1
                    with open(path, "rb") as fh:
                        digest = algo(fh.read()).hexdigest()
                    with open(path + ext, encoding="ascii") as fh:
                        recorded = (fh.read().split() or [""])[0]
                    if recorded != digest:
                        problems.append(f"{module}: {f}{ext} does not match the file")
            if signed:
                if f + ".asc" not in files:
                    problems.append(f"{module}: {f}.asc missing (was a signing key given?)")
                elif verify:
                    r = subprocess.run(["gpg", "--batch", "--verify", path + ".asc", path],
                                       stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
                    if r.returncode != 0:
                        problems.append(f"{module}: gpg --verify {f}.asc failed:\n{r.stdout.decode(errors='replace')}")
            if f.endswith(".jar") or f.endswith(".aar"):
                checked += 1
                with zipfile.ZipFile(path) as z:
                    names = set(z.namelist())
                    for name in LEGAL:
                        entry = f"META-INF/merfolk/{name}"
                        if entry not in names:
                            problems.append(f"{module}: {f} has no {entry}")
                        elif z.read(entry) != legal[name]:
                            problems.append(f"{module}: {f}'s {entry} differs from the repository's {name}")
        pom = wanted[0]
        if pom:
            problems.extend(f"{module}: {p}" for p in pom_problems(os.path.join(vdir, pom)))

    if problems:
        print("check-bundle: %d problem(s) in %s" % (len(problems), staging))
        for p in problems:
            print("  - " + p)
        return 1
    what = "signed and verified" if verify else ("signed (gpg not on PATH: signatures not verified)" if signed else "unsigned")
    print(f"check-bundle: {len(MODULES)} modules, {checked} archives with the licences and notices, {what}: OK")
    return 0


def pom_problems(path):
    out = []
    root = ET.parse(path).getroot()

    def text(tag):
        el = root.find(POM_NS + tag)
        return el.text.strip() if el is not None and el.text else ""

    for tag in ("name", "description", "url"):
        if not text(tag):
            out.append(f"POM has no <{tag}>")
    licences = root.findall(f"{POM_NS}licenses/{POM_NS}license/{POM_NS}name")
    names = sorted(l.text for l in licences if l.text)
    if names != ["Apache License, Version 2.0", "MIT License"]:
        out.append(f"POM licences are {names}, expected MIT and Apache-2.0")
    if not root.findall(f"{POM_NS}developers/{POM_NS}developer"):
        out.append("POM has no <developers>")
    scm = root.find(POM_NS + "scm")
    if scm is None or scm.find(POM_NS + "url") is None:
        out.append("POM has no <scm><url>")
    return out


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
