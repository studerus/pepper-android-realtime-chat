"""Compare Gemini 4 Live video at 1 FPS, without a camera, microphone or tools.

Run from the repo root with Python 3.11+, Pillow and websockets >= 14.
Makes two paid Live connections per block. Results contain API usage, not media.
"""
import argparse
import asyncio
import base64
import io
import json
import os
import sys
from pathlib import Path

from PIL import Image, ImageDraw
from websockets.asyncio.client import connect

URL = ("wss://generativelanguage.googleapis.com/ws/"
       "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent")


def api_key():
    key = os.getenv("GEMINI_API_KEY") or os.getenv("GOOGLE_API_KEY")
    if not key:
        for line in Path("local.properties").read_text(encoding="utf-8").splitlines():
            name, _, value = line.partition("=")
            if name.strip() == "GOOGLE_API_KEY":
                key = value.strip()
                break
    if not key:
        raise ValueError("Configure GEMINI_API_KEY or GOOGLE_API_KEY")
    return key


def frame(second):
    # A tabletop alternates between stillness and objects appearing or moving.
    image = Image.new("RGB", (512, 384), "#dee4e7")
    draw = ImageDraw.Draw(image)
    draw.rectangle((0, 178, 512, 384), fill="#b28c69")
    phase = second % 120
    if 30 <= phase < 100:
        x = 90 + min(phase - 30, 15) * 8
        draw.ellipse((x, 205, x + 54, 259), fill="#cd2639")
    if 65 <= phase < 110:
        draw.rectangle((315, 220, 380, 276), fill="#245ac1")
    data = io.BytesIO()
    image.save(data, "JPEG", quality=70)
    return base64.b64encode(data.getvalue()).decode("ascii")


async def run_arm(ws, proactive, seconds, offset, result, barrier):
    setup = {
        "model": "models/gemini-4-live",
        "generationConfig": {"responseModalities": ["AUDIO"],
                             "thinkingConfig": {"thinkingLevel": "MINIMAL"}},
        "contextWindowCompression": {"slidingWindow": {}},
        "systemInstruction": {"parts": [{"text": "You are Pepper. Briefly mention meaningful "
                                                 "visual changes when helpful. Avoid repeating yourself."}]},
    }
    if proactive:
        setup["proactivity"] = {"proactiveVideo": True}
    await ws.send(json.dumps({"setup": setup}))
    ack = json.loads(await asyncio.wait_for(ws.recv(), 20))
    if "setupComplete" not in ack:
        raise RuntimeError(f"Setup rejected: {ack.get('error', {}).get('message', 'no setupComplete')}")
    await barrier.wait()
    clock = asyncio.get_running_loop()
    start = clock.time()
    phase = "stream"
    probe_done = asyncio.Event()

    async def receive():
        async for raw in ws:
            message = json.loads(raw)
            if "error" in message:
                raise RuntimeError(message["error"].get("message", "Gemini error"))
            if "usageMetadata" in message:
                result["usage"].append({"sec": round(clock.time() - start, 2), "phase": phase,
                                        "metadata": message["usageMetadata"]})
            content = message.get("serverContent", {})
            for part in content.get("modelTurn", {}).get("parts", []):
                audio = part.get("inlineData", {})
                if audio.get("mimeType", "").startswith("audio/"):
                    result["audioBytes"][phase] += len(base64.b64decode(audio["data"]))
            if content.get("turnComplete"):
                result["turnEnds"][phase] += 1
                if phase == "probe":
                    probe_done.set()
        raise RuntimeError("Connection closed before measurement finished")

    async with asyncio.TaskGroup() as group:
        receiver = group.create_task(receive())
        for i in range(seconds):
            await asyncio.sleep(max(0, start + i - clock.time()))
            await ws.send(json.dumps({"realtimeInput": {"video": {
                "mimeType": "image/jpeg", "data": frame(offset + i)}}}))
            result["frames"] += 1
        await asyncio.sleep(max(0, start + seconds + 5 - clock.time()))
        # Silent sessions may not emit any usage until generation. Label this identical
        # final probe explicitly; its answer isn't a spontaneous video response.
        phase = "probe"
        await ws.send(json.dumps({"clientContent": {"turns": [{"role": "user", "parts": [
            {"text": "End of test. Say only OK."}]}], "turnComplete": True}}))
        await asyncio.wait_for(probe_done.wait(), 30)
        await asyncio.sleep(3)
        receiver.cancel()
    if not result["usage"]:
        raise RuntimeError("No API usage metadata received")
    result["complete"] = True


async def main(args, key, results):
    for block in range(args.blocks):
        barrier = asyncio.Barrier(2)

        async def measure(proactive):
            result = {"block": block + 1, "proactive": proactive, "complete": False, "frames": 0,
                      "audioBytes": {"stream": 0, "probe": 0}, "turnEnds": {"stream": 0, "probe": 0},
                      "usage": []}
            results.append(result)
            async with connect(URL, additional_headers={"x-goog-api-key": key},
                               open_timeout=20, close_timeout=4, max_size=8_000_000) as ws:
                await run_arm(ws, proactive, args.seconds, block * args.seconds, result, barrier)
            print(f"Block {block + 1}, proactive={proactive}: {result['frames']} frames, "
                  f"{len(result['usage'])} usage reports", flush=True)

        async with asyncio.TaskGroup() as group:
            for enabled in (False, True):
                group.create_task(measure(enabled))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--seconds", type=int, default=300, choices=range(1, 301), metavar="1..300")
    parser.add_argument("--blocks", type=int, default=2, choices=(1, 2))
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    results = []
    key = api_key()
    try:
        asyncio.run(main(args, key, results))
    except BaseExceptionGroup as group:
        # Connection or API errors may echo credentials; never expose the key.
        def reasons(exc):
            if isinstance(exc, BaseExceptionGroup):
                return "; ".join(reasons(child) for child in exc.exceptions)
            return f"{type(exc).__name__}: {exc}".replace(key, "[redacted]")
        sys.exit(reasons(group))
    finally:
        args.output.write_text(json.dumps(results, indent=2), encoding="utf-8")
