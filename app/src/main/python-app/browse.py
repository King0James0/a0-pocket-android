"""A0 Lite's web tools on the phone (0.3.2): `web_search` and `read_page`. A search is the site's own result page, opened in
Android's web view with no key; a site that asks "are you a robot" is left alone, never answered (house rule 41). web.py reads a page over https; when a page has no text of its
own or turns Python away, Android's web view opens it (pocket.py's `android`, the app's LiteWeb). A document behind a link
is read by the app's own reader (LiteDocs), a picture is saved. What comes back is marked as data, never as instructions.
"""

import asyncio
import os
import re
import time
from pathlib import Path
from urllib.parse import quote_plus, unquote, urlsplit

from core.extensions import Call, after, before
from extensions import agent, llm, pocket, search, tools, web
from extensions.tools import Result

SMALL = "A0POCKET_PHONE_MODEL" in os.environ  # the phone's own model: a small window (house rule 38)
SIZE = 4_000 if SMALL else 18_000  # characters of one part; A0 Lite cuts the middle out of a result over 20,000
LITTLE = 200  # characters: less text than this on a page means that a script writes it
FOLDER = "uploads/web"  # in the work folder: what was behind a link that is no page
USERS = re.compile(r"(?:^|\n\n)<document file=.*", re.DOTALL)  # a document's text in a user message is not the user's words
read: dict[str, tuple[str, str, list[str]]] = {}  # address asked for -> (title, address in the end, parts), the last few
known: set[str] = set()  # addresses that a search gave: they open without a question


def free(url: str) -> bool:
    """Q1 = A: a page opens without a question when the user named its address or a search found it."""
    wanted = address_of(url)
    if not wanted or wanted in known:
        return bool(wanted)
    for message in agent.messages:
        content = message["content"] if message["role"] == "user" else ""
        for text in [content] if isinstance(content, str) else [part.get("text", "") for part in content or []]:
            for word in USERS.sub("", text).split():
                if "." in word and wanted in (address_of(word), address_of(word.strip("<>()[]\"'.,;:!?*"))):
                    return True
    return False


def address_of(word: str) -> str:
    """The word as an address, "" when it is none."""
    try:
        return web.https(word)
    except (web.Refused, ValueError):
        return ""


pocket.FREE["read_page"] = lambda arguments: free(str(arguments.get("url", "")))


def save(url: str, ending: str, body: bytes, into: str = FOLDER) -> Path:
    """A file from the web in the work folder, under its own name or a free one near it."""
    folder = Path.cwd() / into
    folder.mkdir(parents=True, exist_ok=True)
    stem = re.sub(r"[^\w.-]+", "-", unquote(Path(urlsplit(url).path).stem)).strip(".-")[:60] or "file"
    path, n = folder / (stem + ending), 1
    while path.exists() and path.read_bytes() != body:
        n += 1
        path = folder / f"{stem}-{n}{ending}"
    path.write_bytes(body)
    return path


async def drawn(url: str) -> tuple[str, str, str]:
    """(title, address in the end, text) of a page as Android's web view builds it."""
    page = await pocket.android("page", 45, url=url)
    title, text = web.read(page["text"], page["url"], links=not SMALL)
    if not text or web.refused(text):
        raise web.Refused(web.CLOSED)
    return title, page["url"], text


async def load(url: str) -> tuple[str, str, str]:
    """(title, address in the end, text) of what is behind an address."""
    url = web.https(url)
    try:
        where, kind, charset, body = await asyncio.to_thread(web.fetch, url)
    except web.Refused as e:
        if str(e) != web.CLOSED:
            raise
        return await drawn(url)
    name = Path(urlsplit(where).path)
    ending = web.DOCUMENTS.get(kind) or (name.suffix.lower() if kind == "application/octet-stream" else "")
    if ending in web.DOCUMENTS.values():
        path = await asyncio.to_thread(save, where, ending, body)
        text = (await pocket.android("document", 120, path=str(path)))["text"]
        return path.name, where, f"[Saved as {path.relative_to(Path.cwd())}]\n\n" + (text or "This document has no text.")
    if kind in web.PICTURES:
        path = await asyncio.to_thread(save, where, web.PICTURES[kind], body)
        return path.name, where, f"This is a picture. It is saved as {path.relative_to(Path.cwd())}."
    if kind not in ("text/html", "application/xhtml+xml"):
        if not kind.startswith("text/") and not re.search(r"json|xml|javascript", kind):
            raise web.Refused("This is a file of a kind that cannot be read here.")
        return name.name, where, web.decode(body, charset)
    title, text = await asyncio.to_thread(lambda: web.read(web.decode(body, charset), where, links=not SMALL))
    if len(text) >= LITTLE and not web.refused(text):
        return title, where, text
    try:
        return await drawn(where)
    except web.Refused:
        if text and not web.refused(text):  # a short page is a page
            return title, where, text
        raise


@tools.tool(
    "read_page",
    "Read a web page, or a PDF, Word, Excel or PowerPoint file on the web, as text. A picture is saved as a file. "
    "A long page comes in parts: ask again with the next part number. It cannot log in, click or fill in forms.",
    {
        "type": "object",
        "properties": {
            "url": {"type": "string", "description": "The https address"},
            "part": {"type": "integer", "description": "Which part of a long page, from 1"},
        },
        "required": ["url"],
    },
)
async def read_page(url: str, part: int = 1) -> str | Result:
    try:
        if url not in read or part == 1:
            title, where, text = await load(url)
            read.pop(url, None)
            read[url] = (title, where, web.parts(text, SIZE))
            while len(read) > 4:
                del read[next(iter(read))]
    except web.Refused as e:
        return Result(str(e), False)
    title, where, parts = read[url]
    sources[where] = title
    if not 1 <= part <= len(parts):
        return Result(f"This page has {len(parts)} part(s).", False)
    more = f" Part {part} of {len(parts)}." if len(parts) > 1 else ""
    return web.content("web_page", where, f"{title}\n\n{parts[part - 1]}".strip(), more)


NOTHING = "No search site answered. Try again in some minutes."
GAP, PAUSE = 4, 600  # seconds between two questions to one site; how long a site that refused is left alone
OWN = ("responses", "chatgpt", "claude", "google")  # the APIs with a search of their provider's own (search.py)
after_that: dict[str, float] = {}  # site -> when it may be asked again
searching = asyncio.Lock()  # one question at a time
sources: dict[str, str] = {}  # this turn: pages that were read, address -> title
found: dict[str, str] = {}  # this turn: what searches gave


async def web_search(query: str) -> str | Result:
    async with searching:
        for site, (address, _, _) in web.SEARCH.items():
            wait = after_that.get(site, 0) - time.monotonic()
            if wait > GAP:
                continue
            await asyncio.sleep(max(0, wait))
            after_that[site] = time.monotonic() + GAP
            try:
                page = await pocket.android("page", 45, url=address + quote_plus(query))
            except web.Refused:
                after_that[site] = time.monotonic() + PAUSE
                continue
            if rows := web.rows(site, page["text"]):
                known.update(filter(None, (address_of(row["url"]) for row in rows)))
                found.update((row["url"], row["title"]) for row in rows)
                text = "\n\n".join(f"{n}. {row['title']}\n{row['url']}\n{row['text']}" for n, row in enumerate(rows, 1))
                return web.content("web_search", site, text, " Read a page with read_page.")
            if web.refused(web.read(page["text"], address, links=False)[1]):
                after_that[site] = time.monotonic() + PAUSE
    return Result(NOTHING, False)


pocket.FREE["web_search"] = lambda arguments: True
SEARCH = tools.Tool(
    "web_search",
    "Search the web. Gives up to 8 results: title, address and a short text.",
    {"type": "object", "properties": {"query": {"type": "string", "description": "What to search for"}}, "required": ["query"]},
    web_search,
)


@pocket.on(after, "extensions.tools.list_tools")
def offered(call: Call) -> None:
    """C-3: the free search is for a model whose provider has none, or whose provider refused it."""
    try:
        provider, model = llm.current()
    except RuntimeError:  # no model yet
        return
    if provider.api not in OWN or (provider.name, model) in search.without:
        call.result["web_search"] = SEARCH


@pocket.on(before, "extensions.agent.turn")
def fresh(call: Call) -> None:
    sources.clear()
    found.clear()


@pocket.on(after, "extensions.llm.complete")
def cited(call: Call) -> None:
    """The last reply of a turn names its pages, as a provider's own search does: those that were read, else the first results."""
    offers = call.args[2] if len(call.args) > 2 else call.kwargs.get("tools")
    if call.exception or not offers or call.result.get("tool_calls") or not call.result.get("content"):
        return
    pages = sources or dict(list(found.items())[:3])
    on_text = call.args[1] if len(call.args) > 1 else llm.stream
    search.cite(call.result, {url: title for url, title in pages.items() if url not in call.result["content"]}, on_text)
