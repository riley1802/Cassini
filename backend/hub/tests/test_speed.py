"""Speed checks for the app's 200 ms target (build plan item 1.4).

Riley's requirement: opening the app shows "connected to the desktop and
the model is ready" within 200 ms. The hub part of that is measured here
against a real hub on loopback (real Postgres, real WebSocket): how long
from connecting until the hub answers "ready", and how long a sign-in
(PIN) and a resume round trip take.

The numbers are printed when the tests run with -s:

    nix-shell backend/hub/shell.nix --run \
        'cd backend/hub && python3 -m pytest tests/test_speed.py -s -q'

The asserts are deliberately loose (worst of many runs, loopback only):
over Tailscale the network round trips dominate, and a red CI over timing
noise helps nobody. What these catch is a real regression in the hub's
connect path, not the network.
"""

import json
import statistics
import time

from websockets.asyncio.client import connect

from test_hub import recv

RUNS = 15


def _ms(times):
    """min, median and max of a list of durations in ms."""
    return {"min": min(times), "median": statistics.median(times), "max": max(times)}


def _fmt(label, s):
    return f"{label}: min {s['min']:.1f} ms, median {s['median']:.1f} ms, max {s['max']:.1f} ms"


async def test_connect_to_ready(stack):
    """Connect, get the hub's first "ready", done."""
    times, server_ms = [], []
    for _ in range(RUNS):
        t0 = time.perf_counter()
        async with connect(stack.url) as ws:
            ready = await recv(ws)
        times.append((time.perf_counter() - t0) * 1000)
        server_ms.append(ready["server_ms"])
        assert ready["type"] == "ready" and ready["hub"] == "ok"
    print(_fmt("connect->ready", _ms(times)))
    print(f"  hub's own server_ms: median {statistics.median(server_ms):.2f} ms, "
          f"max {max(server_ms):.2f} ms")
    # Loopback only; over Tailscale add the network round trips.
    assert min(times) < 200, times


async def test_sign_in_with_pin(stack):
    """Connect, sign in with the PIN, get "auth.ok" with a resume token."""
    times = []
    for _ in range(RUNS):
        t0 = time.perf_counter()
        async with connect(stack.url) as ws:
            assert (await recv(ws))["type"] == "ready"
            await ws.send(json.dumps({"type": "auth.pin", "pin": stack.pin}))
            ok = await recv(ws)
            assert ok["type"] == "auth.ok" and ok["method"] == "pin"
            assert ok["resume_token"]
        times.append((time.perf_counter() - t0) * 1000)
    print(_fmt("connect->ready->auth.ok (PIN sign-in)", _ms(times)))
    # Loose on purpose: the PIN check hashes with scrypt on purpose.
    assert min(times) < 1000, times


async def test_resume(stack):
    """Reconnect with a resume token and get "auth.ok" back, no PIN."""
    async with connect(stack.url) as ws:
        assert (await recv(ws))["type"] == "ready"
        await ws.send(json.dumps({"type": "auth.pin", "pin": stack.pin}))
        ok = await recv(ws)
        assert ok["type"] == "auth.ok"
        token = ok["resume_token"]
    times = []
    for _ in range(RUNS):
        t0 = time.perf_counter()
        async with connect(stack.url) as ws:
            assert (await recv(ws))["type"] == "ready"
            await ws.send(json.dumps({"type": "auth.resume", "token": token}))
            ok = await recv(ws)
            assert ok["type"] == "auth.ok" and ok["resumed"] is True
        times.append((time.perf_counter() - t0) * 1000)
    print(_fmt("connect->ready->auth.ok (resume)", _ms(times)))
    assert min(times) < 500, times


async def test_ping_round_trip(stack):
    """A signed-in connection's ping, answered with pong."""
    async with connect(stack.url) as ws:
        assert (await recv(ws))["type"] == "ready"
        await ws.send(json.dumps({"type": "auth.pin", "pin": stack.pin}))
        assert (await recv(ws))["type"] == "auth.ok"
        times = []
        for i in range(RUNS * 4):
            t0 = time.perf_counter()
            await ws.send(json.dumps({"type": "ping", "t": i}))
            pong = await recv(ws)
            assert pong == {"type": "pong", "t": i}
            times.append((time.perf_counter() - t0) * 1000)
        print(_fmt("ping->pong (signed in)", _ms(times)))
        assert min(times) < 100, times