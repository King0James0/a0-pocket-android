"""smoke_opsec_sweep — the planted control. The sweep must CATCH a planted value of each kind, in text,
in a file NAME, and inside binary files (raw bytes, UTF-16, a PNG text chunk compressed or not, a ZIP
member, a ZIP inside a ZIP); it must pass a clean folder (with a clean PNG and a clean JAR); it must
FAIL CLOSED (exit 2) with no terms file, an empty terms file, a missing terms file, an empty folder
and nothing staged; and --staged must catch a staged plant and a plant in the commit message.
A sweep that passes everything proves nothing.

Standalone: `python tools/smoke_opsec_sweep.py` (needs git on PATH; no Android tools)."""

import contextlib
import io
import os
import struct
import subprocess
import sys
import tempfile
import zipfile
import zlib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import opsec_sweep  # noqa: E402

# Every plant is built from pieces, so this file never holds a value the sweep flags.
TERM = "planted-" + "term-xyz"
TEXT_PLANTS = {
    "lan.txt": "server = 192.168." + "7.20",
    "tailnet_ip.txt": "addr 100.101." + "102.103",
    "tailnet_name.txt": "box.example-tail" + ".ts" + ".net",
    "winpath.txt": "copied from C" + ":\\Users\\someone\\x",
    "home.txt": "see /ho" + "me/someone/notes",
    "term.txt": "the host is " + TERM + " today",
    "port.kt": "const val DEFAULT_PORT = " + str(50000 + 80),
}
CLEAN = "localhost 127.0.0.1 and 0.0.0.0 and version 0.9.8.2 and https://example.com/a and /home/<user>/ and port 8080 are fine"


def png(chunks: list[tuple[bytes, bytes]]) -> bytes:
    def chunk(kind, body):
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body))
    ihdr = struct.pack(">IIBBBBB", 1, 1, 8, 0, 0, 0, 0)
    idat = zlib.compress(b"\x00\x00")
    return opsec_sweep.PNG_SIG + chunk(b"IHDR", ihdr) + b"".join(chunk(k, b) for k, b in chunks) + \
        chunk(b"IDAT", idat) + chunk(b"IEND", b"")


def zipped(members: dict) -> bytes:
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as z:
        for name, data in members.items():
            z.writestr(name, data)
    return buf.getvalue()


BIN_HEAD = b"\x00\xff\xfe\x01"          # not UTF-8, so the file is binary
BINARY_PLANTS = {
    "raw.bin": BIN_HEAD + ("user " + TERM).encode() + b"\x00\x9f",
    "wide.bin": BIN_HEAD + ("user " + TERM).encode("utf-16-le") + b"\x00\x9f",
    "text_chunk.png": png([(b"tEXt", b"Author\x00" + TERM.encode())]),
    "ztxt_chunk.png": png([(b"zTXt", b"Comment\x00\x00" + zlib.compress(TERM.encode()))]),
    "itxt_chunk.png": png([(b"iTXt", b"Comment\x00\x01\x00\x00\x00" + zlib.compress(TERM.encode()))]),
    "member.jar": zipped({"META-INF/x.properties": "host=" + TERM}),
    "nested.jar": zipped({"lib/inner.jar": zipped({"x.txt": "host=" + TERM})}),
    "member_name.jar": zipped({TERM + "/a.txt": "nothing here"}),
}


def run(argv, env_terms):
    saved = os.environ.get("A0POCKET_SWEEP_TERMS")
    if env_terms is None:
        os.environ.pop("A0POCKET_SWEEP_TERMS", None)
    else:
        os.environ["A0POCKET_SWEEP_TERMS"] = env_terms
    try:
        return opsec_sweep.main(argv)
    finally:
        if saved is None:
            os.environ.pop("A0POCKET_SWEEP_TERMS", None)
        else:
            os.environ["A0POCKET_SWEEP_TERMS"] = saved


def folder(tmp, name, files: dict) -> str:
    d = os.path.join(tmp, name)
    os.makedirs(d)
    for fname, data in files.items():
        with open(os.path.join(d, fname), "wb") as f:
            f.write(data if isinstance(data, bytes) else (data + "\n").encode())
    return d


def git(cwd, *args):
    subprocess.run(["git", "-C", cwd, *args], check=True, capture_output=True, timeout=60)


def main():
    fails = []
    with tempfile.TemporaryDirectory() as tmp:
        terms = os.path.join(tmp, "terms.txt")
        with open(terms, "w", encoding="utf-8") as f:
            f.write("# private\n" + TERM + "\n")
        empty_terms = os.path.join(tmp, "empty_terms.txt")
        with open(empty_terms, "w", encoding="utf-8") as f:
            f.write("# only a comment\n\n")

        for name, data in {**TEXT_PLANTS, **BINARY_PLANTS}.items():
            if run(["--dir", folder(tmp, "plant_" + name, {name: data})], terms) != 1:
                fails.append(f"planted value NOT caught: {name}")
        if run(["--dir", folder(tmp, "plant_filename", {f"shot-{TERM}.txt": "nothing"})], terms) != 1:
            fails.append("planted value in a FILE NAME not caught")

        clean = folder(tmp, "clean", {"ok.txt": CLEAN, "ok.png": png([(b"tEXt", b"Software\x00demo")]),
                                      "ok.jar": zipped({"META-INF/MANIFEST.MF": "Manifest-Version: 1.0"}),
                                      "ok.bin": BIN_HEAD + b"plain bytes"})
        if run(["--dir", clean], terms) != 0:
            fails.append("CONTROL: the clean folder (text, png, jar, bin) was flagged")

        if run(["--dir", clean], None) != 2:
            fails.append("no terms file did not fail closed (exit 2)")
        if run(["--dir", clean], empty_terms) != 2:
            fails.append("an empty terms file did not fail closed (exit 2)")
        if run(["--dir", clean], os.path.join(tmp, "missing.txt")) != 2:
            fails.append("a missing terms file did not fail closed (exit 2)")
        if run(["--dir", clean, "--generic-only"], None) != 0:
            fails.append("CONTROL: --generic-only with no terms file did not run")
        if run(["--dir", folder(tmp, "empty", {})], terms) != 2:
            fails.append("an empty folder did not fail closed (exit 2)")
        broken = folder(tmp, "broken_zip", {"bad.jar": b"PK\x03\x04" + b"\x00" * 40})
        rc = run(["--dir", broken], terms)
        if rc not in (0, 2):
            fails.append(f"a broken ZIP gave exit {rc}, not 0 (raw bytes scanned) or 2 (cannot run)")

        repo = os.path.join(tmp, "repo")
        os.makedirs(repo)
        git(repo, "init", "-q")
        git(repo, "config", "user.name", "Example")
        git(repo, "config", "user.email", "example@users.noreply.github.com")
        saved_root = opsec_sweep.ROOT
        opsec_sweep.ROOT = repo
        try:
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                rc = run(["--staged"], terms)
            if rc != 2 or "nothing is staged" not in out.getvalue():   # exit 2 for ANOTHER reason is a vacuous pass
                fails.append(f"--staged with nothing staged did not fail closed for that reason: {out.getvalue().strip()[:120]}")
            with open(os.path.join(repo, "a.txt"), "w", encoding="utf-8") as f:
                f.write(CLEAN + "\n")
            git(repo, "add", "a.txt")
            if run(["--staged"], terms) != 0:
                fails.append("CONTROL: --staged flagged a clean staged file")
            msg = os.path.join(tmp, "msg.txt")
            with open(msg, "w", encoding="utf-8") as f:
                f.write("Stage 6: copy the app (" + TERM + ")\n")
            if run(["--staged", "--message", msg], terms) != 1:
                fails.append("--staged did not catch a plant in the commit MESSAGE")
            with open(os.path.join(repo, "b.png"), "wb") as f:
                f.write(BINARY_PLANTS["ztxt_chunk.png"])
            git(repo, "add", "b.png")
            if run(["--staged"], terms) != 1:
                fails.append("--staged did not catch a plant in a staged binary")
            if run([], terms) != 1:
                fails.append("the default mode (tracked + untracked) did not catch the staged binary")
        finally:
            opsec_sweep.ROOT = saved_root
    if fails:
        print("smoke_opsec_sweep: FAIL")
        for f in fails:
            print("  -", f)
        return 1
    n = len(TEXT_PLANTS) + len(BINARY_PLANTS) + 1
    print(f"smoke_opsec_sweep: PASS ({n} planted values caught, the clean folder passed, 5 fail-closed cases exit 2, "
          "--staged caught a staged binary and a message)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
