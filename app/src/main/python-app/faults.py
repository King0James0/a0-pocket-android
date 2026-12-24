"""What the user reads when a model did not answer (James, 2026-12-24: "quota of what?"): what is wrong, then what to do.

It takes A0 Lite's own words for a fault, "<provider> answered <status>: <up to 500 characters of the answer>" and the like.
The codes and words are those the companies document. What no rule here knows gets the company's own reason: no guess.
"""

import json
import re

NAMES = {"anthropic": "Claude", "openai": "OpenAI", "chatgpt": "ChatGPT", "gemini": "Gemini", "xai": "Grok",
         "own": "Your server", "phone": "The model on this phone"}  # the ids of the app's LiteModel.Kind
COMPANIES = ("anthropic", "openai", "gemini", "xai")  # an account with a key and a bill
FAULT = re.compile(r"(\S+?)(?: answered (\d{3})| (cannot be reached) at \S+| turned the request down)?: (.*)", re.DOTALL)
BROKE = re.compile(  # no credit, or a limit on what may be spent: another try does not help
    r"insufficient_quota|credit_balance_exhausted|spend_limit|organization_usage_limit|billing_hard_limit|billing_error"
    r"|credit balance is too low|reached your (specified )?API usage limits|used all available credits|spending limit", re.IGNORECASE)
KEY = re.compile(r"API_KEY_INVALID|API key not valid|incorrect API key", re.IGNORECASE)  # also sent with a 400
REASON = re.compile(r'"(?:message|error)"\s*:\s*"((?:[^"\\]|\\.)*)')  # no closing quote: A0 Lite cuts a long answer


def broke(text: str) -> bool:
    """Whether the account has nothing left to spend."""
    return " answered 402:" in text or bool(BROKE.search(text))


def reason(body: str, status: str | None) -> str:
    """The company's own sentence, without the code around it."""
    if found := REASON.search(body):
        try:
            return json.loads(f'"{found[1]}"', strict=False).strip()
        except ValueError:  # cut inside an escape
            return found[1].strip()
    return body.strip() if body.strip() and body.lstrip()[0] not in "{[<" else f"error {status}" if status else "none given"


def told(text: str) -> tuple[str, str] | None:
    """What is wrong and what to do; None for a text that is not a provider's fault."""
    if not (found := FAULT.fullmatch(text)) or found[1] not in NAMES:
        return None
    provider, status, lost, body = found.groups()
    name, code = NAMES[provider], int(status or 0)
    if lost and provider in COMPANIES + ("chatgpt",):
        return f"The phone could not reach {name}.", "Check the phone's network."
    if lost:
        return f"{name} cannot be reached: {body.strip().rstrip('.')}.", ""
    if provider in COMPANIES and broke(text):
        return (f"Your {name} account has no credit left, or it reached its spending limit.",
                f"Add credit on {name}'s website, or use another model.")
    if provider in COMPANIES and (code == 401 or KEY.search(body)):
        return f"{name} does not accept your API key.", f"Check the key in Settings, or make a new one on {name}'s website."
    if provider in COMPANIES and code == 429:
        return f"{name} got too many requests from your account.", "Wait a minute and send the message again."
    if code >= 500:
        return f"{name} has a problem now.", "This is not your phone. Try again in a few minutes." if provider != "phone" else ""
    return f"{name} could not answer.", f"Its reason: {reason(body, status)}"
