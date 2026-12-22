"""Web search that runs at the provider: what responses.py, claude.py and gemini.py share.

Search is always asked for. A provider, a model or a plan that refuses it gets the same request once more without it, and
from then on this chat's requests to that model go without.
"""

import re

from extensions import llm

REFUSAL = re.compile(r"answered 4\d\d\b.*(search|tool|subscription_sharing_unsupported_capability)", re.DOTALL | re.IGNORECASE)
without: set[tuple[str, str]] = set()  # (provider, model) that turned search down


async def asked(provider: llm.Provider, model: str, request) -> dict:
    """The reply of `request(True)`, or of `request(False)` where search is refused."""
    if (provider.name, model) in without:
        return await request(False)
    try:
        return await request(True)
    except llm.Unavailable:
        raise
    except RuntimeError as e:
        if not REFUSAL.search(str(e)):
            raise
    reply = await request(False)
    without.add((provider.name, model))
    return reply


def cite(reply: dict, found: dict[str, str], on_text) -> None:
    """The pages the reply rests on (address -> title) as links under it."""
    links = []
    for url, title in found.items():
        if url.startswith(("https://", "http://")):
            url = url.replace("(", "%28").replace(")", "%29").replace(" ", "%20")
            links.append(f"- [{re.sub(r'[\[\]\s]+', ' ', title or url).strip()}]({url})")
    if links:
        text = "\n\nSources:\n" + "\n".join(links)
        reply["content"] += text
        on_text(text)
