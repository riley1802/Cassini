# nix-shell -p "python3.withPackages (ps: [ ps.av ps.websockets ps.httpx ])"
"""Live tap-to-talk check, on the desktop, against the real hub, speech-to-text and voice.

    nix-shell -p "python3.withPackages (ps: [ ps.av ps.websockets ps.httpx ])" --run 'python3 backend/hub/tools/voice-check.py'

The PIN is read from CASSINI_PIN. It is never a command-line argument and it is never printed.

The clip is the voice service saying "What time is it in Canyon, Texas?" as Opus.
The Ogg is split into raw packets. Turn (a) streams them. Turn (b) sends the same
packets as voice.clip, the path the phone uses when the stream drops. Exit 0 only
if both turns come back with "Canyon" in the transcript and a spoken reply whose
last part is marked last.
"""

import asyncio
import base64
import io
import json
import os
import sys
import time

import httpx
import websockets

HUB = os.environ.get("CASSINI_HUB", "ws://127.0.0.1:8093/v1/ws")
TTS = (os.environ.get("CASSINI_TTS_URL") or os.environ.get("JARVIS_TTS_URL", "http://127.0.0.1:8092")).rstrip("/")
PHRASE = "What time is it in Canyon, Texas?"
SKIP = {"flint.state"}


def die(text, code=1):
    print(text, file=sys.stderr)
    raise SystemExit(code)


def opus_packets(ogg: bytes) -> list[bytes]:
    """Raw Opus packets out of an Ogg Opus file. PyAV does the demux; the hub does not."""
    import av

    packets = []
    with av.open(io.BytesIO(ogg), format="ogg") as container:
        for packet in container.demux(audio=0):
            raw = bytes(packet)
            if not raw or raw.startswith(b"OpusHead") or raw.startswith(b"OpusTags"):
                continue
            packets.append(raw)
    if not packets:
        die("the voice service returned no Opus packets")
    return packets


def make_clip() -> list[bytes]:
    health = httpx.get(f"{TTS}/health", timeout=5)
    if health.status_code != 200:
        die(f"the voice service is not ready (HTTP {health.status_code})")
    spoken = httpx.post(
        f"{TTS}/v1/audio/speech",
        json={"input": PHRASE, "response_format": "opus"},
        timeout=180,
    )
    if spoken.status_code != 200 or not spoken.content:
        die(f"the voice service refused the clip (HTTP {spoken.status_code})")
    return opus_packets(spoken.content)


async def recv(ws, timeout):
    deadline = time.monotonic() + timeout
    while True:
        left = deadline - time.monotonic()
        if left <= 0:
            raise TimeoutError
        raw = await asyncio.wait_for(ws.recv(), left)
        if isinstance(raw, bytes):
            continue
        msg = json.loads(raw)
        if msg.get("type") not in SKIP:
            return msg


async def sign_in(ws, pin):
    ready = await recv(ws, 10)
    if ready.get("type") != "ready":
        die(f"the hub did not say ready ({ready.get('type')})")
    # The PIN goes out in this one frame and is not logged.
    await ws.send(json.dumps({"type": "auth.pin", "pin": pin}))
    ok = await recv(ws, 10)
    if ok.get("type") != "auth.ok":
        die(f"sign-in failed ({ok.get('reason', ok.get('type'))})")


async def run_turn(ws, packets, kind):
    """kind is 'stream' or 'clip'. Returns the printed result and whether it passed."""
    client_id = f"voice-check-{kind}-{time.time_ns()}"
    says = []
    final = None
    started = None
    if kind == "stream":
        await ws.send(json.dumps({"type": "voice.start", "client_id": client_id, "mode": "auto"}))
        for packet in packets:
            await ws.send(packet)
        started = time.perf_counter()
        await ws.send(json.dumps({"type": "voice.stop", "client_id": client_id}))
    else:
        started = time.perf_counter()
        await ws.send(json.dumps({
            "type": "voice.clip",
            "client_id": client_id,
            "mode": "auto",
            "packets": [base64.b64encode(p).decode("ascii") for p in packets],
        }))
    deadline = time.monotonic() + 180
    while time.monotonic() < deadline and (final is None or not says or not says[-1].get("last")):
        msg = await recv(ws, max(1.0, deadline - time.monotonic()))
        if msg.get("type") == "voice.final" and msg.get("client_id") == client_id:
            final = msg
        elif msg.get("type") == "voice.say":
            says.append(msg)
        elif msg.get("type") == "voice.error" and msg.get("client_id") in (client_id, None):
            final = msg
            break
    elapsed = time.perf_counter() - started
    text = "" if final is None else final.get("text") or ""
    canyon = "canyon" in text.lower()
    last = bool(says) and says[-1].get("last") is True
    seq_ok = [s.get("seq") for s in says] == list(range(len(says)))
    ok = final is not None and final.get("type") == "voice.final" and canyon and last and seq_ok
    label = "stop_to_final_s" if kind == "stream" else "clip_to_final_s"
    print(f"{kind}")
    print(f"  final: {text!r}")
    print(f"  canyon: {'yes' if canyon else 'no'}")
    print(f"  {label}: {elapsed:.2f}")
    print(f"  voice.say: {len(says)}")
    print(f"  last: {'yes' if last else 'no'}")
    print(f"  pass: {'yes' if ok else 'no'}")
    return ok


async def main():
    pin = os.environ.get("CASSINI_PIN")
    if not pin:
        die("Set CASSINI_PIN in the environment.", 2)
    packets = make_clip()
    print(f"clip: {len(packets)} opus packets")
    async with websockets.connect(HUB, open_timeout=10, max_size=8 * 1024 * 1024) as ws:
        await sign_in(ws, pin)
        stream_ok = await run_turn(ws, packets, "stream")
        clip_ok = await run_turn(ws, packets, "clip")
    raise SystemExit(0 if stream_ok and clip_ok else 1)


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except TimeoutError:
        die("timed out waiting for the hub")
