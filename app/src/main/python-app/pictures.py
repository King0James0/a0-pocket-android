"""Real pictures (0.3.2, G2): the tool `make_picture`, from Google or OpenAI, with the key the app keeps for pictures
(LiteModel.picturesBy). Without a key the tool is not offered and the model draws with code. Each picture costs the user money at
that company, so the app asks first, in every mode (pocket.py's PAID). The picture is saved in the work folder and the app shows
it, also when the model does not name it in its reply (A0Lite.messages).
"""

import asyncio
import base64
import http.client
import json
import os
import re
import socket
import ssl
from pathlib import Path
from urllib.parse import urlsplit

from core.extensions import Call, after
from extensions import browse, pocket, tools, web
from extensions.tools import Result

KIND, _, URL = os.environ.get("A0POCKET_PICTURES", "").partition(" ")  # the app's LiteModel.Kind.id and its address
COMPANY = {"gemini": "Google", "openai": "OpenAI"}.get(KIND, "")
MODEL = {"gemini": "gemini-nano-banana-3", "openai": "gpt-image-2.6-flare"}.get(KIND, "")
FOLDER = "pictures"  # in the work folder
SENT = {".png": "image/png", ".jpg": "image/jpeg", ".jpeg": "image/jpeg", ".webp": "image/webp"}  # what both companies take
BIG = 14 * 1024 * 1024  # bytes of a picture to change: base64 makes it a third larger, and 20 MB is the most a request takes
MOST = 60 * 1024 * 1024  # bytes of an answer
SECONDS = 300


async def post(path: str, headers: dict[str, str], body: dict) -> dict:
    """The company's answer. Stop ends the request too: a thread that waits for an answer cannot be cancelled, so its line is cut."""
    address = urlsplit(URL.rstrip("/") + path)
    if address.scheme != "https":
        raise web.Refused(pocket.HTTP)
    line = http.client.HTTPSConnection(address.hostname, address.port, timeout=SECONDS, context=ssl.create_default_context())
    stopped = False

    def send() -> tuple[int, bytes]:
        try:
            line.connect()
            if stopped:
                return 0, b""
            line.request("POST", address.path, json.dumps(body), {"Content-Type": "application/json", "User-Agent": "a0pocket", **headers})
            answer = line.getresponse()
            return answer.status, answer.read(MOST + 1)
        finally:
            line.close()

    try:
        status, data = await asyncio.to_thread(send)
    except asyncio.CancelledError:
        stopped = True
        if line.sock:
            try:
                line.sock.shutdown(socket.SHUT_RDWR)
            except OSError:  # it ended by itself
                pass
        raise
    except (OSError, http.client.HTTPException):
        raise web.Refused(f"{COMPANY} could not be reached. Check the phone's network.") from None
    try:
        reply = json.loads(data)
    except ValueError:
        reply = {}
    if status != 200:
        error = reply.get("error") if isinstance(reply, dict) else None
        said = error.get("message") if isinstance(error, dict) else error
        raise web.Refused(f"{COMPANY} did not make the picture: {said or f'it answered {status}.'}")
    return reply


async def google(prompt: str, picture: tuple[str, str] | None) -> tuple[str, str]:
    """(media type, base64) by the Gemini API's `generateContent`, which keeps nothing of the request."""
    parts = [{"text": prompt}] + ([{"inline_data": {"mime_type": picture[0], "data": picture[1]}}] if picture else [])
    reply = await post(f"/models/{MODEL}:generateContent", {"x-goog-api-key": os.environ["A0POCKET_PICTURE_KEY"]},
                       {"contents": [{"role": "user", "parts": parts}]})
    candidate = (reply.get("candidates") or [{}])[0]
    words = ""
    for part in reversed((candidate.get("content") or {}).get("parts") or []):  # the last picture is the finished one
        if part.get("thought"):
            continue
        if data := part.get("inlineData"):
            return data.get("mimeType", "image/png"), data["data"]
        words = part.get("text") or words
    refused = (reply.get("promptFeedback") or {}).get("blockReason")
    raise web.Refused(f"Google did not make the picture: {candidate.get('finishMessage') or words or refused or candidate.get('finishReason') or 'it gave no reason.'}")


async def openai(prompt: str, picture: tuple[str, str] | None) -> tuple[str, str]:
    """(media type, base64) by the Image API; `store` false: OpenAI does not keep a changed picture for later requests."""
    body = {"model": MODEL, "prompt": prompt}
    if picture:
        body |= {"images": [{"image_url": f"data:{picture[0]};base64,{picture[1]}"}], "store": False}
    reply = await post("/images/edits" if picture else "/images/generations", {"Authorization": f"Bearer {os.environ['A0POCKET_PICTURE_KEY']}"}, body)
    data = (reply.get("data") or [{}])[0].get("b64_json")
    if not data:
        raise web.Refused("OpenAI did not make the picture: it gave no reason.")
    return f"image/{reply.get('output_format') or 'png'}", data


def given(name: str) -> tuple[str, str]:
    """(media type, base64) of a picture in the work folder, and of no other file of the phone (house rule 35)."""
    folder = Path.cwd().resolve()
    path = (folder / name).resolve()
    if not path.is_relative_to(folder) or not path.is_file():
        raise web.Refused(f"There is no picture {name} in the work folder.")
    if path.suffix.lower() not in SENT:
        raise web.Refused("Only a PNG, JPEG or WebP picture can be changed.")
    if path.stat().st_size > BIG:
        raise web.Refused("This picture is too large to change.")
    return SENT[path.suffix.lower()], base64.b64encode(path.read_bytes()).decode()


async def make_picture(prompt: str, change: str = "") -> str | Result:
    try:
        picture = await asyncio.to_thread(given, change) if change else None
        kind, data = await (google if KIND == "gemini" else openai)(prompt, picture)
        if kind not in web.PICTURES:
            raise web.Refused(f"{COMPANY} sent a file of a kind that cannot be shown.")
        name = "-".join(re.findall(r"\w+", prompt)[:6]) or "picture"
        path = await asyncio.to_thread(lambda: browse.save(name, web.PICTURES[kind], base64.b64decode(data), FOLDER))
    except web.Refused as e:
        pocket.emit("error", text=str(e))  # the user paid or wanted to: the sentence shows, whatever the model makes of it
        return Result(str(e), False)
    return f"The picture is saved as {path.relative_to(Path.cwd())}. The chat shows it."  # A0Lite.MADE reads this line


MAKE = tools.Tool(
    "make_picture",
    "Make a real picture from a description, or change a picture that is in the work folder. The user is asked first, because it "
    "costs money. The chat shows the picture.",
    {
        "type": "object",
        "properties": {
            "prompt": {"type": "string", "description": "What the picture shows and its style, or what to change"},
            "change": {"type": "string", "description": "Only to change a picture: its path in the work folder"},
        },
        "required": ["prompt"],
    },
    make_picture,
)
if COMPANY:
    pocket.PAID["make_picture"] = COMPANY


@pocket.on(after, "extensions.tools.list_tools")
def offered(call: Call) -> None:
    if COMPANY:
        call.result["make_picture"] = MAKE
