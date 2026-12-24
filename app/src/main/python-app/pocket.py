"""A0 Pocket's bridge: the ONE file between A0 Lite and the Android app (the files beside it add ways to talk to a model,
and browse.py the web tools). A0 Lite's own files stay as released.

The app copies it to A0 Lite's personal config root (`config/.a0lite/extensions/`), so A0 Lite loads it as an
extension. It keeps A0 Lite's session folder in the app's own folder (an app has no /tmp), gives the terminal tool
Android's shell without any variable that holds a key, reads the user's messages from the app instead of a terminal,
and answers the app's `{"type": "pocket"}` messages on A0 Lite's own session socket with the events of each turn.
Before any tool runs, the app's command mode decides: ask the user, run nothing, or run. No request goes to a model
address that is not https.
"""

import asyncio
import base64
import contextvars
import http.client
import importlib
import itertools
import json
import os
import re
import ssl
import urllib.parse
import urllib.request
from pathlib import Path

from core import kernel, paths, ui
from core.extensions import Call, after, before, wrap
from extensions import agent, chat, faults, llm, paste, short, tools, web
from extensions.tools import Result

SECRET = ("KEY", "TOKEN", "SECRET")  # a variable whose name holds one of these never reaches the shell
MODES = ("ask", "plan", "free")  # the app's Restricted, Plan only, Unrestricted
CHATGPT = "CHATGPT_API_KEY"  # the provider `chatgpt` reads its key here: the app's LiteModel.Kind.CHATGPT.variable
DENIED = "The user said no to this command. It did not run. Do not run it again unless the user asks for it."
UNPAID = "The user said no to this picture. It was not made. Do not ask again unless the user wants it."
PLANNED = "Plan only is on: this command did not run, and no command will. Say what you would run and why."
HTTP = ("This address starts with http://. A0 Pocket needs https://. "  # the app's LiteModel.HTTP_REFUSED, word for word
        "Put your model server behind HTTPS: Tailscale's HTTPS, or a reverse proxy that has a certificate.")
REFUSED = "The model refused the images of this conversation"  # A0 Lite's plugins/a0lite/image/extensions/refused.py
LOCAL = re.compile(r"http://127\.0\.0\.1(:\d+)?(/|$)")  # X1: the one http address, as the app's LiteModel.LOCAL_HTTP
CERT = base64.b64decode(os.environ.get("A0POCKET_CERT", ""))  # the one certificate the user trusts at 127.0.0.1
CHANGED = "The certificate changed since you trusted it. Trust the new one only if you changed your model app."
UNSET_MODEL = "No model is set. Open Settings, then \"Model for A0 Lite\", and choose one."

HOOKS: list[str] = []  # every A0 Lite function this file hooks; `missing()` checks each against the pinned release
listener = None  # how to answer the app's open connection
watcher = None  # how to answer the app's service in this process (A0LiteService), which only follows the turns
mode = "ask"  # until the app says another
asks: dict[int, tuple[dict, asyncio.Future]] = {}  # what waits for the user's answer, as the app is told
work: dict[int, asyncio.Future] = {}  # W0: what the app's service does for a tool
FREE = {}  # tool -> whether a call with these arguments runs without a question in "ask" (browse.py adds its own)
PAID = {}  # tool -> the company that bills each call: a question in every mode (pictures.py)
helping: contextvars.ContextVar[list | None] = contextvars.ContextVar("helping", default=None)  # set in a helper's task (helper.py)
numbers = itertools.count(1)


def on(kind, target: str):
    HOOKS.append(target)
    return kind(target)


def missing() -> list[str]:
    """The hooked names this A0 Lite does not have as extensible functions: a hook on one of them would never run."""
    gone = []
    for target in HOOKS:
        module, _, name = target.rpartition(".")
        try:
            func = getattr(importlib.import_module(module), name)
        except (ImportError, AttributeError):
            func = None
        if not hasattr(func, "__wrapped__"):
            gone.append(target)
    return gone


def emit(event: str, **data) -> None:
    for reply in (listener, watcher):
        if reply:
            reply({"event": event, **data})


async def android(kind: str, seconds: float, **data) -> dict:
    """W0: Android does what Python cannot (LiteWork.kt) and answers with `text`, or with the sentence why not. Stop and
    the time limit end it there too."""
    for _ in range(50):  # the service looks for this session five times a second: the first tool call can be ahead of it
        if watcher:
            break
        await asyncio.sleep(0.1)
    else:
        raise web.Refused("Android is not ready yet. Try again.")
    n = next(numbers)
    work[n] = future = asyncio.get_running_loop().create_future()
    watcher({"event": "work", "id": n, "kind": kind, **data})
    try:
        done = await asyncio.wait_for(future, seconds)
    except TimeoutError:
        raise web.Refused("This took too long.") from None
    finally:
        del work[n]
        if future.cancelled():
            watcher({"event": "unwork", "id": n})
    if "error" in done:
        raise web.Refused(done["error"])
    file = Path(done.pop("file"))  # a page may be larger than one message of the session socket
    done["text"] = file.read_text(encoding="utf-8")
    file.unlink()
    return done


def pending() -> list[dict]:
    return [ask for ask, _ in asks.values()]


@on(before, "extensions.session.folder")
def folder(call: Call) -> None:
    """The session socket is in the app's own folder: A0 Lite's is in /tmp, which an app may not use."""
    call.result = paths.HOME / "run"
    call.result.mkdir(mode=0o700, exist_ok=True)


@on(before, "extensions.progress.begin")
@on(before, "extensions.input.echo")
@on(before, "core.kernel.answered")  # a turn runs while the app's next message or Stop arrives
def quiet(call: Call) -> None:
    call.result = None


@on(before, "core.ui.read")
async def read(call: Call) -> None:
    """There is no terminal: the session waits here for good, and the app's messages come in on the socket."""
    call.result = await asyncio.Future()


@on(before, "extensions.session.receive")
async def receive(call: Call) -> None:
    global listener, watcher, mode
    message, reply = call.args
    if message.get("type") != "pocket":
        return
    call.result = None
    action = message.get("action")
    if message.get("mode") in MODES:
        mode = message["mode"]
    if action == "listen":  # the app's one connection: the newest one gets the events
        listener = reply
        reply({"event": "hello", "chat": chat.meta.get("id", ""), "missing": missing(), "running": kernel.busy(),
               "asks": pending(), "phone": WINDOW > 0})
        if "A0POCKET_PHONE_MODEL" in os.environ and not kernel.busy():
            chat.start(warm())
    elif action == "watch":
        watcher = reply
        reply({"event": "busy", "running": kernel.busy(), "stopped": False})
    elif action == "worked":
        future = work.get(message.get("id"))
        if future and not future.done():
            future.set_result(message)
    elif action == "answer":
        _, future = asks.get(message.get("id"), ({}, None))
        if future and not future.done():
            future.set_result(message.get("allow") is True)
    elif action in ("send", "now"):
        if action == "now" and kernel.busy():  # R-B: it stops the running turn; what that turn did stays in the chat
            kernel.turn.cancel()
        await agent.ready()  # a picture attached while a turn runs would join that turn
        show(message)
        await answer(str(message.get("text", "")))
    elif action == "stop" and kernel.busy():
        kernel.turn.cancel()
    elif action == "token" and message.get("token"):  # L6: the app renewed the ChatGPT access token (an hour each)
        os.environ[CHATGPT] = str(message["token"])  # its name holds KEY: never in the shell (android_shell)


def show(message: dict) -> None:
    """M2, M4, M5: the user's pictures go to the model as A0 Lite's own `image` command sends one, and so do a video and
    a recording for Gemini, whose plugin passes each part's type on. `data` is the file to read: the user's own, or the
    app's copy, which is then no longer needed (LiteMedia)."""
    for part in message.get("parts", []):
        path, data = Path(part["path"]), Path(part["data"])
        agent.attach({"type": "text", "text": f"Image {path}:"})
        agent.attach(paste.picture(part["type"], data.read_bytes()))
        if data != path:
            data.unlink()


async def answer(text: str) -> None:
    """Always a message to the agent: a text that starts with "/" is not an A0 Lite command here."""
    try:
        await (await kernel.answer(text))
    except asyncio.CancelledError:
        pass
    except Exception as e:
        ui.fail(e)


WINDOW = int(os.environ.get("A0POCKET_PHONE_MODEL", 0))  # tokens the phone model holds (PhoneModel.CONTEXT); 0 = another model
REPLY = 1500  # of them for the reply
OVER = re.compile(r"exceed.*?\"n_prompt_tokens\":\s*(\d+)", re.DOTALL)  # llama.cpp's refusal, with what it counted
TOO_LONG = "This is too long for the model on this phone. Start a new chat, or use another model."
per_token = 2.6  # characters; each answer of the engine corrects it


def fitting(messages: list[dict], offered: list[dict] | None) -> list[dict]:
    room = (WINDOW - REPLY) * per_token - (len(json.dumps(offered)) if offered else 0)
    return short.cut(messages, int(room))


@on(wrap, "extensions.llm.complete")
async def fitted(call: Call, proceed) -> dict:
    """The phone model gets what it can hold, counted by the engine itself; the chat stays whole. A0 Lite's own way, a
    summary that the same model writes, fails there: it sends that model the whole chat (James's phone, 2026-12-22)."""
    global per_token
    if not WINDOW:
        return await proceed()
    messages, *rest = call.args
    offered = rest[1] if len(rest) > 1 else call.kwargs.get("tools")
    for left in (3, 2, 1, 0):
        sent = fitting(messages, offered)
        size = short.length(sent) + (len(json.dumps(offered)) if offered else 0)
        call.args = (sent, *rest)
        try:
            reply = await proceed()
        except RuntimeError as e:
            if not (over := OVER.search(str(e))):
                raise
            if not left:
                raise RuntimeError(TOO_LONG) from None
            per_token = min(per_token * 0.85, size / int(over[1]) * 0.95)
            continue
        if counted := llm.usage.get("prompt_tokens"):
            per_token = min(4.0, max(1.0, size / counted * 0.95))
        return reply


async def warm() -> None:
    """X2: the phone model reads the instructions and the chat while the user still types; the engine keeps what it read,
    so the first reply starts sooner. Nothing of it goes into the chat."""
    provider, model = llm.current()
    known = agent.messages or [{"role": "system", "content": agent.system_prompt()}]
    known = fitting([*known, {"role": "user", "content": "hello"}], tools.schemas())
    body = {"model": model, "messages": llm.plain(known), "tools": tools.schemas(), "max_tokens": 1}
    try:
        (await asyncio.to_thread(llm.fetch, provider, "/chat/completions", body)).close()
    except (OSError, RuntimeError):  # the user's own message meets the same fault and says so
        pass


@on(before, "core.ui.write")
def wrote(call: Call) -> None:
    """M3: A0 Lite tells its terminal that the model refused the pictures; the app has its own sentence for it."""
    if call.args and str(call.args[0]).startswith(REFUSED):
        emit("blind")


@on(before, "extensions.agent.turn")
def began(call: Call) -> None:
    emit("busy", running=True)


@on(before, "extensions.tools.invoke")
async def gate(call: Call) -> None:
    """Every tool runs through `invoke`: in "ask" it waits for the user's Allow or Deny, in "plan" it never runs. Q1 = A:
    a page that the user or a search named needs no answer (FREE); what costs money (PAID) needs one also in "free"."""
    tool, arguments = call.args
    bill = PAID.get(tool.name)
    if mode == "free" and not bill:
        return
    if mode == "plan":
        call.result = Result(PLANNED, False)
        return
    if tool.name in FREE and FREE[tool.name](arguments):
        return
    words = arguments.get("prompt") if bill else arguments.get("command") or arguments.get("input")
    n = next(numbers)
    ask = {"id": n, "command": str(words or f"{tool.name} {arguments.get('url') or arguments}"), "bill": bill or "",
           "helper": helping.get() is not None}
    asks[n] = (ask, future := asyncio.get_running_loop().create_future())
    emit("ask", **ask)
    try:
        allowed = await future
    finally:  # also when Stop ends the turn while it waits
        asks.pop(n, None)
        emit("asked", id=n)
    if not allowed:
        call.result = Result(UNPAID if bill else DENIED, False)


@on(after, "extensions.agent.turn")
def ended(call: Call) -> None:
    stopped = isinstance(call.exception, asyncio.CancelledError)
    emit("busy", running=False, stopped=stopped, failed=bool(call.exception) and not stopped)


@on(after, "extensions.agent.state")
def state(call: Call) -> None:
    emit("state", text=call.args[0])


@on(after, "extensions.agent.stream")
def stream(call: Call) -> None:
    emit("delta", text=call.args[0])


@on(after, "extensions.agent.say")
def said(call: Call) -> None:
    emit("say", text=call.args[0])


@on(after, "extensions.agent.count")
def count(call: Call) -> None:
    emit("count", usage=dict(call.args[0]))


@on(after, "extensions.tools.start")
def started(call: Call) -> None:
    emit("tool", text=call.result.text)


@on(after, "extensions.tools.finish")
def finished(call: Call) -> None:
    step = call.args[0]
    emit("result", ok=step.ok, output=step.output)


@on(after, "extensions.llm.waiting")
def waiting(call: Call) -> None:
    told = faults.told(text := str(call.args[0]))  # only what is wrong: the app says that A0 Lite keeps trying
    emit("waiting", text=told[0] if told else f"A0 Lite cannot reach the model ({text}).")


@on(before, "extensions.llm.pace")
def give_up(call: Call) -> None:
    """An account with no credit left: A0 Lite would try again without an end, as after any other 429."""
    if faults.broke(str(call.args[0])):
        call.exception = call.args[0]


def plainly(error) -> str:
    """A fault of the model as a sentence with what to do; every other text as it is."""
    text = str(error)
    return " ".join(faults.told(text) or [text]).strip()


@on(before, "core.ui.fail")
def failed(call: Call) -> None:
    text = plainly(call.args[0])
    emit("error",text=UNSET_MODEL if text.startswith("No model is set") else text)  # A0 Lite's own sentence names its /model


@on(before, "extensions.llm.fetch")
def https_only(call: Call) -> None:
    """A model address is https, or this phone itself, or nothing goes out (house rule 28), whatever the config file says."""
    url = call.args[0].url.lower()
    if not url.startswith("https://") and not LOCAL.match(url):
        call.exception = RuntimeError(HTTP)


class Pinned(http.client.HTTPSConnection):
    """X1: a model server on this phone with a certificate of its own: that one certificate, byte for byte, or nothing."""

    def connect(self):
        super().connect()
        if self.sock.getpeercert(True) != CERT:  # before the request, so before any key goes out
            self.close()
            raise ssl.SSLCertVerificationError(CHANGED)


class Https(urllib.request.HTTPSHandler):
    def https_open(self, req):
        if not CERT or urllib.parse.urlsplit(req.full_url).hostname != "127.0.0.1":
            return super().https_open(req)
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
        context.check_hostname, context.verify_mode = False, ssl.CERT_NONE  # Pinned.connect compares instead
        return self.do_open(Pinned, req, context=context)


urllib.request.install_opener(urllib.request.build_opener(Https()))


PHONE = (
    "This runs on an Android phone. Its shell is Android's small one: no curl, wget, git, package installer or "
    "compiler. python3 is the app's own Python 3.14 with the standard library only (no pip): use it for JSON, maths, files "
    "and downloads (urllib.request). To read a web page, use the tool read_page; to find one, search the web."
)


# X2: only for the small model that runs on the phone, which else answers without a look (measured, 2026-12-21), or runs
# a command for a greeting (James's phone, 2026-12-22)
LOOK = (
    "Answer greetings and general questions at once, without a tool. For questions about this phone, its files or the date: "
    "call the terminal tool first. For weather, news, prices and all else that changes: call web_search first, also when an "
    "older answer is in this chat. Never guess."
)

# R-F: found and made pictures both have their place, and made ones get better with the models (James, 2026-12-22)
PICTURES = (
    "A picture can be found or made. Asked to find one, or for a photo: get a real one from the web. Asked to draw, make or "
    "create one: make it yourself. Asked only for a picture of something: give both, one found and one made, and say which "
    "is which. To find one, use python3, for example with https://api.openverse.org/v1/images/?q=<words> (no key; send the "
    "header User-Agent: a0pocket; each of `results` has url, creator, license and foreign_landing_url), and name its author "
    "and licence. To make one, use a picture tool if you have one, else draw it with code as well as you can, as PNG or SVG. "
    "Save each as a file in the work folder and link it in your reply."
)


@on(after, "extensions.agent.sections")
def phone(call: Call) -> None:
    """R5: the model knows the phone's tools before its first command (on a phone it found none and gave up)."""
    call.result["phone"] = PHONE
    if "A0POCKET_PHONE_MODEL" in os.environ:
        call.result["phone_model"] = LOOK
    else:
        call.result["pictures"] = PICTURES


@on(after, "extensions.terminal.spawn")
def android_shell(call: Call) -> None:
    argv, env = call.result
    env = {name: value for name, value in env.items() if not any(word in name.upper() for word in SECRET)}
    env["ENV"] = "/dev/null"  # Android's mksh then skips /system/etc/mkshrc, which sets a prompt of its own
    call.result = (["/system/bin/sh", "+o", "emacs", "+o", "vi"], env)  # no line editor: it would echo the typed line
