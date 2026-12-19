import asyncio
import contextlib
import json
import time
import uuid

import asyncpg
import httpx
from websockets.asyncio.client import connect


async def recv(ws, timeout=5.0):
    """The next event, skipping flint.state, which the watcher can send at any time."""
    while True:
        ev = json.loads(await asyncio.wait_for(ws.recv(), timeout))
        if ev.get("type") != "flint.state":
            return ev


async def until(ws, pred, timeout=10.0):
    """Every event up to and including the first that matches pred."""
    seen = []
    deadline = time.monotonic() + timeout
    while True:
        ev = await recv(ws, max(0.05, deadline - time.monotonic()))
        seen.append(ev)
        if pred(ev):
            return seen


def stages(events, mid):
    return [e["stage"] for e in events if e["type"] == "flint.stage" and e["message_id"] == mid]


@contextlib.asynccontextmanager
async def signed_in(stack):
    """A connection that has signed in with the PIN."""
    async with connect(stack.url) as ws:
        assert (await recv(ws))["type"] == "ready"
        await ws.send(json.dumps({"type": "auth.pin", "pin": stack.pin}))
        ok = await recv(ws)
        assert ok["type"] == "auth.ok" and ok["method"] == "pin", ok
        yield ws


async def send(ws, text, mode=None, chat_id=None):
    msg = {"type": "chat.send", "client_id": str(uuid.uuid4()), "text": text}
    if mode:
        msg["mode"] = mode
    if chat_id:
        msg["chat_id"] = chat_id
    await ws.send(json.dumps(msg))
    return msg


# ------------------------------------------------------------ connect


async def test_ready_on_connect_well_under_200ms(stack):
    times = []
    for _ in range(5):
        t0 = time.perf_counter()
        async with connect(stack.url) as ws:
            ready = await recv(ws)
            times.append((time.perf_counter() - t0) * 1000)
        assert ready["type"] == "ready" and ready["hub"] == "ok"
    # Loopback only; over Tailscale add the network round trips.
    assert min(times) < 200, times


async def test_ready_reports_flint_state(stack):
    stack.flint.state = "asleep"
    await asyncio.sleep(0.5)  # the watcher polls every 0.2 s in tests
    async with connect(stack.url) as ws:
        assert (await recv(ws))["flint"] == "asleep"


async def test_health(stack):
    async with httpx.AsyncClient(trust_env=False) as c:
        r = await c.get(stack.http + "/v1/health")
    assert r.status_code == 200 and r.json()["status"] == "ok"


# ------------------------------------------------------------ Flint stages


async def test_flint_asleep_shows_every_stage_in_order(stack):
    stack.flint.state = "asleep"
    async with signed_in(stack) as ws:
        await send(ws, "anything", mode="flint")
        ack = await recv(ws)
        assert ack["type"] == "chat.ack" and ack["route"] == "flint" and ack["route_by"] == "riley"
        events = await until(ws, lambda e: e["type"] == "chat.reply")
    mid = ack["message_id"]
    assert stages(events, mid) == ["starting", "server_up", "loading", "ready", "thinking", "writing"]
    reply = events[-1]
    assert reply["text"] == "Hello from Flint." and reply["author"] == "flint"
    deltas = "".join(e["text"] for e in events if e["type"] == "chat.delta")
    assert deltas == "Hello from Flint."
    # Flint's reasoning is not passed on.
    assert not any("think." in json.dumps(e) for e in events)
    # No max_tokens cap is sent.
    assert "max_tokens" not in stack.flint.requests[-1]


async def test_flint_loaded_skips_loading(stack):
    async with signed_in(stack) as ws:
        await send(ws, "anything", mode="flint")
        ack = await recv(ws)
        events = await until(ws, lambda e: e["type"] == "chat.reply")
    assert stages(events, ack["message_id"]) == ["starting", "server_up", "ready", "thinking", "writing"]


async def test_flint_unreachable_says_so_and_stops(stack):
    stack.flint_server.should_exit = True
    await asyncio.sleep(0.3)
    async with signed_in(stack) as ws:
        await send(ws, "anything", mode="flint")
        ack = await recv(ws)
        events = await until(ws, lambda e: e["type"] == "chat.error", timeout=8)
    assert stages(events, ack["message_id"]) == ["starting"]
    assert "didn't answer" in events[-1]["text"]


async def test_second_chat_is_queued_youre_next(stack):
    stack.flint.hold = asyncio.Event()
    async with signed_in(stack) as ws:
        await send(ws, "first", mode="flint")
        first = await recv(ws)
        await until(ws, lambda e: e.get("stage") == "server_up")
        await send(ws, "second", mode="flint")
        events = await until(ws, lambda e: e["type"] == "chat.ack")
        second = events[-1]
        events = await until(ws, lambda e: e.get("stage") == "queued"
                             and e["message_id"] == second["message_id"])
        assert events[-1]["position"] == 1
        stack.flint.hold.set()
        events = await until(ws, lambda e: e["type"] == "chat.reply"
                             and e["reply_to"] == second["message_id"], timeout=10)
    assert stages(events, second["message_id"])[-1] == "writing"
    # The first chat finished first.
    replies = [e for e in events if e["type"] == "chat.reply"]
    assert replies[0]["reply_to"] == first["message_id"]


async def test_flint_gets_the_whole_chat(stack):
    async with signed_in(stack) as ws:
        await send(ws, "one", mode="flint")
        ack = await recv(ws)
        await until(ws, lambda e: e["type"] == "chat.reply")
        await send(ws, "two", chat_id=ack["chat_id"])
        await until(ws, lambda e: e["type"] == "chat.reply")
    sent = stack.flint.requests[-1]["messages"]
    assert sent[0]["role"] == "system"
    roles = [(m["role"], m["content"]) for m in sent[1:]]
    assert roles[0] == ("user", "one")
    assert roles[1] == ("assistant", "Hello from Flint.")
    assert roles[2][0] == "user"
    assert roles[2][1].startswith("[Current time:")
    assert roles[2][1].endswith("\ntwo")


async def test_flint_gets_only_the_newest_40_messages(stack):
    from datetime import datetime, timedelta, timezone

    store = stack.hub.store
    chat_id, _ = await store.ensure_chat(mode="flint")
    t0 = datetime(2026, 12, 1, 12, 0, tzinfo=timezone.utc)
    for i in range(99):
        author = "riley" if i % 2 == 0 else "flint"
        mid = await store.add_message(chat_id, author, f"msg {i}")
        await store.pool.execute(
            "UPDATE messages SET created_at = $2 WHERE id = $1", mid, t0 + timedelta(minutes=i)
        )

    async with signed_in(stack) as ws:
        await send(ws, "msg 99", mode="flint", chat_id=str(chat_id))
        ack = await recv(ws)
        assert ack["type"] == "chat.ack"
        await until(ws, lambda e: e["type"] == "chat.reply")

    sent = stack.flint.requests[-1]["messages"]
    assert sent[0]["role"] == "system"
    chat_sent = sent[1:]
    assert len(chat_sent) == 40
    contents = [m["content"] for m in chat_sent]
    assert contents[:-1] == [f"msg {i}" for i in range(60, 99)]
    assert contents[-1].startswith("[Current time:")
    assert contents[-1].endswith("\nmsg 99")
    assert [m["role"] for m in chat_sent] == [
        "user" if (i % 2 == 0 or i == 99) else "assistant" for i in range(60, 100)
    ]

    # Asking for history `before` an earlier message stops there (newest 40 up to it).
    target_id = await store.pool.fetchval(
        "SELECT id FROM messages WHERE chat_id = $1 AND text = 'msg 79'", chat_id
    )
    window = await store.history(chat_id, before=target_id)
    assert len(window) == 40
    assert [text for _, text in window] == [f"msg {i}" for i in range(40, 80)]


# ------------------------------------------------------------ per-chat switch


async def test_auto_asks_the_router(stack):
    async with signed_in(stack) as ws:
        await send(ws, "what time is it")
        phone = await recv(ws)
        await send(ws, "a hard question", chat_id=phone["chat_id"])
        flint = await recv(ws)
        await until(ws, lambda e: e["type"] == "chat.reply")
    assert stack.router_calls == ["what time is it", "a hard question"]
    assert (phone["route"], phone["model"], phone["route_by"]) == ("phone", "fast", "router")
    assert (flint["route"], flint["route_by"]) == ("flint", "router")


async def test_fast_and_smart_skip_the_router(stack):
    async with signed_in(stack) as ws:
        await send(ws, "a hard question", mode="smart")
        smart = await recv(ws)
        await send(ws, "a hard question", mode="fast", chat_id=smart["chat_id"])
        fast = await recv(ws)
    assert stack.router_calls == []
    assert (smart["route"], smart["model"]) == ("phone", "smart")
    assert (fast["route"], fast["model"]) == ("phone", "fast")


async def test_mode_is_remembered_per_chat(stack):
    async with signed_in(stack) as ws:
        await send(ws, "hi", mode="smart")
        a = await recv(ws)
        await send(ws, "again", chat_id=a["chat_id"])  # no mode: the chat's own
        b = await recv(ws)
        await send(ws, "other chat")  # new chat: Auto
        c = await recv(ws)
        await ws.send(json.dumps({"type": "chat.mode", "chat_id": a["chat_id"], "mode": "flint"}))
        changed = await recv(ws)
        await send(ws, "after switch", chat_id=a["chat_id"])
        d = await recv(ws)
        await until(ws, lambda e: e["type"] == "chat.reply")
    assert b["model"] == "smart" and b["route_by"] == "riley"
    assert c["route_by"] == "router"
    assert changed == {"type": "chat.mode", "chat_id": a["chat_id"], "mode": "flint"}
    assert d["route"] == "flint"


async def test_router_down_tells_riley_to_pick(stack):
    stack.hub.s.router_url = "http://127.0.0.1:9"
    async with signed_in(stack) as ws:
        await send(ws, "hello")
        err = await recv(ws)
    assert err["type"] == "chat.error" and "Fast, Smart or Flint" in err["text"]


# ------------------------------------------------------------ phone answers


async def test_phone_reply_is_stored_and_shared(stack):
    async with signed_in(stack) as phone, signed_in(stack) as other:
        await send(phone, "hi", mode="fast")
        ack = await recv(phone)
        seen = await recv(other)
        assert seen["type"] == "chat.message" and seen["text"] == "hi"
        await phone.send(json.dumps({"type": "phone.reply", "reply_to": ack["message_id"],
                                     "model": "fast", "text": "Hey Riley."}))
        r1 = await recv(phone)
        r2 = await recv(other)
    assert r1 == r2 and r1["author"] == "phone-fast" and r1["text"] == "Hey Riley."
    con = await asyncpg.connect(stack.dsn)
    rows = await con.fetch("SELECT author, text, channel_id FROM messages ORDER BY created_at")
    await con.close()
    assert [tuple(r) for r in rows] == [("riley", "hi", "everything"),
                                        ("phone-fast", "Hey Riley.", "everything")]


async def test_resend_after_reconnect_is_not_doubled(stack):
    async with signed_in(stack) as ws:
        msg = await send(ws, "hi", mode="fast")
        first = await recv(ws)
    async with signed_in(stack) as ws:
        await ws.send(json.dumps(msg))
        again = await recv(ws)
    assert again["duplicate"] is True and again["message_id"] == first["message_id"]


async def test_bad_messages_get_an_error_not_a_hangup(stack):
    async with signed_in(stack) as ws:
        await ws.send(json.dumps({"type": "chat.send", "client_id": "x", "text": "  "}))
        assert (await recv(ws))["type"] == "error"
        await ws.send(json.dumps({"type": "nope"}))
        assert (await recv(ws))["type"] == "error"
        await ws.send(json.dumps({"type": "ping", "t": 1}))
        assert (await recv(ws)) == {"type": "pong", "t": 1}


async def test_migrations_run_once(stack):
    from hub import db

    con = await asyncpg.connect(stack.dsn)
    await db.migrate(con)
    steps = await con.fetchval("SELECT count(*) FROM schema_steps")
    agents = await con.fetchval("SELECT count(*) FROM agents")
    await con.close()
    assert steps == len(db.MIGRATIONS) and agents == len(db.AGENTS)


async def test_flint_not_set_up_says_so(stack):
    stack.hub.flint.base = ""
    async with signed_in(stack) as ws:
        await send(ws, "anything", mode="flint")
        await recv(ws)
        events = await until(ws, lambda e: e["type"] == "chat.error")
    assert "isn't set" in events[-1]["text"]
