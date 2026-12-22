"""A conversation cut to what a small model can hold (pocket.py's `fitted`). Needs neither Android nor A0 Lite, so a PC can
test it (tools/test_web.py). The chat itself stays whole: only what is sent gets shorter.
"""

import json

CUT = "\n[... shortened ...]\n"
OLD = 300  # characters left of an old tool result
LEAST = 400  # characters left of the newest texts, whatever else


def length(messages: list[dict]) -> int:
    return len(json.dumps(messages, ensure_ascii=False))


def shorter(text: str, most: int) -> str:
    """The start and the end of a text, `most` characters in all: a message of the user's ends with the names of its files."""
    if len(text) <= most:
        return text
    room = max(0, most - len(CUT))
    end = room // 3
    return text[:room - end] + CUT + (text[-end:] if end else "")


def cut(messages: list[dict], most: int) -> list[dict]:
    """The messages in at most `most` characters, as far as that goes: old tool results get short first, then the oldest
    turns go whole (a tool result never stands without its call), then the longest texts that are left get shorter."""
    kept = [dict(message) for message in messages]
    if length(kept) <= most:
        return kept
    asked = max((i for i, message in enumerate(kept) if message["role"] == "user" or message.get("tool_calls")), default=0)
    for message in kept[:asked]:  # what the last question or the last call has behind it is new
        if message["role"] == "tool" and isinstance(message.get("content"), str):
            message["content"] = shorter(message["content"], OLD)
            if length(kept) <= most:
                return kept
    while length(kept) > most:
        turns = [i for i, message in enumerate(kept) if message["role"] == "user"]
        if len(turns) < 2:
            break
        del kept[turns[0]:turns[1]]
    while (over := length(kept) - most) > 0:
        texts = [(len(message["content"]), i) for i, message in enumerate(kept) if message["role"] != "system" and isinstance(message.get("content"), str)]
        size, i = max(texts, default=(0, 0))
        if size <= LEAST:
            break
        # not all from one: two pages of the same size each lose about a half
        kept[i]["content"] = shorter(kept[i]["content"], max(LEAST, size - max(over // 2, min(over, 200)) - len(CUT)))
    return kept
