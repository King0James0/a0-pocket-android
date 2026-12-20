"""L2's soak: 1,000 starts of A0 Lite's own shell (terminal.Shell: pty.fork, then Android's sh through pocket.py's
spawn hook) while 8 threads keep the CPU busy. A start that shows no prompt in 20 s is a hang.

argv: the result file, the number of starts, A0 Lite's folder.
"""

import asyncio
import hashlib
import sys
import threading
import time
from pathlib import Path

result, count = Path(sys.argv[1]), int(sys.argv[2])
sys.path.insert(0, sys.argv[3])

from core import extensions  # noqa: E402

extensions.load([])
from extensions import terminal  # noqa: E402

busy = True


def load() -> None:
    while busy:
        hashlib.sha256(b"x" * 65536).digest()


for _ in range(8):
    threading.Thread(target=load, daemon=True).start()


async def main() -> tuple[int, int, int, float, str]:
    ok = hangs = fails = 0
    worst, first = 0.0, ""
    for i in range(count):
        began, shell = time.monotonic(), None
        try:
            shell = terminal.Shell()
            out = await asyncio.wait_for(terminal.call(shell, f"echo soak-{i}", "", False), 20)
            text = getattr(out, "text", str(out))
            if f"soak-{i}" in text:
                ok += 1
            else:
                fails += 1
                first = first or repr(text[:200])
        except TimeoutError:
            hangs += 1
        except Exception as e:
            fails += 1
            first = first or repr(e)
        finally:
            if shell:
                shell.close()
        worst = max(worst, time.monotonic() - began)
    return ok, hangs, fails, worst, first


began = time.monotonic()
ok, hangs, fails, worst, first = asyncio.run(main())
busy = False
line = (f"soak starts={count} ok={ok} hangs={hangs} fails={fails} worst={worst:.2f}s "
        f"total={time.monotonic() - began:.1f}s load_threads=8 shell={terminal.spawn('x')[0]} first_fail={first}")
print(line, flush=True)
result.write_text(line + "\n")
