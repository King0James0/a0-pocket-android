"""A0 Pocket's bridge: the ONE file between A0 Lite and the Android app. A0 Lite's own files stay as released.

The app copies it to A0 Lite's personal config root (`config/.a0lite/extensions/`), so A0 Lite loads it as an
extension. It keeps A0 Lite's session folder in the app's own folder (an app has no /tmp), gives the terminal tool
Android's shell without any variable that holds a key, reads the user's messages from the app instead of a terminal,
and answers the app's `{"type": "pocket"}` messages on A0 Lite's own session socket with the events of each turn.
"""

import asyncio
import importlib

from core import kernel, paths, ui
from core.extensions import Call, after, before
from extensions import chat, session

session.FOLDER = paths.HOME / "run"
SECRET = ("KEY", "TOKEN", "SECRET")  # a variable whose name holds one of these never reaches the shell

HOOKS: list[str] = []  # every A0 Lite function this file hooks; `missing()` checks each against the pinned release
listener = None  # how to answer the app's open connection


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
    if listener:
        listener({"event": event, **data})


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
    global listener
    message, reply = call.args
    if message.get("type") != "pocket":
        return
    call.result = None
    action = message.get("action")
    if action == "listen":  # the app's one connection: the newest one gets the events
        listener = reply
        reply({"event": "hello", "chat": chat.meta.get("id", ""), "missing": missing(), "running": kernel.busy()})
    elif action == "send":  # always a message to the agent: a text that starts with "/" is not an A0 Lite command here
        try:
            await (await kernel.answer(str(message.get("text", "")), strict=True))
        except asyncio.CancelledError:
            pass
        except Exception as e:
            ui.fail(e)
    elif action == "stop" and kernel.busy():
        kernel.turn.cancel()


@on(before, "extensions.agent.turn")
def began(call: Call) -> None:
    emit("busy", running=True)


@on(after, "extensions.agent.turn")
def ended(call: Call) -> None:
    emit("busy", running=False, stopped=isinstance(call.exception, asyncio.CancelledError))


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
    emit("waiting", text=str(call.args[0]))


@on(before, "core.ui.fail")
def failed(call: Call) -> None:
    emit("error", text=str(call.args[0]))


@on(after, "extensions.terminal.spawn")
def android_shell(call: Call) -> None:
    argv, env = call.result
    env = {name: value for name, value in env.items() if not any(word in name.upper() for word in SECRET)}
    env["ENV"] = "/dev/null"  # Android's mksh then skips /system/etc/mkshrc, which sets a prompt of its own
    call.result = (["/system/bin/sh", "+o", "emacs", "+o", "vi"], env)  # no line editor: it would echo the typed line
