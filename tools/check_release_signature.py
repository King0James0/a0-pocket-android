"""Check that a release APK is signed with the maintainer's release key, and with nothing else.
  python tools/check_release_signature.py <apk> <the key's SHA-256 certificate fingerprint>
The fingerprint is public (it is inside every copy of the APK). Read it from the keystore once with
  keytool -list -v -keystore <keystore> -alias a0pocket
PASS only when apksigner verifies the APK, it has exactly one signer, that signer's SHA-256 is the one given,
and it is not the Android debug certificate. apksigner comes from the newest build-tools of the SDK named by
ANDROID_HOME, ANDROID_SDK_ROOT or sdk.dir in local.properties.
"""
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def sdk() -> str:
    for name in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        if os.environ.get(name):
            return os.environ[name]
    props = os.path.join(ROOT, "local.properties")
    if os.path.isfile(props):
        for line in open(props, encoding="utf-8"):
            if line.startswith("sdk.dir="):
                return line.split("=", 1)[1].strip().replace("\\:", ":").replace("\\\\", "\\")
    sys.exit("check_release_signature: no Android SDK (set ANDROID_HOME)")


def apksigner() -> list[str]:
    tools = os.path.join(sdk(), "build-tools")
    versions = sorted(os.listdir(tools), key=lambda v: [int(x) if x.isdigit() else 0 for x in re.split(r"[.-]", v)])
    exe = os.path.join(tools, versions[-1], "apksigner.bat" if os.name == "nt" else "apksigner")
    return ["cmd", "/c", exe] if os.name == "nt" else [exe]


def main() -> int:
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    apk, want = sys.argv[1], re.sub(r"[^0-9a-f]", "", sys.argv[2].lower())
    if len(want) != 64:
        sys.exit("check_release_signature: the fingerprint must be 64 hex digits (colons allowed)")
    run = subprocess.run(apksigner() + ["verify", "--print-certs", apk], capture_output=True, text=True)
    out = run.stdout + run.stderr
    signer = r"^(?:V[\d.]+ )?Signer(?: #\d+)?:? certificate "     # "Signer #1 ..." (older) or "V2 Signer: ..." (37.x)
    signers = sorted(set(re.findall(signer + r"SHA-256 digest: ([0-9a-f]+)$", out, re.M)))
    dns = sorted(set(re.findall(signer + r"DN: (.*)$", out, re.M)))
    problems = []
    if run.returncode != 0:
        problems.append(f"apksigner does not verify it (exit {run.returncode}): {out.strip().splitlines()[-1] if out.strip() else ''}")
    if len(signers) != 1:
        problems.append(f"{len(signers)} signers, want exactly 1")
    if any("CN=Android Debug" in dn for dn in dns):
        problems.append("it is signed with the Android DEBUG certificate")
    if signers and signers[0] != want:
        problems.append(f"signer SHA-256 {signers[0]} is not the release key {want}")
    for p in problems:
        print(f"FAIL {p}")
    if problems:
        return 1
    print(f"PASS {os.path.basename(apk)} is signed only by the release key ({dns[0] if dns else 'no DN'})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
