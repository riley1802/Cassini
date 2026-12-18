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


async def test_dream_sends_day_messages_and_files_and_records_dreaming_version(poly_stack):
    store = poly_stack.hub.store
    await store.set_cassini_file("user.md", "Studies computer science.", who="riley", why="init")
    await store.set_cassini_file("soul.md", "Direct and dry wit.", who="riley", why="init")
    await store.set_cassini_file("opinions.md", "[core] Keep replies short.", who="riley", why="init")

    chat_id, _ = await store.ensure_chat(mode="auto")
    old_mid = await store.add_message(chat_id, "riley", "OLD_MESSAGE_SHOULD_NOT_BE_IN_DREAM")
    await store.pool.execute(
        "UPDATE messages SET created_at = $2 WHERE id = $1",
        old_mid,
        datetime(2026, 12, 15, 18, 0, tzinfo=timezone.utc),
    )
    today_mid = await store.add_message(chat_id, "riley", "TODAY_MSG: Dark chrome beats bright themes.")
    await store.pool.execute(
        "UPDATE messages SET created_at = $2 WHERE id = $1",
        today_mid,
        datetime(2026, 12, 20, 18, 0, tzinfo=timezone.utc),
    )

    poly_stack.hub.now = lambda: datetime(2026, 12, 21, 10, 5, tzinfo=timezone.utc)
    poly_stack.flint.turns = [
        {
            "think": [],
            "answer": [],
            "tool_calls": [{
                "id": "c_dream_op",
                "type": "function",
                "function": {
                    "name": "edit_opinion",
                    "arguments": json.dumps({
                        "action": "add",
                        "opinion": "Dark chrome beats bright themes.",
                        "core": True,
                        "why": "Confirmed in today's conversation.",
                    }),
                },
            }],
        },
        {"think": [], "answer": ["Added one opinion about dark chrome."]},
    ]

    run = await poly_stack.hub.dreamer.tick()
    assert run["status"] == "ran"

    req = [r for r in poly_stack.flint.requests if r.get("max_tokens") != 1][0]
    assert req["model"] == "qwen3.6-test"
    assert [t["function"]["name"] for t in req["tools"]] == ["edit_user", "edit_soul", "edit_opinion"]
    sys_msg = req["messages"][0]["content"]
    user_msg = req["messages"][1]["content"]
    assert "Studies computer science." in sys_msg
    assert "Direct and dry wit." in sys_msg
    assert "Keep replies short." in sys_msg
    assert "TODAY_MSG: Dark chrome beats bright themes." in user_msg
    assert "OLD_MESSAGE_SHOULD_NOT_BE_IN_DREAM" not in user_msg

    versions = await store.cassini_file_versions("opinions.md")
    assert versions[0]["who"] == "dreaming"
    assert versions[0]["why"] == "Confirmed in today's conversation."
    assert "[core] Dark chrome beats bright themes." in versions[0]["text"]

    changes = await store.list_tool_changes(dream_run_id=run["id"])
    assert len(changes) == 1
    assert changes[0]["actor"] == "dreaming"
    assert changes[0]["kind"] == "file.edit"


async def test_morning_summary_sent_on_first_app_open_with_undo_per_line(poly_stack):
    store = poly_stack.hub.store
    await store.set_cassini_file("user.md", "Original user.", who="riley", why="init")
    await store.set_cassini_file("opinions.md", "[core] Original opinion.", who="riley", why="init")

    poly_stack.hub.now = lambda: datetime(2026, 12, 22, 10, 5, tzinfo=timezone.utc)
    poly_stack.hub.s.warm_on_sign_in = False
    poly_stack.flint.turns = [
        {
            "think": [],
            "answer": [],
            "tool_calls": [
                {
                    "id": "c_d_user",
                    "type": "function",
                    "function": {
                        "name": "edit_user",
                        "arguments": json.dumps({"text": "Original user.\nPrefers tea.", "why": "mentioned tea"}),
                    },
                },
                {
                    "id": "c_d_op",
                    "type": "function",
                    "function": {
                        "name": "edit_opinion",
                        "arguments": json.dumps({
                            "action": "add",
                            "opinion": "Tea is underrated.",
                            "core": False,
                            "why": "tea chat",
                        }),
                    },
                },
            ],
        },
        {"think": [], "answer": ["Updated user.md and opinions.md."]},
    ]

    run = await poly_stack.hub.dreamer.tick()
    assert run["status"] == "ran"

    # Next time Riley opens the app and signs in, Cassini's first message is the summary.
    async with signed_in(poly_stack) as ws:
        summary = await recv(ws)
        assert summary["type"] == "chat.reply"
        assert summary["reply_to"] is None
        assert summary["author"] == "dreaming"
        assert len(summary["changes"]) == 2
        for ch in summary["changes"]:
            assert ch["summary"] in summary["text"]
            assert ch["undone"] is False

        # Undo the second change (opinions.md) while keeping the first (user.md).
        await ws.send(json.dumps({"type": "tool.undo", "id": summary["changes"][1]["id"]}))
        undone = await recv(ws)
        assert undone["type"] == "tool.undone"

    assert await store.get_cassini_file("user.md") == "Original user.\nPrefers tea."
    assert await store.get_cassini_file("opinions.md") == "[core] Original opinion."

    # Signing in a second time does not resend the already-delivered summary.
    async with signed_in(poly_stack) as ws:
        await ws.send(json.dumps({"type": "ping", "t": 99}))
        assert await recv(ws) == {"type": "pong", "t": 99}


