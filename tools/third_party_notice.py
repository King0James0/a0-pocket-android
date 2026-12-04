"""Write THIRD_PARTY_NOTICES.md: every library inside the RELEASE APK and its licence, from Gradle.
  python tools/third_party_notice.py [--from <a saved exportLibrariesRelease output> --json <its aboutlibraries.json>]
It runs `gradlew :app:exportLibrariesRelease :app:prepareLibraryDefinitionsRelease` (the AboutLibraries plugin;
the About screen shows the same list from the same aboutlibraries.json).
It FAILS (exit 1) when the list is empty or a library has no licence. It WARNS for a licence whose text is not in
the app (empty `content` in aboutlibraries.json): the app then shows its name and link only. Add the text as a
file in config/licenses/ (its `hash` = the licence's key in aboutlibraries.json).
"""
import json
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def export() -> str:
    if "--from" in sys.argv:
        return open(sys.argv[sys.argv.index("--from") + 1], encoding="utf-8").read()
    gradlew = os.path.join(ROOT, "gradlew.bat" if os.name == "nt" else "gradlew")
    run = subprocess.run([gradlew, "--no-daemon", "-q", ":app:exportLibrariesRelease", ":app:prepareLibraryDefinitionsRelease"], cwd=ROOT,
                         capture_output=True, text=True)
    if run.returncode != 0:
        sys.exit(f"third_party_notice: exportLibrariesRelease failed:\n{run.stderr[-2000:]}")
    return run.stdout


def section(text: str, name: str) -> list[str]:
    m = re.search(rf"^{name}:\n(.*?)(?=^[A-Z ]+:$|\Z)", text, re.M | re.S)
    return [line for line in (m.group(1).splitlines() if m else []) if line.strip()]


def main() -> int:
    text = export()
    libs = [line.split(";") for line in section(text, "LIBRARIES")]
    no_licence = section(text, "ARTIFACTS WITHOUT LICENSE")
    json_path = sys.argv[sys.argv.index("--json") + 1] if "--json" in sys.argv else os.path.join(
        ROOT, "app", "build", "generated", "aboutLibraries", "release", "res", "raw", "aboutlibraries.json")
    licences = sorted(json.load(open(json_path, encoding="utf-8"))["licenses"].values(), key=lambda v: v["name"])
    no_text = [v["name"] for v in licences if not v.get("content")]
    version = re.search(r'versionName = "([^"]+)"', open(os.path.join(ROOT, "app", "build.gradle.kts"), encoding="utf-8").read())
    if not libs or any(len(row) != 3 for row in libs) or no_licence:
        print(f"FAIL libraries {len(libs)}, rows not 'name;artifact;licence' {sum(len(r) != 3 for r in libs)}, "
              f"without a licence: {no_licence}")
        return 1
    out = ["# Third-party notices", "",
           f"A0 Pocket {version.group(1) if version else ''} for Android includes the {len(libs)} libraries below in its "
           "release APK. The app's About screen lists the same libraries.", "",
           "Made by `python tools/third_party_notice.py` from the release build's dependencies.", "",
           "| Library | Artifact | Licence |", "|---|---|---|"]
    out += [f"| {n} | `{a}` | {lic} |" for n, a, lic in sorted(libs, key=lambda r: r[1])]
    out += ["", "## Licences", ""] + [f"- {v['name']}: {v.get('url', '')}" for v in licences]
    if no_text:
        out += ["", "## Licences shown by name only in the app", "",
                "The About screen names these licences and links to them, but does not show their text:", ""]
        out += [f"- {name}" for name in no_text]
    with open(os.path.join(ROOT, "THIRD_PARTY_NOTICES.md"), "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(out) + "\n")
    for name in no_text:
        print(f"WARN the app shows no text for the licence: {name}")
    print(f"PASS THIRD_PARTY_NOTICES.md: {len(libs)} libraries, {len(licences) - len(no_text)} licences with their text in the app, "
          f"{len(no_text)} by name only")
    return 0


if __name__ == "__main__":
    sys.exit(main())
