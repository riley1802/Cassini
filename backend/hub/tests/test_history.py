"""chat.history: older messages for the app's scroll-up."""

import json
import uuid
from datetime import datetime, timedelta, timezone

from tests.test_hub import recv, signed_in
from websockets.asyncio.client import connect

T0 = datetime(2026, 12, 1, 12, 0, tzinfo=timezone.utc)


async def seed(stack, count):
    """`count` messages one minute apart in one chat, oldest first, riley then flint."""
    store = stack.hub.store
    chat_id, _ = await store.ensure_chat()
    ids = []
    for i in range(count):
        author = "riley" if i % 2 == 0 else "flint"
        mid = await store.add_message(chat_id, author, f"message {i}")
        await store.pool.execute(
            "UPDATE messages SET created_at = $2 WHERE id = $1", mid, T0 + timedelta(minutes=i))
        ids.append(mid)
    return chat_id, ids


async def history(ws, **fields):
    await ws.send(json.dumps({"type": "chat.history", **fields}))
    return await recv(ws)


async def test_the_newest_page_comes_first_and_the_rest_follow(stack):
    chat_id, ids = await seed(stack, 5)
    async with signed_in(stack) as ws:
        page = await history(ws, limit=2)
        assert page["type"] == "chat.history"
        assert [m["text"] for m in page["messages"]] == ["message 3", "message 4"]  # oldest first
        assert page["messages"][0]["author"] == "flint" and page["messages"][1]["author"] == "riley"
        assert page["messages"][1]["id"] == str(ids[4]) and page["messages"][1]["chat_id"] == str(chat_id)
        assert page["next"]

        page2 = await history(ws, limit=2, before=page["next"])
        assert [m["text"] for m in page2["messages"]] == ["message 1", "message 2"]
        assert page2["next"]

        page3 = await history(ws, limit=2, before=page2["next"])
        assert [m["text"] for m in page3["messages"]] == ["message 0"]
        assert page3["next"] is None


async def test_before_a_time_leaves_out_what_is_at_or_after_it(stack):
    await seed(stack, 5)
    async with signed_in(stack) as ws:
        # The app's own list starts at message 3, so only 0 to 2 are older.
        page = await history(ws, before=(T0 + timedelta(minutes=3)).isoformat())
        assert [m["text"] for m in page["messages"]] == ["message 0", "message 1", "message 2"]
        assert page["next"] is None


async def test_an_empty_hub_gives_an_empty_page(stack):
    async with signed_in(stack) as ws:
        page = await history(ws)
        assert page["messages"] == [] and page["next"] is None


async def test_the_page_answers_with_the_request_id(stack):
    await seed(stack, 1)
    async with signed_in(stack) as ws:
        page = await history(ws, id="h-1")
        assert page["id"] == "h-1"


async def test_bad_requests_are_refused_and_nothing_is_sent(stack):
    await seed(stack, 2)
    async with signed_in(stack) as ws:
        for bad in ({"limit": 0}, {"limit": 101}, {"limit": "5"}, {"limit": True},
                    {"before": "yesterday"}, {"before": 5}, {"before": "2026-12-01T12:00:00"},
                    {"before": "2026-12-01T12:00:00Z|not-a-uuid"}):
            ev = await history(ws, **bad)
            assert ev["type"] == "error" and ev["for"] == "chat.history", (bad, ev)
        # still alive afterwards
        assert (await history(ws))["type"] == "chat.history"


async def test_history_needs_sign_in(stack):
    await seed(stack, 1)
    async with connect(stack.url) as ws:
        assert (await recv(ws))["type"] == "ready"
        ev = await history(ws)
        assert ev["type"] == "error" and ev["reason"] == "sign_in_first"
