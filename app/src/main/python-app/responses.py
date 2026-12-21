"""OpenAI's Responses API for A0 Lite: the app sets `"api": "responses"` on the provider `openai` (decision P-1 = A).

OpenAI's newest models call tools only through this API; A0 Lite's own `openai` entry speaks chat completions. The app
copies this file next to its bridge into A0 Lite's personal config root; A0 Lite's own files stay as released. Each
request is whole (`store: false`): the conversation is sent every time, as with chat completions.
"""

import json

from extensions import llm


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
    """The system prompt, and the rest of the conversation as Responses input items."""
    system, found = [], []
    for message in llm.plain(messages):
        role = message["role"]
        if role == "system":
            system.append(message["content"] if isinstance(message["content"], str) else json.dumps(message["content"]))
        elif role == "tool":
            output = message.get("content") or ""
            found.append({"type": "function_call_output", "call_id": message["tool_call_id"], "output": output if isinstance(output, str) else json.dumps(output)})
        else:
            if said := parts(message.get("content"), role):
                found.append({"role": role, "content": said})
            for call in message.get("tool_calls") or []:
                function = call["function"]
                found.append({"type": "function_call", "call_id": call["id"], "name": function["name"], "arguments": function["arguments"] or "{}"})
    return "\n\n".join(system), found


def functions(tools: list[dict]) -> list[dict]:
    """Chat-completions tools as Responses tools: the function's fields one level up."""
    return [{"type": "function", **tool["function"]} for tool in tools]


async def respond(provider: llm.Provider, model: str, messages: list[dict], on_text, tools) -> dict:
    """`POST /responses`, streamed."""
    llm.usage.clear()
    instructions, given = items(messages)
    body = {"model": model, "input": given, "stream": True, "store": False}
    if instructions:
        body["instructions"] = instructions
    if tools:
        body["tools"] = functions(tools)
    reply, reasoning, calls, ended = {"role": "assistant", "content": ""}, "", {}, False
    async for event in llm.events(provider, "/responses", {**body, **provider.body}):
        kind = event.get("type", "")
        if kind == "error" or kind == "response.failed":
            error = event if kind == "error" else (event.get("response") or {}).get("error") or {}
            passing = llm.passing(error.get("code")) or error.get("code") in ("rate_limit_exceeded", "server_error")
            raise (llm.Unavailable if passing else RuntimeError)(f"{provider.name}: {error.get('message') or error}")
        if kind == "response.output_text.delta":
            if text := event["delta"] if reply["content"] else event["delta"].lstrip():  # a reply does not start with white space
                reply["content"] += text
                on_text(text)
        elif kind == "response.reasoning_summary_text.delta":
            reasoning += event["delta"]
        elif kind in ("response.output_item.added", "response.output_item.done") and event["item"].get("type") == "function_call":
            item = event["item"]
            call = calls.setdefault(item["id"], {"id": item["call_id"], "type": "function", "function": {"name": item["name"], "arguments": ""}})
            if kind == "response.output_item.done":
                call["function"]["arguments"] = item.get("arguments") or call["function"]["arguments"]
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
    return llm.thought(reply, reasoning)


llm.APIS["responses"] = respond
