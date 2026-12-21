"""Check that R8 kept, under their own names, the classes and members that the APK's native libraries look up.
  python tools/check_native_names.py <apk> [<mapping.txt>]
Native code finds a Java class, field or method by its NAME (JNI), so a name R8 shrank away breaks it only at run
time, and only in a release build (the 0.3.0 terminal: "no field fgRed in CellRun", 2026-12-21). The classes are the
`org/...`-style paths inside each lib/*/*.so of the APK; the names are read from R8's map of the same build
(default app/build/outputs/mapping/release/mapping.txt), which lists every class of the app, a removed one as
"R8$$REMOVED$$CLASS". FAIL when such a class, or any of its members, was renamed or removed, or when no app class is
named at all; PASS names the classes it checked.
"""
import os
import re
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PLATFORM = ("java/", "javax/", "android/", "dalvik/", "kotlin/", "libcore/", "sun/")
CLASS = re.compile(rb"L?((?:[a-z][a-z0-9_]*/)+[A-Z][A-Za-z0-9_$]*)")
# "int fgRed -> a", "1:1:void <init>():25:25 -> <init>": optional line ranges around "type name(args)"
MEMBER = re.compile(r"^(?:\d+:\d+:)?\S+ (?P<name>[^\s(]+)(?:\([^)]*\))?(?::\d+)*(?: \S+)? -> (?P<new>\S+)$")


def named(apk: str) -> set[str]:
    out = set()
    with zipfile.ZipFile(apk) as z:
        for entry in z.namelist():
            if entry.startswith("lib/") and entry.endswith(".so"):
                for m in CLASS.finditer(z.read(entry)):
                    path = m.group(1).decode()
                    if not path.startswith(PLATFORM):
                        out.add(path.replace("/", "."))
    return out


def renamed(mapping: str, classes: set[str]) -> tuple[set[str], list[str]]:
    seen, problems, current = set(), [], None
    for line in open(mapping, encoding="utf-8"):
        if line.startswith("#"):
            continue
        if not line.startswith(" "):
            old, _, new = line.rstrip().rstrip(":").partition(" -> ")
            current = old if old in classes else None
            if current:
                seen.add(current)
                if new != old:
                    problems.append(f"{old} renamed to {new}")
            continue
        m = MEMBER.match(line.strip()) if current else None
        if m and "." not in m["name"] and m["name"] != m["new"]:     # a dotted name was inlined from another class
            problems.append(f"{current}.{m['name']} renamed to {m['new']}")
    return seen, problems


def main() -> int:
    if len(sys.argv) not in (2, 3):
        sys.exit(__doc__)
    apk = sys.argv[1]
    mapping = sys.argv[2] if len(sys.argv) == 3 else os.path.join(ROOT, "app/build/outputs/mapping/release/mapping.txt")
    if not os.path.isfile(mapping):
        sys.exit(f"check_native_names: no R8 map at {mapping} (build the release first)")
    classes = named(apk)
    seen, problems = renamed(mapping, classes)     # a path no app class has (a C source path, chance bytes) is skipped
    if not seen:
        problems.append(f"no app class is named in the native libraries of {os.path.basename(apk)} (a wrong APK or map?)")
    for p in problems:
        print(f"FAIL {p}")
    if problems:
        return 1
    print(f"PASS {len(seen)} app classes the native libraries name keep their names and members: {', '.join(sorted(seen))}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
