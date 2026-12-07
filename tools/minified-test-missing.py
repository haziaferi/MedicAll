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
    classes, supers, members, statics = set(), defaultdict(list), defaultdict(set), set()
    cls, name, in_interfaces, last = None, None, False, None
    for line in text.splitlines():
        if (m := re.match(r"\s+access\s+:\s+0x\w+ \(([^)]*)\)", line)) and last:
            if "STATIC" in m.group(1).split():
                statics.add(last)  # R8 may make a kept-by-name method static (run 47836221160: BiometricGate)
            last = None
            continue
        if m := re.match(r"\s+Class descriptor\s+:\s+'(\S+)'", line):
            cls = m.group(1)
            classes.add(cls)
            in_interfaces = False
        elif (m := re.match(r"\s+Superclass\s+:\s+'(\S+)'", line)) and cls:
            supers[cls].append(m.group(1))
        elif re.match(r"\s+Interfaces\s+-", line):
            in_interfaces = True
        elif in_interfaces and (m := re.match(r"\s+#\d+\s+:\s+'(\S+)'", line)) and cls:
            supers[cls].append(m.group(1))  # a method may be declared on an interface it extends or implements
        elif re.match(r"\s+(Static|Instance) fields", line):
            in_interfaces = False
        elif m := re.match(r"\s+name\s+:\s+'(.+)'", line):
            name = m.group(1)
        elif (m := re.match(r"\s+type\s+:\s+'(.+)'", line)) and cls and name:
            members[cls].add(name + ":" + m.group(1))
            last = (cls, name + ":" + m.group(1))
            name = None
    return classes, supers, members, statics


def main() -> int:
    for apk in (APP, TEST):
        if not apk.exists():
            sys.exit(f"{apk.relative_to(ROOT)} is not built: run the two assemble tasks first")
    test_text = dump(TEST)
    app, test = parse(dump(APP)), parse(test_text)
    classes = app[0] | test[0]
    supers = defaultdict(list)
    members = defaultdict(set)
    statics = app[3] | {s for s in test[3] if s[0] not in app[0]}
    for part in (app, test):
        for k, v in part[1].items():
            if part is test and k in app[0]:
                continue  # a class in both APKs: the app's wins at run time (run 47836221160: kotlin.Pair)
            supers[k] += v
        for k, v in part[2].items():
            if part is test and k in app[0]:
                continue
            members[k] |= v

    def has(cls, member, static=None):
        """[member] is on [cls] or what it inherits; with [static] given, as a static or an instance member."""
        def found(c):
            return member in members.get(c, ()) and (static is None or ((c, member) in statics) == static)
        # A constructor is never inherited: it must be on the class itself (run 47828022284: Kotlin's Lambda lost its
        # <init>(int), which the runner's lambdas call).
        if member.startswith("<init>:"):
            return member in members.get(cls, ())
        seen, todo = set(), [cls]
        while todo:
            c = todo.pop()
            if c in seen:
                continue
            seen.add(c)
            if found(c):
                return True
            if c == "Ljava/lang/Object;":
                if member.split(":")[0] in OBJECT_METHODS:
                    return True
                continue
            if c not in classes:
                # A platform type: its own API decides (run 47836221160: kotlin.Pair lost getSecond, and only
                # implements Serializable, which has none).
                api = platform(c)
                if api is None:
                    return True  # not in the platform jar either: not ours to judge
                names, more = api
                if member.split(":")[0] in names:
                    return True
                todo += more
                continue
            todo += supers.get(c, [])
        return False

    original = mapping()

    def java(desc: str) -> str:
        """A dex type descriptor as ProGuard writes it, obfuscated names mapped back."""
        dims = len(desc) - len(desc.lstrip("["))
        d = desc[dims:]
        base = PRIMITIVES.get(d) or original.get(d, d[1:-1].replace("/", "."))
        return base + "[]" * dims

    renamed = member_names()

    def member_rule(desc: str, name: str, sig: str) -> tuple[str, str]:
        """The class that declares [name] as the test APK calls it on [desc], and the member as the source names it: R8's
        name for a renamed member is looked up on the class and then on its supertypes, where it may be declared
        (run 47828022284: Room's Transactor calls PooledConnection.usePrepared, renamed d)."""
        params = None
        if sig.startswith("("):
            args, ret = re.fullmatch(r"\((.*)\)(.+)", sig).groups()
            params = ",".join(java(a) for a in re.findall(r"\[*(?:L[^;]+;|[VZBCSIJFD])", args))
        owner, source_name = java(desc), name
        if name != "<init>":
            seen, todo = set(), [desc]
            while todo:
                d = todo.pop(0)
                if d in seen:
                    continue
                seen.add(d)
                if (java(d), name, params) in renamed:
                    owner, source_name = java(d), renamed[(java(d), name, params)]
                    break
                todo += supers.get(d, [])
        if params is None:
            return owner, f"{java(sig)} {source_name};"
        if name == "<init>":
            return owner, f"<init>({params});"
        return owner, f"{java(ret)} {source_name}({params});"

    # Per class (by its original name): the members the test APK calls that are not in the app.
    needed = defaultdict(set)
    for line in test_text.splitlines():
        if not any(op in line for op in ("invoke-", "get", "put", "const-class", "new-instance", "check-cast", "instance-of")):
            continue
        for c in re.findall(r"L[A-Za-z0-9_/$]+;", line):
            if not c.startswith(FRAMEWORK) and c not in classes:
                needed[java(c)]  # the class itself
        # How the test reaches it: a static call or field, or an instance one (a constructor is neither here).
        kind = re.search(r"\b(invoke-static|invoke-virtual|invoke-interface|invoke-super|sget|sput|iget|iput)", line)
        static = None if not kind else kind.group(1) in ("invoke-static", "sget", "sput")
        for c, n, sig in re.findall(r"(L[^;\s]+;)\.([^:\s]+):(\S+)", line):
            if c.startswith(FRAMEWORK) or (c in test[0] and c not in app[0]):
                continue  # the platform's, or a class only the test APK has: it resolves there
            if c not in classes or not has(c, f"{n}:{sig}", None if n == "<init>" else static):
                owner, rule = member_rule(c, n, sig)
                needed[owner].add(rule)

    # A test class that overrides an app or library method (a coroutine lambda's create, a fake's copy) must match it
    # exactly: run 47833675860 failed where R8 had swapped create's parameters, made Io.copy final, or made a method
    # static. Every such method the test's override no longer matches is kept as written.
    overridable = methods_by_class()
    named = defaultdict(set)  # kept under their source names: members a test overrides that R8 had removed
    for t in test[0] - app[0]:
        for m in test[2].get(t, ()):
            n, sig = m.split(":", 1)
            if not sig.startswith("(") or n in ("<init>", "<clinit>"):
                continue
            arity = len(re.findall(r"\[*(?:L[^;]+;|[VZBCSIJFD])", sig[1:sig.index(")")]))
            seen, todo = set(), list(supers.get(t, []))
            while todo:
                s = todo.pop()
                if s in seen or s.startswith(FRAMEWORK) or s not in app[0]:
                    continue
                seen.add(s)
                if f"{n}:{sig}" not in members.get(s, ()):
                    candidates = [(r, nm, ps) for r, nm, ps in overridable.get(java(s), {}).get(n, ())
                                  if len([p for p in ps.split(",") if p]) == arity]
                    for ret, name, params in candidates:
                        needed[java(s)].add(f"{ret} {name}({params});")
                    if not candidates and declared_in_source(java(s), n):
                        # Removed from the app, so not in the mapping either: an empty hook the test overrides
                        # (run 47836221160: SafBackupTarget.Io's landed and moved, which the crash tests count on).
                        # The test's override keeps this name (the mapping had none to give it), so the name is kept too.
                        _, rule = member_rule(s, n, sig)
                        named[java(s)].add(rule)
                todo += supers.get(s, [])

    # allowobfuscation only: R8 still renames these members and optimises everything else as in the release, but keeps
    # each member's shape (its parameters, static or virtual, open or final), which the test APK is built against.
    for c in sorted(needed):
        body = " ".join(sorted(needed[c]))
        print(f"-keep,allowobfuscation class {c}" + (f" {{ {body} }}" if body else ""))
    for c in sorted(named):
        print(f"-keep class {c} {{ {' '.join(sorted(named[c]))} }}")
    if not needed and not named:
        print("nothing missing: every class and member the test APK calls is in one of the two APKs")
    return 1 if needed or named else 0


SOURCES = [ROOT / d for d in ("android/src/main", "data/src", "core/src", "ui/src")]
_SOURCE_TEXT: list = []


def declared_in_source(cls: str, method: str) -> bool:
    """Our class [cls] (by its original name) declares [method] in a main source file: a file that declares the class
    by its simple name and a `fun` of that name. Library classes are never ours."""
    if not cls.startswith("com.hazia."):
        return False
    if not _SOURCE_TEXT:
        for root in SOURCES:
            for path in root.rglob("*.kt"):
                if "Test" not in path.parts[-2] and "test" not in str(path.relative_to(ROOT)).lower().split("/")[2:3]:
                    _SOURCE_TEXT.append(path.read_text(encoding="utf-8", errors="replace"))
    simple = cls.rsplit(".", 1)[-1].rsplit("$", 1)[-1]
    fun = re.compile(r"\bfun\s+(?:<[^>]*>\s*)?" + re.escape(method) + r"\s*\(")
    return any(re.search(r"\b(class|interface|object)\s+" + re.escape(simple) + r"\b", t) and fun.search(t)
               for t in _SOURCE_TEXT)


_PLATFORM: dict = {}


def platform(desc: str):
    """A platform type's public and protected member names and its supertypes, from the compile SDK's android.jar
    (javap), or None when the jar has no such type."""
    if desc in _PLATFORM:
        return _PLATFORM[desc]
    jars = sorted((sdk() / "platforms").glob("android-*/android.jar"))
    result = None
    if jars:
        name = desc[1:-1].replace("/", ".")
        out = subprocess.run(["javap", "-protected", "-cp", str(jars[-1]), name], capture_output=True, text=True)
        if out.returncode == 0:
            text = re.sub(r"<[^<>]*>", "", re.sub(r"<[^<>]*>", "", out.stdout))  # generics, two levels deep
            head = next((l for l in text.splitlines() if re.search(r"\b(class|interface)\b", l)), "")
            supers = re.findall(r"[\w.$]+", " ".join(re.findall(r"(?:extends|implements)\s+([\w.$, ]+)", head)))
            names = set(re.findall(r"\s([A-Za-z_$][\w$]*)\(", text)) | set(re.findall(r"\s([A-Za-z_$][\w$]*);\s*$", text, re.M))
            result = (names, ["L" + s.replace(".", "/") + ";" for s in supers])
    _PLATFORM[desc] = result
    return result


OBJECT_METHODS = {"equals", "hashCode", "toString", "getClass", "notify", "notifyAll", "wait", "clone", "finalize"}

PRIMITIVES = {"V": "void", "Z": "boolean", "B": "byte", "C": "char", "S": "short", "I": "int", "J": "long", "F": "float", "D": "double"}


MAPPING = ROOT / "android/build/outputs/mapping/minifiedTest/mapping.txt"


def mapping() -> dict:
    """The minified app's class names, obfuscated descriptor to original name (R8's mapping.txt)."""
    names = {}
    if MAPPING.exists():
        for line in MAPPING.read_text(encoding="utf-8", errors="replace").splitlines():
            if m := re.match(r"^(\S+) -> (\S+):$", line):
                names["L" + m.group(2).replace(".", "/") + ";"] = m.group(1)
    return names


def member_names() -> dict:
    """R8's member renames: (original class, obfuscated name, original parameter list or None for a field) to the
    original name. A keep rule names members as the source does."""
    names, cls = {}, None
    if MAPPING.exists():
        for line in MAPPING.read_text(encoding="utf-8", errors="replace").splitlines():
            if m := re.match(r"^(\S+) -> (\S+):$", line):
                cls = m.group(1)
            elif cls and (m := re.match(r"^\s+(?:\d+:\d+:)?\S+ ([^\s(.]+)\(([^)]*)\)(?::\d+(?::\d+)?)? -> (\S+)$", line)):
                names[(cls, m.group(3), m.group(2))] = m.group(1)  # a dotted name is a frame inlined from elsewhere
            elif cls and (m := re.match(r"^\s+\S+ ([^\s(.]+) -> (\S+)$", line)):
                names[(cls, m.group(2), None)] = m.group(1)
    return names


def methods_by_class() -> dict:
    """R8's methods per original class: obfuscated name to [(return type, original name, original parameters)]."""
    out, cls = defaultdict(lambda: defaultdict(set)), None
    if MAPPING.exists():
        for line in MAPPING.read_text(encoding="utf-8", errors="replace").splitlines():
            if m := re.match(r"^(\S+) -> (\S+):$", line):
                cls = m.group(1)
            elif cls and (m := re.match(r"^\s+(?:\d+:\d+:)?(\S+) ([^\s(.]+)\(([^)]*)\)(?::\d+(?::\d+)?)? -> (\S+)$", line)):
                out[cls][m.group(4)].add((m.group(1), m.group(2), m.group(3)))
    return out


if __name__ == "__main__":
    sys.exit(main())
