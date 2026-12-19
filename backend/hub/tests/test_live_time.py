"""Live chat turns carry the current local time on the newest user message only."""

import json
import uuid
from datetime import datetime, timezone

from hub import prompts
from test_hub import recv, send, signed_in, until

CST = datetime(2026, 12, 19, 8, 32, 41, tzinfo=timezone.utc)  # 2:32:41 AM CST
CDT = datetime(2026, 7, 4, 19, 5, 9, tzinfo=timezone.utc)  # 2:05:09 PM CDT
CST_LINE = "[Current time: Saturday, December 19, 2026, 2:32:41 AM CST]"
CDT_LINE = "[Current time: Saturday, July 4, 2026, 2:05:09 PM CDT]"


def test_now_line_formats_a_fixed_cst_datetime():
    assert prompts.now_line(CST) == CST_LINE


def test_now_line_formats_a_fixed_cdt_datetime():
    assert prompts.now_line(CDT) == CDT_LINE


def test_only_the_last_user_message_gets_the_time_line():
    history = [("riley", "older"), ("flint", "reply"), ("riley", "newest")]
    plain = prompts.assemble_messages("SYS", None, None, None, history)
    stamped = prompts.stamp_live_time(plain, now=CST)
    assert stamped[1]["content"] == "older"
    assert stamped[2]["content"] == "reply"
    assert stamped[3]["content"] == f"{CST_LINE}\nnewest"
    assert stamped[3]["role"] == "user"


def test_system_message_is_byte_identical_with_and_without_the_line():
    history = [("riley", "older"), ("flint", "reply"), ("riley", "newest")]
    plain = prompts.assemble_messages(
        "SYS PROMPT", "soul", "- core", "user facts", history,
        extra_sections=[("health.md", "profile")],
    )
    stamped = prompts.stamp_live_time(plain, now=CST)
    assert stamped[0]["content"] == plain[0]["content"]
    assert stamped[0]["content"].encode("utf-8") == plain[0]["content"].encode("utf-8")
    assert CST_LINE not in stamped[0]["content"]


def test_assemble_messages_does_not_stamp_dreaming_turns():
    history = [("riley", "Here are the recent messages")]
    messages = prompts.assemble_messages("SYS", None, None, None, history)
    assert messages[1]["content"] == "Here are the recent messages"
    assert not messages[1]["content"].startswith("[Current time:")


async def test_live_chat_sends_the_time_line_and_does_not_store_it(stack):
    store = stack.hub.store
    async with signed_in(stack) as ws:
        await send(ws, "first turn", mode="flint")
        ack = await recv(ws)
        await until(ws, lambda e: e["type"] == "chat.reply")
        await send(ws, "second turn", chat_id=ack["chat_id"])
        await until(ws, lambda e: e["type"] == "chat.reply")

        sent = stack.flint.requests[-1]["messages"]
        users = [m for m in sent if m["role"] == "user"]
        assert users[0]["content"] == "first turn"
        assert users[-1]["content"].startswith("[Current time:")
        assert users[-1]["content"].endswith("\nsecond turn")
        assert sent[0]["role"] == "system"
        assert "[Current time:" not in sent[0]["content"]

        rows = await store.pool.fetch("SELECT author, text FROM messages ORDER BY created_at, id")
        texts = [r["text"] for r in rows]
        assert "first turn" in texts and "second turn" in texts
        assert all("[Current time:" not in t for t in texts)

        await ws.send(json.dumps({"type": "chat.history", "id": "h-live"}))
        page = await recv(ws)
        assert all("[Current time:" not in m["text"] for m in page["messages"])
        assert [m["text"] for m in page["messages"] if m["author"] == "riley"] == [
            "first turn", "second turn",
        ]

        hits = await store.search("Current time")
        assert hits == []


async def test_health_chat_gets_the_same_time_line(poly_stack):
    async with signed_in(poly_stack) as ws:
        await ws.send(json.dumps({
            "type": "chat.send",
            "client_id": str(uuid.uuid4()),
            "text": "my stomach feels off",
            "mode": "flint",
            "channel": "health",
        }))
        ack = await recv(ws)
        assert ack["type"] == "chat.ack" and ack["channel"] == "health"
        await until(ws, lambda e: e["type"] == "chat.reply")

    sent = poly_stack.flint.requests[-1]["messages"]
    last_user = next(m for m in reversed(sent) if m["role"] == "user")
    assert last_user["content"].startswith("[Current time:")
    assert last_user["content"].endswith("\nmy stomach feels off")
    assert "[Current time:" not in sent[0]["content"]
    stored = await poly_stack.hub.store.pool.fetchval(
        "SELECT text FROM messages WHERE author = 'riley' AND channel_id = 'health'"
    )
    assert stored == "my stomach feels off"


async def test_build_chat_messages_stamps_the_last_user_turn(stack):
    store = stack.hub.store
    history = [("riley", "older"), ("flint", "reply"), ("riley", "newest")]
    soul = await store.get_cassini_file("soul.md")
    opinions = await store.get_cassini_file("opinions.md")
    user = await store.get_cassini_file("user.md")
    plain = prompts.assemble_messages(
        stack.hub.system_prompt,
        soul,
        prompts.core_opinions_block(opinions),
        user,
        history,
    )
    live = await prompts.build_chat_messages(store, stack.hub.system_prompt, history, now=CST)
    assert live[0]["content"] == plain[0]["content"]
    assert live[1]["content"] == "older"
    assert live[2]["content"] == "reply"
    assert live[3]["content"] == f"{CST_LINE}\nnewest"
