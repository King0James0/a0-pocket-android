"""The per-commit suite of the app repo:

  python tools/run_all.py

1. The JVM unit tests: `gradlew --no-daemon testDebugUnitTest --rerun` (`--rerun` so an up-to-date task cannot
   hand back an old result; `--no-daemon` so no Gradle daemon is left running). FAILS CLOSED when the test
   reports name 0 tests: a suite that ran nothing proves nothing.
2. The tests of the web page reader and of the sentences for a model's faults (tools/test_web.py, tools/test_faults.py).
3. The sweep's planted control (tools/smoke_opsec_sweep.py).
4. The opsec sweep over the tracked and untracked-not-ignored files (tools/opsec_sweep.py; it needs
   A0POCKET_SWEEP_TERMS, or exits 2).
Needs a JDK and the Android SDK (local.properties `sdk.dir`, git-ignored). No emulator.
Exit 0 only when every part passes."""

import glob
import os
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TOOLS = os.path.join(ROOT, "tools")
RESULTS = os.path.join(ROOT, "app", "build", "test-results", "testDebugUnitTest")


def unit_tests() -> tuple[bool, str]:
    gradlew = os.path.join(ROOT, "gradlew.bat" if os.name == "nt" else "gradlew")
    shutil.rmtree(RESULTS, ignore_errors=True)
    rc = subprocess.run([gradlew, "--no-daemon", "testDebugUnitTest", "--rerun", "--console=plain"], cwd=ROOT, timeout=1800).returncode
    tests = failures = 0
    for f in glob.glob(os.path.join(RESULTS, "TEST-*.xml")):
        suite = ET.parse(f).getroot()
        tests += int(suite.get("tests", 0))
        failures += int(suite.get("failures", 0)) + int(suite.get("errors", 0))
    if rc != 0:
        return False, f"gradle exit {rc} ({tests} tests, {failures} failed)"
    if tests == 0:
        return False, "0 unit tests ran (fail closed: add a test)"
    return failures == 0, f"{tests} tests, {failures} failed"


def main():
    parts = []
    ok, detail = unit_tests()
    parts.append(("unit tests", ok, detail))
    for script in ("test_web.py", "test_faults.py", "smoke_opsec_sweep.py", "opsec_sweep.py"):
        rc = subprocess.run([sys.executable, os.path.join(TOOLS, script)], cwd=ROOT, timeout=600).returncode
        parts.append((script, rc == 0, f"exit {rc}"))
    failed = [p for p in parts if not p[1]]
    for name, good, detail in parts:
        print(f"run_all: {'PASS' if good else 'FAIL'} {name} ({detail})")
    print(f"run_all: {'FAIL' if failed else 'PASS'} {len(parts) - len(failed)}/{len(parts)}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
