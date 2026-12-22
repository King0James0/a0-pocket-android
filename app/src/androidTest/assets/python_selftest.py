"""L1's self-test: runs inside the app's own Python (PythonSelfTest). One line per check goes to the file named
by argv[1] and to logcat (python.stdout). argv[2]: the folder of this run's throwaway certificates."""
import sys
import urllib.request

lines = []


def say(line):
    print(line, flush=True)
    lines.append(line)


def fetch(url, context=None):
    with urllib.request.urlopen(url, timeout=30, context=context) as reply:
        return reply.status


say(f"version {sys.version_info[0]}.{sys.version_info[1]}.{sys.version_info[2]}")
# the last two live in folders whose names start with "_", which the APK packer drops by default
for name in ("ssl", "asyncio", "urllib.request", "pty", "termios", "compression.zstd", "zipfile._path"):
    try:
        __import__(name)
        say(f"import {name} PASS")
    except Exception as e:
        say(f"import {name} FAIL {type(e).__name__}: {e}")

import http.server  # noqa: E402  after the import checks, which name a missing module
import ssl  # noqa: E402
import threading  # noqa: E402

# The default context: the certificates come only from SSL_CERT_FILE, which PythonRuntime sets.
try:
    say(f"https good PASS {fetch('https://www.python.org/')}")
except Exception as e:
    say(f"https good FAIL {type(e).__name__}: {e}")


class Hello(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(200)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def log_message(self, *args):
        pass


class Quiet(http.server.HTTPServer):
    def handle_error(self, request, client_address):  # a client that refuses the certificate cuts the handshake
        pass


def local(certificate):
    """Ask a TLS server on this phone that shows `certificate`, trusting this run's own authority."""
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(f"{sys.argv[2]}/{certificate}.pem")
    server = Quiet(("127.0.0.1", 0), Hello)
    server.socket = context.wrap_socket(server.socket, server_side=True, do_handshake_on_connect=False)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    trusting = ssl.create_default_context()
    trusting.load_verify_locations(f"{sys.argv[2]}/ca.pem")
    try:
        return fetch(f"https://127.0.0.1:{server.server_port}/", trusting)
    finally:
        server.shutdown()
        server.server_close()


try:
    say(f"https local good PASS {local('good')}")
except Exception as e:
    say(f"https local good FAIL {type(e).__name__}: {e}")
for name in ("expired", "self-signed", "wrong-host"):
    try:
        say(f"https bad {name} FAIL accepted {local(name)}")
    except Exception as e:
        reason = getattr(e, "reason", e)   # urllib wraps the ssl error; a cut line is not a refusal
        refused = isinstance(reason, ssl.SSLCertVerificationError)
        say(f"https bad {name} {'PASS' if refused else 'FAIL'} refused {type(reason).__name__} {getattr(reason, 'verify_code', '')}")

with open(sys.argv[1], "w") as out:
    out.write("\n".join(lines) + "\n")
