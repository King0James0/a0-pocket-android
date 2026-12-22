"""OpenAI's Responses API for A0 Lite: the app sets `"api": "responses"` on the provider `openai` (decision P-1 = A),
and `"api": "chatgpt"` on its provider `chatgpt`, a ChatGPT plan signed in (L6), which takes tools in a namespace.

OpenAI's newest models call tools only through this API; A0 Lite's own `openai` entry speaks chat completions. The app
copies this file next to its bridge into A0 Lite's personal config root; A0 Lite's own files stay as released. Each
request is whole (`store: false`): the conversation is sent every time, as with chat completions.
"""

import functools
import json

from extensions import llm, search

KEPT = "responses.calls"  # in the `_extras` of a reply that called tools: its call items as they came
USAGE = "https://chatgpt.com/settings/usage"
PLAN = {  # OpenAI's codes after which a ChatGPT plan's request must not be tried again (errors-and-recovery)
    "subscription_sharing_usage_limit_exceeded": f"Your ChatGPT plan has reached a usage limit for apps. See {USAGE}.",
    "subscription_sharing_user_not_eligible": "ChatGPT plan use is not available for this account or workspace. Use an API key instead.",
}
LATER = ("subscription_sharing_usage_unavailable", "subscription_sharing_user_unavailable")  # 503: try again later


def parts(content, role: str) -> list[dict]:
    """A message's content as the parts of a Responses input message."""
    kind = "output_text" if role == "assistant" else "input_text"
    if isinstance(content, str):
        return [{"type": kind, "text": content}] if content else []
    found = []
    for part in content or []:
        if part.get("type") == "image_url":
            found.append({"type": "input_image", "image_url": part["image_url"]["url"]})
        elif part.get("text"):
            found.append({"type": kind, "text": part["text"]})
    return found


def items(messages: list[dict]) -> tuple[str, list[dict]]:
    """The system prompt, and the rest of the conversation as Responses input items. A call goes back as it came."""
    system, found = [], []
    for kept, message in zip(messages, llm.plain(messages)):
        role = message["role"]
        calls = kept.get("_extras", {}).get(KEPT)
        if role == "system":
            system.append(message["content"] if isinstance(message["content"], str) else json.dumps(message["content"]))
        elif role == "tool":
            output = message.get("content") or ""
            found.append({"type": "function_call_output", "call_id": message["tool_call_id"], "output": output if isinstance(output, str) else json.dumps(output)})
        else:
            if said := parts(message.get("content"), role):
                found.append({"role": role, "content": said})
            if calls:
                found.extend(calls)
                continue
            for call in message.get("tool_calls") or []:
                function = call["function"]
                found.append({"type": "function_call", "call_id": call["id"], "name": function["name"], "arguments": function["arguments"] or "{}"})
    return "\n\n".join(system), found


def functions(tools: list[dict], grouped: bool) -> list[dict]:
    """Chat-completions tools as Responses tools: the function's fields one level up; for a ChatGPT plan in a namespace."""
    found = [{"type": "function", **tool["function"]} for tool in tools]
    return [{"type": "namespace", "name": "a0lite", "description": "A0 Lite's tools on this phone.", "tools": found}] if grouped else found


async def stream(provider: llm.Provider, body: dict):
    """The events; a refusal sent before the stream with one of [PLAN]'s codes becomes its sentence (A0 Lite would try a 429 again)."""
    try:
        async for event in llm.events(provider, "/responses", body):
            yield event
    except RuntimeError as e:
        if code := next((code for code in PLAN if code in str(e)), None):
            raise RuntimeError(PLAN[code]) from None
        raise


async def respond(provider: llm.Provider, model: str, messages: list[dict], on_text, tools, grouped: bool = False) -> dict:
    """The reply, with OpenAI's web search where the model or the plan allows it."""
    return await search.asked(provider, model, lambda searching: ask(provider, model, messages, on_text, tools, grouped, searching))


async def ask(provider: llm.Provider, model: str, messages: list[dict], on_text, tools, grouped: bool, searching: bool) -> dict:
    """`POST /responses`, streamed. `grouped`: a ChatGPT plan's sign-in, which takes functions only in a namespace."""
    llm.usage.clear()
    instructions, given = items(messages)
    body = {"model": model, "input": given, "stream": True, "store": False}
    if instructions:
        body["instructions"] = instructions
    if offered := (functions(tools, grouped) if tools else []) + [{"type": "web_search"}] * searching:
        body["tools"] = offered
    reply, reasoning, calls, done, ended, sources = {"role": "assistant", "content": ""}, "", {}, [], False, {}
    async for event in stream(provider, {**body, **provider.body}):
        kind = event.get("type", "")
        if kind == "error" or kind == "response.failed":
            error = event if kind == "error" else (event.get("response") or {}).get("error") or {}
            if error.get("code") in PLAN:
                raise RuntimeError(PLAN[error["code"]])
            passing = llm.passing(error.get("code")) or error.get("code") in ("rate_limit_exceeded", "server_error", *LATER)
            raise (llm.Unavailable if passing else RuntimeError)(f"{provider.name}: {error.get('message') or error}")
        if kind == "response.output_text.delta":
            if text := event["delta"] if reply["content"] else event["delta"].lstrip():  # a reply does not start with white space
                reply["content"] += text
                on_text(text)
        elif kind == "response.output_text.annotation.added":
            if (page := event["annotation"]).get("type") == "url_citation":
                sources.setdefault(page["url"], page.get("title") or "")
        elif kind == "response.reasoning_summary_text.delta":
            reasoning += event["delta"]
        elif kind in ("response.output_item.added", "response.output_item.done") and event["item"].get("type") == "function_call":
            item = event["item"]
            call = calls.setdefault(item["id"], {"id": item["call_id"], "type": "function", "function": {"name": item["name"], "arguments": ""}})
            if kind == "response.output_item.done":
                call["function"]["arguments"] = item.get("arguments") or call["function"]["arguments"]
                done.append({key: value for key, value in item.items() if key not in ("id", "status")})
            llm.calling()
        elif kind == "response.function_call_arguments.delta" and event.get("item_id") in calls:
            calls[event["item_id"]]["function"]["arguments"] += event["delta"]
            llm.calling()
        elif kind in ("response.completed", "response.incomplete"):
            ended = True
            llm.usage.update((event.get("response") or {}).get("usage") or {})
            if kind == "response.incomplete":
                why = ((event.get("response") or {}).get("incomplete_details") or {}).get("reason", "no reason given")
                reply["content"] += f"\n\n[{provider.name} ended the reply early: {why}]"
    if not ended:
        raise llm.Unavailable(f"{provider.name}: the reply stopped before it was complete")
    if calls:
        reply["tool_calls"] = list(calls.values())
        if len(done) == len(calls):
            reply["_extras"] = {KEPT: done}
    search.cite(reply, sources, on_text)
    return llm.thought(reply, reasoning)


llm.APIS["responses"] = respond
llm.APIS["chatgpt"] = functools.partial(respond, grouped=True)  # L6: the app's provider `chatgpt`, signed in
