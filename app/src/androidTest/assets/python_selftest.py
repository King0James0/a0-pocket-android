"""L1's self-test: runs inside the app's own Python (PythonSelfTest). One line per check goes to the file named
by argv[1] and to logcat (python.stdout)."""
import sys
import urllib.request

lines = []


def say(line):
    print(line, flush=True)
    lines.append(line)


def fetch(url):
    with urllib.request.urlopen(url, timeout=30) as reply:
        return reply.status


say(f"version {sys.version_info[0]}.{sys.version_info[1]}.{sys.version_info[2]}")
# the last two live in folders whose names start with "_", which the APK packer drops by default
for name in ("ssl", "asyncio", "urllib.request", "pty", "termios", "compression.zstd", "zipfile._path"):
    try:
        __import__(name)
        say(f"import {name} PASS")
    except Exception as e:
        say(f"import {name} FAIL {type(e).__name__}: {e}")

# The default context: the certificates come only from SSL_CERT_FILE, which PythonRuntime sets.
try:
    say(f"https good PASS {fetch('https://www.python.org/')}")
except Exception as e:
    say(f"https good FAIL {type(e).__name__}: {e}")
for host in ("expired.badssl.com", "self-signed.badssl.com", "wrong.host.badssl.com"):
    try:
        say(f"https bad {host} FAIL accepted {fetch(f'https://{host}/')}")
    except Exception as e:
        import ssl
        reason = getattr(e, "reason", e)   # urllib wraps the ssl error; a network fault is not a refusal
        verdict = "PASS" if isinstance(reason, ssl.SSLCertVerificationError) else "FAIL"
        say(f"https bad {host} {verdict} refused {type(reason).__name__}")

with open(sys.argv[1], "w") as out:
    out.write("\n".join(lines) + "\n")
