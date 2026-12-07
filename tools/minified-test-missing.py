#!/usr/bin/env python3
"""What the instrumented test APK calls that neither it nor the minified app holds.

The test APK leaves out the libraries the app ships, and R8 removes from the minified app every class the app itself
does not use. A class only the tests call (a test's helper, androidx.tracing for the runner) is then missing at run
time: the runner crashes in onCreate and the connected run waits until CI's timeout. This lists those classes, and the
members missing from classes that are there, for android/proguard-minifiedtest-rules.pro.

    ./gradlew :android:assembleMinifiedTest :android:assembleMinifiedTestAndroidTest
    python tools/minified-test-missing.py        # exit 0: nothing missing; 1: the list to keep

Reads the APKs' dex with the newest build-tools' dexdump ($ANDROID_HOME, or the SDK in local.properties). Stdlib only.
"""
import os
import re
import subprocess
import sys
import tempfile
import zipfile
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
APP = ROOT / "android/build/outputs/apk/minifiedTest/android-minifiedTest.apk"
TEST = ROOT / "android/build/outputs/apk/androidTest/minifiedTest/android-minifiedTest-androidTest.apk"
FRAMEWORK = ("Ljava/", "Ljavax/", "Landroid/", "Ldalvik/", "Lorg/json/", "Lorg/xml/", "Lorg/w3c/", "Lsun/", "Llibcore/",
             "Lcom/android/", "Lorg/apache/http/", "[")


def sdk() -> Path:
    for key in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        if os.environ.get(key):
            return Path(os.environ[key])
    props = ROOT / "local.properties"
    if props.exists():
        for line in props.read_text(encoding="utf-8").splitlines():
            if line.startswith("sdk.dir="):
                return Path(line.split("=", 1)[1].replace("\\:", ":").replace("\\\\", "\\"))
    sys.exit("no Android SDK: set ANDROID_HOME")


def dexdump() -> Path:
    tools = sorted((sdk() / "build-tools").iterdir(), key=lambda p: [int(x) if x.isdigit() else x for x in re.split(r"[.-]", p.name)])
    for d in reversed(tools):
        for name in ("dexdump.exe", "dexdump"):
            if (d / name).exists():
                return d / name
    sys.exit("no dexdump in build-tools")


def dump(apk: Path) -> str:
    out = []
    with tempfile.TemporaryDirectory() as tmp, zipfile.ZipFile(apk) as z:
        for name in z.namelist():
            if re.fullmatch(r"classes\d*\.dex", name):
                path = z.extract(name, tmp)
                out.append(subprocess.run([str(dexdump()), "-d", path], capture_output=True, text=True, errors="replace").stdout)
    return "\n".join(out)


def parse(text: str):
    classes, supers, members = set(), {}, defaultdict(set)
    cls, name = None, None
    for line in text.splitlines():
        if m := re.match(r"\s+Class descriptor\s+:\s+'(\S+)'", line):
            cls = m.group(1)
            classes.add(cls)
        elif (m := re.match(r"\s+Superclass\s+:\s+'(\S+)'", line)) and cls:
            supers[cls] = m.group(1)
        elif m := re.match(r"\s+name\s+:\s+'(.+)'", line):
            name = m.group(1)
        elif (m := re.match(r"\s+type\s+:\s+'(.+)'", line)) and cls and name:
            members[cls].add(name + ":" + m.group(1))
            name = None
    return classes, supers, members


def main() -> int:
    for apk in (APP, TEST):
        if not apk.exists():
            sys.exit(f"{apk.relative_to(ROOT)} is not built: run the two assemble tasks first")
    test_text = dump(TEST)
    app, test = parse(dump(APP)), parse(test_text)
    classes = app[0] | test[0]
    supers = {**app[1], **test[1]}
    members = defaultdict(set)
    for part in (app[2], test[2]):
        for k, v in part.items():
            members[k] |= v

    def has(cls, member):
        for _ in range(30):
            if member in members.get(cls, ()) or cls not in classes:
                return True  # found, or inherited from the platform
            cls = supers.get(cls)
            if not cls:
                return False
        return False

    missing_classes, missing_members = set(), set()
    for line in test_text.splitlines():
        if not any(op in line for op in ("invoke-", "get", "put", "const-class", "new-instance", "check-cast", "instance-of")):
            continue
        for c in re.findall(r"L[A-Za-z0-9_/$]+;", line):
            if not c.startswith(FRAMEWORK) and c not in classes:
                missing_classes.add(c)
        for c, n, sig in re.findall(r"(L[^;\s]+;)\.([^:\s]+):(\S+)", line):
            if c in classes and not c.startswith(FRAMEWORK) and not has(c, f"{n}:{sig}"):
                missing_members.add(f"{c}.{n}:{sig}")

    for c in sorted(missing_classes):
        print("-keep class %s { *; }" % c[1:-1].replace("/", "."))
    for m in sorted(missing_members):
        print("# member missing:", m)
    if not missing_classes and not missing_members:
        print("nothing missing: every class and member the test APK calls is in one of the two APKs")
    return 1 if missing_classes or missing_members else 0


if __name__ == "__main__":
    sys.exit(main())
