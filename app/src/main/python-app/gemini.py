"""Gemini with Google Search: the app sets `"api": "google"` on the provider `gemini`.

A0 Lite's own Gemini plugin stays as released and makes the request. This file adds the search tool to it (Gemini 3 and
newer take it beside functions) and reads the sources, which the plugin does not, from the same stream.
"""

import dataclasses
import importlib
import json

from core.extensions import Call, after

from extensions import llm, search
from extensions.pocket import on

grounds: dict[str, str] = {}  # the pages the running reply rests on: address -> title


class Tap:
    """A response read line by line, with a look at the lines that name the reply's sources."""

    def __init__(self, response):
        self.response = response

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.response.close()

    def __iter__(self):
        for line in self.response:
            if line.startswith(b"data:") and b"groundingChunks" in line:
                for candidate in json.loads(line[5:]).get("candidates", []):
                    for chunk in (candidate.get("groundingMetadata") or {}).get("groundingChunks", []):
                        if (web := chunk.get("web") or {}).get("uri"):
                            grounds.setdefault(web["uri"], web.get("title") or "")
            yield line


@on(after, "extensions.llm.fetch")
def listen(call: Call) -> None:
    if not call.exception and "toolConfig" in call.args[0].body:
        call.result = Tap(call.result)


async def google(provider: llm.Provider, model: str, messages: list[dict], on_text, tools) -> dict:
    plugin = importlib.import_module("plugins.a0lite.gemini.extensions.gemini")  # it is loaded after this file
    functions = [tool["function"] for tool in tools or []]
    declared = [{"name": f["name"], "description": f.get("description", ""), "parametersJsonSchema": f["parameters"]} for f in functions]
    extra = {"tools": [{"functionDeclarations": declared}, {"googleSearch": {}}] if declared else [{"googleSearch": {}}],
             "toolConfig": {"includeServerSideToolInvocations": True}}

    async def request(searching: bool) -> dict:
        grounds.clear()
        body = {**provider.body, **extra} if searching else provider.body
        reply = await plugin.generate(dataclasses.replace(provider, api="gemini", body=body), model, messages, on_text, tools)
        search.cite(reply, dict(grounds), on_text)
        return reply

    return await search.asked(provider, model, request)


llm.APIS["google"] = google
