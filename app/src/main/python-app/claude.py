"""Claude with Anthropic's web search, over the Messages API: the app sets `"api": "claude"` on the provider `anthropic`.

A0 Lite's own Claude plugin stays as released and does what is not about search. It drops the blocks of a search from the
conversation; Claude needs them back exactly as they came, so this file reads the stream itself and keeps them.
"""

import asyncio
import importlib
import json

from extensions import llm, search

TOOL = {"type": "web_search_20250305", "name": "web_search", "max_uses": 5}
PAUSES = 10  # how often in one reply the API may stop to be asked to go on


def plugin():
    """A0 Lite's plugin; it is loaded after this file."""
    return importlib.import_module("plugins.a0lite.anthropic.extensions.anthropic")


async def ask(provider: llm.Provider, model: str, messages: list[dict], on_text, tools) -> dict:
    """`POST /messages`, streamed, with search beside the functions."""
    bundled = plugin()
    llm.usage.clear()
    if model not in bundled.limits:
        with await asyncio.to_thread(llm.fetch, provider, f"/models/{model}") as response:
            bundled.limits[model] = json.load(response)["max_tokens"]
    system = "\n\n".join(message["content"] for message in messages if message["role"] == "system")
    functions = [tool["function"] for tool in tools or []]
    declared = [{"name": f["name"], "description": f.get("description", ""), "input_schema": f["parameters"]} for f in functions]
    body = {"model": model, "max_tokens": bundled.limits[model], "stream": True, "tools": [*declared, TOOL],
            **({"system": system} if system else {}), "cache_control": {"type": "ephemeral"}, **provider.body}
    turns = bundled.turns(messages)
    reply, blocks, sources, sent, written, cached = {"role": "assistant", "content": ""}, [], {}, 0, 0, 0
    for _ in range(PAUSES):
        stop, counted = None, {}
        going_on = [{"role": "assistant", "content": blocks}] if blocks else []
        async for event in llm.events(provider, "/messages", {**body, "messages": turns + going_on}):
            kind, delta = event["type"], event.get("delta") or {}
            if kind == "error":
                kind = llm.Unavailable if event["error"]["type"] in bundled.PASSING else RuntimeError
                raise kind(f"{provider.name}: {event['error']['message']}")
            stop = delta.get("stop_reason") or stop
            if stop == "refusal":
                raise RuntimeError(f"{provider.name}: the model declined to answer")
            counted.update((event.get("message") or event).get("usage") or {})
            if kind == "content_block_start":
                start = event["content_block"]
                blocks.append(start | ({"input": ""} if start["type"] in ("tool_use", "server_tool_use") else {}))
            if kind == "content_block_delta":
                if "partial_json" in delta:
                    llm.calling()
                if citation := delta.get("citation"):
                    blocks[-1]["citations"] = [*(blocks[-1].get("citations") or []), citation]
                    if citation.get("url"):
                        sources.setdefault(citation["url"], citation.get("title") or "")
                for key in bundled.PIECES.keys() & delta.keys():
                    blocks[-1][bundled.PIECES[key]] = blocks[-1].get(bundled.PIECES[key], "") + delta[key]
                text = delta.get("text", "")
                if text := text if reply["content"] else text.lstrip():  # a reply does not start with white space
                    reply["content"] += text
                    on_text(text)
            if kind == "content_block_stop" and isinstance(blocks[-1].get("input"), str):  # what the API takes back is an object
                if blocks[-1]["type"] == "tool_use":
                    function = {"name": blocks[-1]["name"], "arguments": blocks[-1]["input"] or "{}"}
                    reply.setdefault("tool_calls", []).append({"id": blocks[-1]["id"], "type": "function", "function": function})
                blocks[-1]["input"] = bundled.given(blocks[-1]["input"])
        read = counted.get("cache_read_input_tokens") or 0  # counted apart from the rest, as what it wrote to the cache
        sent += counted.get("input_tokens", 0) + read + (counted.get("cache_creation_input_tokens") or 0)
        written += counted.get("output_tokens", 0)
        cached += read
        if stop != "pause_turn":
            break
    if any(found["type"] not in ("text", "tool_use") for found in blocks):
        reply["_extras"] = {bundled.KEPT: blocks}
    if sent:
        tokens = {"prompt_tokens": sent, "completion_tokens": written, "total_tokens": sent + written}
        llm.usage.update(tokens, prompt_tokens_details={"cached_tokens": cached})
    search.cite(reply, sources, on_text)
    return llm.thought(reply, "\n\n".join(found.get("thinking", "") for found in blocks))


async def claude(provider: llm.Provider, model: str, messages: list[dict], on_text, tools) -> dict:
    async def request(searching: bool) -> dict:
        if not searching:
            return await plugin().claude(provider, model, messages, on_text, tools)
        try:
            return await ask(provider, model, messages, on_text, tools)
        except RuntimeError as e:  # as the plugin does: old thinking the API turns down is left out
            if "`thinking` block" not in str(e):
                raise
        for message in messages:
            message.get("_extras", {}).pop(plugin().KEPT, None)
        return await ask(provider, model, messages, on_text, tools)

    return await search.asked(provider, model, request)


llm.APIS["claude"] = claude
