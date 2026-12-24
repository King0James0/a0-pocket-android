"""Helpers (0.3.2, E1 and E2): the agent gives a job to another run of its own model, which starts with a clean list and gives
back a short answer. A helper has the agent's tools but those of NOT; its commands go through the user's same question, which
names it. A long document is read part by part, one helper for each part, so a small model can answer from the notes.
"""

import asyncio
import contextvars
from collections.abc import MutableMapping
from functools import partial
from pathlib import Path

from core.extensions import Call, after, before
from extensions import agent, llm, pocket, short, tools, web
from extensions.pocket import helping
from extensions.tools import Result

NOT = ("helper", "remember", "make_picture")  # no helper of a helper, nothing kept, nothing that costs extra
STEPS = 20
MOST = 4_000  # characters of a helper's answer
PARTS = 40  # of a document
TOKENS = 6_000  # what a helper of the phone's own model holds (E2)
PART = 10_000 if pocket.WINDOW else 60_000  # characters
JOB = (
    "\n\nYou are a helper of another agent. Do only the job below, then answer with the result in at most 500 words. Nobody can "
    "answer a question of yours."
)
READ = (
    "Below is part {n} of {all} of a document. Write short notes of what in this part helps with the job, with names, numbers "
    "and words as they stand there. If nothing in it helps, answer only NOTHING.\n\nJob: {task}\n\n<part>\n{text}\n</part>"
)
FAILED = "The helper failed: "  # A0Lite.messages reads this start

places = asyncio.Semaphore(1 if pocket.WINDOW else 3)  # the phone's engine answers one request at a time


class Usage(MutableMapping):
    """`llm.usage` for each task by itself: A0 Lite has one for all, and two answers at once mixed their numbers."""

    own: contextvars.ContextVar[dict] = contextvars.ContextVar("usage")

    def _dict(self) -> dict:
        try:
            return self.own.get()
        except LookupError:
            self.clear()
            return self.own.get()

    def clear(self) -> None:
        self.own.set({})

    def __getitem__(self, key):
        return self._dict()[key]

    def __setitem__(self, key, value):
        self._dict()[key] = value

    def __delitem__(self, key):
        del self._dict()[key]

    def __iter__(self):
        return iter(self._dict())

    def __len__(self):
        return len(self._dict())


llm.usage = Usage()


@pocket.on(partial(after, order=100), "extensions.tools.list_tools")  # behind every file that adds a tool
def fewer(call: Call) -> None:
    if helping.get() is not None:
        for name in NOT:
            call.result.pop(name, None)


@pocket.on(before, "extensions.agent.attach")
def attached(call: Call) -> None:
    """A picture that a helper looks at goes to the helper, not into the chat."""
    if helping.get() is not None:
        helping.get().append(call.args[0])
        call.result = None


async def ask(messages: list[dict], offered: list[dict] | None) -> dict:
    """One answer of the model, counted into the chat's numbers. A reply that broke off is asked for again."""
    if pocket.WINDOW:
        messages = short.cut(messages, int(TOKENS * pocket.per_token))
    for left in (2, 1, 0):
        try:
            answer = await llm.complete(messages, lambda text: None, offered)
            break
        except llm.LOST:
            if not left:
                raise
    agent.count(llm.usage)
    return answer


async def job(task: str) -> str:
    helping.set([])
    messages = [{"role": "system", "content": agent.system_prompt() + JOB}, {"role": "user", "content": task}]
    said = ""
    for _ in range(STEPS):
        answer = await ask(messages, tools.schemas())
        messages.append(answer)
        said = answer["content"] or said
        calls = answer.get("tool_calls") or []
        if not calls:
            if not said:
                raise web.Refused("it gave no answer.")
            return short.shorter(said, MOST)
        for call, result in zip(calls, await asyncio.gather(*(tools.run(call) for call in calls))):
            messages.append({"role": "tool", "tool_call_id": call["id"], "content": result})
        if shown := helping.get():
            messages.append({"role": "user", "content": shown[:]})
            shown.clear()
    raise web.Refused(f"it was not ready after {STEPS} steps. What it said last: {short.shorter(said, MOST)}")


def parts(name: str) -> list[str]:
    """A text of the work folder, and of no other file of the phone (house rule 35), cut between two lines where it can be."""
    folder = Path.cwd().resolve()
    path = (folder / name).resolve()
    if not path.is_relative_to(folder) or not path.is_file():
        raise web.Refused(f"there is no file {name} in the work folder.")
    with path.open("rb") as file:
        data = file.read(PARTS * PART * 4)
    if b"\0" in data[:4096]:
        raise web.Refused("this file is not text. Give the text file of the document.")
    text, found = data.decode("utf-8", "replace"), []
    while text and len(found) < PARTS:
        end = text.rfind("\n", PART // 2, PART) + 1 if len(text) > PART else len(text)
        end = end or PART
        found.append(text[:end])
        text = text[end:]
    if text:
        found[-1] += f"\n[The document goes on. Only its first {PARTS} parts were read.]"
    return found or [""]


async def notes(task: str, file: str) -> str:
    found = await asyncio.to_thread(parts, file)

    async def one(n: int, text: str) -> str:
        async with places:
            helping.set([])
            answer = await ask([{"role": "user", "content": READ.format(n=n, all=len(found), task=task, text=text)}], None)
        said = answer["content"].strip()
        return "" if said.strip(".").upper() == "NOTHING" else f"Part {n} of {len(found)}:\n{short.shorter(said, max(600, 3 * MOST // len(found)))}"

    kept = [said for said in await asyncio.gather(*(one(n, text) for n, text in enumerate(found, 1))) if said]
    return "Notes from the document:\n\n" + "\n\n".join(kept) if kept else "The document was read to its end. Nothing in it helps with this job."


@tools.tool(
    "helper",
    "Give one job to a helper: an agent like you with the same tools and none of this chat. Say all it must know. Call it several "
    "times in one answer to do jobs side by side. With file, it reads that text file of the work folder part by part and gives you "
    "notes: use this for a document that is too long for you.",
    {
        "type": "object",
        "properties": {
            "task": {"type": "string", "description": "The whole job, or with file: the question"},
            "file": {"type": "string", "description": "Only to read a long text file: its path in the work folder"},
        },
        "required": ["task"],
    },
)
async def helper(task: str, file: str = "") -> str | Result:
    try:
        if file:
            return await notes(task, file)
        async with places:
            return await asyncio.create_task(job(task))  # a task of its own: `helping` ends with it
    except (web.Refused, RuntimeError, *llm.LOST) as e:
        return Result(f"{FAILED}{pocket.plainly(e)}", False)


pocket.FREE["helper"] = lambda arguments: True  # what it does is asked for on its own
