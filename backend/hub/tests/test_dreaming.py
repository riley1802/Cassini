"""Tests for nightly dreaming (job 4)."""

import asyncio
from datetime import datetime, timezone
import json
import logging

from fastapi import FastAPI
from conftest import free_port, serve
from test_hub import recv, send, signed_in, until


async def test_dream_skips_when_minty_unreachable_or_mxbikes_running(poly_stack, caplog):
    caplog.set_level(logging.INFO, logger="hub.dreaming")
    # 04:05 America/Chicago on 2026-12-18 -> 10:05 UTC
    poly_stack.hub.now = lambda: datetime(2026, 12, 18, 10, 5, tzinfo=timezone.utc)

    # 1) Minty unreachable -> skipped and logged
    poly_stack.flint_server.should_exit = True
    await asyncio.sleep(0.3)
    run1 = await poly_stack.hub.dreamer.tick()
    assert run1 is not None and run1["status"] == "skipped"
    assert "unreachable" in run1["reason"].lower()
    assert "Minty is unreachable" in caplog.text

    # Second tick on the same night does not retry.
    assert await poly_stack.hub.dreamer.tick() is None


async def test_dream_skips_when_mxbikes_open_on_minty(poly_stack, caplog):
    caplog.set_level(logging.INFO, logger="hub.dreaming")
    poly_stack.hub.now = lambda: datetime(2026, 12, 19, 10, 5, tzinfo=timezone.utc)

    status_app = FastAPI()

    @status_app.get("/state.json")
    async def state():
        return {"you": [{"name": "mxbikes.exe", "detail": "running", "from": "~/.local/share/Steam/steamapps/common/MX Bikes"}], "rest": []}

    port = free_port()
    srv, task = await serve(status_app, port)
    try:
        poly_stack.hub.s.minty_status_url = f"http://127.0.0.1:{port}/state.json"
        run = await poly_stack.hub.dreamer.tick()
        assert run is not None and run["status"] == "skipped"
        assert "MX Bikes" in run["reason"]
        assert "MX Bikes is running on Minty" in caplog.text
    finally:
        srv.should_exit = True
        await task


async def test_dream_skips_outside_4am_and_queues_at_background_behind_chat(poly_stack):
    # At 3:55 AM Central -> does not run yet.
    poly_stack.hub.now = lambda: datetime(2026, 12, 20, 9, 55, tzinfo=timezone.utc)
    assert await poly_stack.hub.dreamer.tick() is None

    # At 4:05 AM Central -> queues at BACKGROUND with Qwen3.6 behind a held chat.
    poly_stack.hub.now = lambda: datetime(2026, 12, 20, 10, 5, tzinfo=timezone.utc)
    poly_stack.hub.s.warm_on_sign_in = False
    poly_stack.flint.hold = asyncio.Event()
    poly_stack.flint.turns = [
        {"think": [], "answer": ["Live chat reply."]},
        {"think": [], "answer": ["Dream complete."]},
    ]
    async with signed_in(poly_stack) as ws:
        await send(ws, "live question", mode="smart")  # smart uses qwen4-test
        await recv(ws)
        await until(ws, lambda e: e.get("stage") == "server_up")

        dream_task = asyncio.create_task(poly_stack.hub.dreamer.tick())
        await asyncio.sleep(0.05)

        poly_stack.flint.hold.set()
        await until(ws, lambda e: e["type"] == "chat.reply")
        run = await dream_task

    assert run["status"] == "ran"
    chat_reqs = [r for r in poly_stack.flint.requests if r.get("max_tokens") != 1]
    assert len(chat_reqs) == 2
    assert chat_reqs[0]["model"] == "qwen4-test"
    assert chat_reqs[1]["model"] == "qwen3.6-test"
