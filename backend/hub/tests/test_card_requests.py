"""Cards on command (job 9): make_card, the waiting request, feeds then web, Undo, gaming."""

import json
from datetime import datetime, timedelta, timezone

import asyncpg
from fastapi import FastAPI

from conftest import free_port, serve
from fake_freshrss import FakeFreshRSS
from hub import cards, db, tools
from hub.tools import ToolContext
from test_cards import CARD_JSON, _close_ready, _ready_stack, utc_at
from test_hub import recv, signed_in

# 9 AM in Chicago is outside the hourly schedule, so only requests are worked on.
QUIET = utc_at(2026, 12, 19, 9, 0)
HIGH_SCORE_JSON = json.dumps({**json.loads(CARD_JSON), "score": 10})


def model_calls(stack):
    return len([r for r in stack.flint.requests if r.get("max_tokens") != 1])


async def ask_for(stack, topic, chat_id=None):
    ctx = ToolContext(hub=stack.hub, store=stack.hub.store, chat_id=chat_id)
    result = json.loads(await tools.run("make_card", {"topic": topic}, ctx))
    return ctx, result


async def fake_searx(results, unresponsive=None):
    queries = []
    app = FastAPI()

    @app.get("/search")
    async def search(q: str = "", format: str = ""):
        queries.append(q)
        out = {"results": results}
        if unresponsive:
            out["unresponsive_engines"] = unresponsive
        return out

    crawls = []
    crawl = FastAPI()

    @crawl.post("/crawl")
    async def crawl_page():
        crawls.append(1)
        return {"results": []}

    sp, cp = free_port(), free_port()
    s1 = await serve(app, sp)
    s2 = await serve(crawl, cp)
    return sp, cp, queries, crawls, [s1, s2]


async def stop(servers):
    for server, task in servers:
        server.should_exit = True
        await task


async def test_migration_15_lets_command_cards_share_a_slot_but_not_hourly_ones(dsn):
    con = await asyncpg.connect(dsn)
    await db.migrate(con)
    assert await con.fetchval("SELECT max(step) FROM schema_steps") == 15
    await con.close()


async def test_make_card_saves_one_waiting_request_with_undo_and_no_model_call(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    try:
        before = model_calls(stack)
        ctx, result = await ask_for(stack, "Rust")
        assert result["ok"] and "NOT written yet" in result["note"]
        assert "Never say it is ready" in result["note"]
        assert ctx.changes and ctx.changes[0]["kind"] == "card.request"
        rows = await stack.hub.store.open_card_requests()
        assert [r["topic"] for r in rows] == ["Rust"] and rows[0]["status"] == "waiting"
        assert model_calls(stack) == before

        _, again = await ask_for(stack, "rust")
        assert again["already_waiting"] is True
        assert len(await stack.hub.store.open_card_requests()) == 1

        _, bad = await ask_for(stack, "the")
        assert "real word" in bad["error"]
    finally:
        await _close_ready(cm, server, task)


async def test_tool_note_says_it_will_wait_for_gaming(dsn):
    stack, cm, server, task = await _ready_stack(dsn, FakeFreshRSS())
    try:
        stack.hub.is_gaming = lambda: True
        _, result = await ask_for(stack, "Rust")
        assert "done gaming" in result["note"]
    finally:
        await _close_ready(cm, server, task)


async def test_feed_hit_makes_a_command_card_with_no_popup_and_a_ready_message(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    try:
        stack.flint.answer = [HIGH_SCORE_JSON]
        chat_id, _ = await stack.hub.store.ensure_chat(mode="auto")
        async with signed_in(stack) as ws:
            _, result = await ask_for(stack, "backup fixes", chat_id=chat_id)
            assert result["ok"]
            made = await stack.hub.cards.tick(now=QUIET)
            assert len(made) == 1
            card = made[0]
            assert card["origin"] == "command" and card["slot_label"] == cards.COMMAND_LABEL
            assert card["topic"] == "backup fixes" and card["status"] == "active"
            assert card["score"] == 10

            new = await recv(ws)
            assert new["type"] == "cards.new" and new["card"]["origin"] == "command"
            ready = await recv(ws)
            assert ready["type"] == "chat.reply" and ready["card_id"] == str(card["id"])
            assert "backup fixes" in ready["text"] and ready["chat_id"] == str(chat_id)

        # A score of 10 would pop up an hourly card; this one must not, nor use the slot.
        day = QUIET.astimezone(db.HEALTH_TZ).date()
        assert await stack.hub.store.card_popup_for_day(day) is None
        assert (await stack.hub.store.get_card(card["id"]))["popped_at"] is None
        req = (await stack.hub.store.get_card_request(result["request_id"]))
        assert req["status"] == "done" and req["card_id"] == card["id"]
        assert fake.read_ids  # the used feed item is marked read, like an hourly card
        assert await stack.hub.store.open_card_requests() == []
    finally:
        await _close_ready(cm, server, task)


async def test_ready_message_survives_in_chat_history_with_its_card(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    try:
        chat_id, _ = await stack.hub.store.ensure_chat(mode="auto")
        await ask_for(stack, "backup fixes", chat_id=chat_id)
        (card,) = await stack.hub.cards.tick(now=QUIET)
        async with signed_in(stack) as ws:
            await ws.send(json.dumps({"type": "chat.history", "limit": 10}))
            history = await recv(ws)
        with_card = [m for m in history["messages"] if m.get("card_id")]
        assert [m["card_id"] for m in with_card] == [str(card["id"])]
        assert all("card_id" not in m for m in history["messages"] if not m.get("card_id"))
    finally:
        await _close_ready(cm, server, task)


async def test_feed_miss_falls_back_to_web_snippets_and_never_reads_pages(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    sp, cp, queries, crawls, servers = await fake_searx([
        {"title": "Rust 2026 edition", "url": "https://example.test/rust", "content": "The 2026 edition lands."},
        {"title": "No snippet", "url": "https://example.test/blank", "content": ""},
    ])
    try:
        stack.hub.s.searxng_url = f"http://127.0.0.1:{sp}"
        stack.hub.s.crawl4ai_url = f"http://127.0.0.1:{cp}"
        await ask_for(stack, "Rust")
        (card,) = await stack.hub.cards.tick(now=QUIET)
        assert queries == ["Rust"] and crawls == []
        assert card["origin"] == "command"
        sources = card["source_items"]
        assert isinstance(sources, str) and json.loads(sources) or sources
        src = (json.loads(sources) if isinstance(sources, str) else sources)[0]
        assert src["feed"] == cards.WEB_FEED_LABEL
        assert src["url"] == "https://example.test/rust"
        assert src["text"] == "The 2026 edition lands."
        assert fake.read_ids == []  # nothing in FreshRSS to mark
    finally:
        await stop(servers)
        await _close_ready(cm, server, task)


async def test_nothing_anywhere_ends_the_request_with_an_honest_message(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    sp, cp, queries, crawls, servers = await fake_searx([])
    try:
        stack.hub.s.searxng_url = f"http://127.0.0.1:{sp}"
        chat_id, _ = await stack.hub.store.ensure_chat(mode="auto")
        _, result = await ask_for(stack, "Rust", chat_id=chat_id)
        before = model_calls(stack)
        async with signed_in(stack) as ws:
            assert await stack.hub.cards.tick(now=QUIET) == []
            msg = await recv(ws)
        assert msg["type"] == "chat.reply" and "card_id" not in msg
        assert "couldn't make a card about Rust" in msg["text"]
        assert model_calls(stack) == before
        req = await stack.hub.store.get_card_request(result["request_id"])
        assert req["status"] == "empty"
    finally:
        await stop(servers)
        await _close_ready(cm, server, task)


def test_a_topic_word_the_writer_would_never_see_does_not_count():
    words = cards.topic_words("Linux")
    buried = {"title": "A big model on one chip", "feed": "Tom", "text": "x " * 500 + "Linux"}
    seen = {"title": "A big model on one chip", "feed": "Tom", "text": "It runs on Linux."}
    titled = {"title": "Linux 7.1 is out", "feed": "Tom", "text": "Notes."}
    assert not cards.item_matches_topic(buried, words)
    assert cards.topic_matches([buried, seen, titled], words) == [titled, seen]


async def test_an_asked_for_card_tells_the_writer_not_to_invent_the_link(dsn):
    stack, cm, server, task = await _ready_stack(dsn, FakeFreshRSS())
    try:
        await ask_for(stack, "backup fixes")
        await stack.hub.cards.tick(now=QUIET)
        asked = [r for r in stack.flint.requests if r.get("max_tokens") != 1][-1]
        prompt = asked["messages"][-1]["content"]
        assert "Riley asked for a card about 'backup fixes'" in prompt
        assert "[0] title: A new self-host release" in prompt
    finally:
        await _close_ready(cm, server, task)


async def test_blocked_web_search_is_named_in_the_message_and_the_tool(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    sp, cp, queries, crawls, servers = await fake_searx(
        [], unresponsive=[["brave", "Suspended: too many requests"], ["duckduckgo", "CAPTCHA"]],
    )
    try:
        stack.hub.s.searxng_url = f"http://127.0.0.1:{sp}"
        ctx = ToolContext(hub=stack.hub, store=stack.hub.store)
        raw = json.loads(await tools.run("web_search", {"query": "Rust", "read_top": 0}, ctx))
        assert raw["results"] == []
        assert raw["unresponsive_engines"] == ["brave: Suspended: too many requests", "duckduckgo: CAPTCHA"]

        chat_id, _ = await stack.hub.store.ensure_chat(mode="auto")
        _, result = await ask_for(stack, "Rust", chat_id=chat_id)
        before = model_calls(stack)
        async with signed_in(stack) as ws:
            assert await stack.hub.cards.tick(now=QUIET) == []
            msg = await recv(ws)
        assert "web search is blocked" in msg["text"] and "unread feeds" in msg["text"]
        assert model_calls(stack) == before
        assert (await stack.hub.store.get_card_request(result["request_id"]))["status"] == "empty"
    finally:
        await stop(servers)
        await _close_ready(cm, server, task)


async def test_freshrss_not_set_up_still_uses_the_web(dsn):
    from conftest import MODE_MODELS, _stack

    sp, cp, queries, crawls, servers = await fake_searx([
        {"title": "Rust 2026 edition", "url": "https://example.test/rust", "content": "The 2026 edition lands."},
    ])
    try:
        env = {"CASSINI_MODE_MODELS": MODE_MODELS, "CASSINI_CARDS_WATCH_EVERY": "0",
               "CASSINI_SEARXNG_URL": f"http://127.0.0.1:{sp}"}
        async with _stack(dsn, env, polystrata=True) as stack:
            stack.flint.loaded = "qwen3.6-test"
            stack.flint.think = []
            stack.flint.answer = [CARD_JSON]
            assert not stack.hub.freshrss.configured()
            await ask_for(stack, "Rust")
            (card,) = await stack.hub.cards.tick(now=QUIET)
            assert card["origin"] == "command"
    finally:
        await stop(servers)


async def test_gaming_means_zero_model_calls_and_the_request_keeps_waiting(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    try:
        _, result = await ask_for(stack, "backup fixes")
        stack.hub.is_gaming = lambda: True
        before = model_calls(stack)
        for minute in range(3):
            assert await stack.hub.cards.tick(now=QUIET + timedelta(minutes=minute)) == []
        assert model_calls(stack) == before
        assert (await stack.hub.store.get_card_request(result["request_id"]))["status"] == "waiting"

        stack.hub.is_gaming = lambda: False
        made = await stack.hub.cards.tick(now=QUIET + timedelta(minutes=10))
        assert len(made) == 1 and model_calls(stack) == before + 1
    finally:
        await _close_ready(cm, server, task)


async def test_another_model_loaded_keeps_the_request_waiting(dsn):
    stack, cm, server, task = await _ready_stack(dsn, FakeFreshRSS())
    try:
        await ask_for(stack, "backup fixes")
        stack.flint.loaded = "some-other-model"
        before = model_calls(stack)
        assert await stack.hub.cards.tick(now=QUIET) == []
        assert model_calls(stack) == before
        assert len(await stack.hub.store.open_card_requests()) == 1
    finally:
        await _close_ready(cm, server, task)


async def test_after_twelve_hours_it_gives_up_and_says_so(dsn):
    stack, cm, server, task = await _ready_stack(dsn, FakeFreshRSS())
    try:
        chat_id, _ = await stack.hub.store.ensure_chat(mode="auto")
        _, result = await ask_for(stack, "backup fixes", chat_id=chat_id)
        started = utc_at(2026, 12, 19, 20, 0)
        await stack.hub.store.pool.execute(
            "UPDATE card_requests SET created_at = $2 WHERE id = $1",
            await _uuid(result["request_id"]), started,
        )
        stack.hub.is_gaming = lambda: True
        before = model_calls(stack)
        async with signed_in(stack) as ws:
            # 11 h 59 min later: still waiting, no message.
            assert await stack.hub.cards.tick(now=started + timedelta(hours=11, minutes=59)) == []
            assert (await stack.hub.store.get_card_request(result["request_id"]))["status"] == "waiting"
            await stack.hub.cards.tick(now=started + timedelta(hours=12, minutes=1))
            msg = await recv(ws)
        assert "stopped trying" in msg["text"] and "backup fixes" in msg["text"]
        assert (await stack.hub.store.get_card_request(result["request_id"]))["status"] == "gave_up"
        assert model_calls(stack) == before
        assert await stack.hub.store.open_card_requests() == []
    finally:
        await _close_ready(cm, server, task)


async def _uuid(value):
    import uuid
    return uuid.UUID(value)


async def test_undo_cancels_a_waiting_request(dsn):
    stack, cm, server, task = await _ready_stack(dsn, FakeFreshRSS())
    try:
        ctx, result = await ask_for(stack, "backup fixes")
        await tools.undo(ctx.changes[0]["id"], stack.hub, stack.hub.store)
        assert (await stack.hub.store.get_card_request(result["request_id"]))["status"] == "cancelled"
        before = model_calls(stack)
        assert await stack.hub.cards.tick(now=QUIET) == []
        assert model_calls(stack) == before
    finally:
        await _close_ready(cm, server, task)


async def test_undo_archives_a_card_that_was_already_written(dsn):
    stack, cm, server, task = await _ready_stack(dsn, FakeFreshRSS())
    try:
        ctx, result = await ask_for(stack, "backup fixes")
        (card,) = await stack.hub.cards.tick(now=QUIET)
        async with signed_in(stack) as ws:
            await tools.undo(ctx.changes[0]["id"], stack.hub, stack.hub.store)
            changed = await recv(ws)
        assert changed["type"] == "cards.changed" and changed["card"]["status"] == "archived"
        assert (await stack.hub.store.get_card(card["id"]))["status"] == "archived"
        assert await stack.hub.store.list_active_cards() == []
        # Archived, never deleted.
        assert await stack.hub.store.get_card(card["id"]) is not None
    finally:
        await _close_ready(cm, server, task)


async def test_undo_while_the_card_is_being_written_leaves_it_archived_and_quiet(dsn):
    stack, cm, server, task = await _ready_stack(dsn, FakeFreshRSS())
    try:
        chat_id, _ = await stack.hub.store.ensure_chat(mode="auto")
        ctx, result = await ask_for(stack, "backup fixes", chat_id=chat_id)
        original = cards._write_requested_card

        async def undo_midway(hub, req, now_utc, local_now):
            out = await original(hub, req, now_utc, local_now)
            await tools.undo(ctx.changes[0]["id"], hub, hub.store)
            return out

        cards._write_requested_card = undo_midway
        try:
            async with signed_in(stack) as ws:
                made = await stack.hub.cards.tick(now=QUIET)
                await ws.send(json.dumps({"type": "cards.list"}))
                listed = await recv(ws)  # first event: nothing was announced before this
        finally:
            cards._write_requested_card = original
        assert made == []
        assert listed["type"] == "cards" and listed["items"] == []
        req = await stack.hub.store.get_card_request(result["request_id"])
        assert req["status"] == "cancelled" and req["card_id"] is None
        archived = await stack.hub.store.list_archived_cards()
        assert [r["origin"] for r in archived] == ["command"]
    finally:
        await _close_ready(cm, server, task)


async def test_command_cards_do_not_take_an_hourly_slot(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    try:
        at = utc_at(2026, 12, 19, 14, 5)
        second = dict(fake.items[0])
        second.update({
            "id": "tag:google.com,2005:reader/item/2",
            "title": "Another backup tool",
            "canonical": [{"href": "https://example.test/two"}],
            "summary": {"content": "More backup fixes, in a different tool."},
        })
        fake.items.append(second)
        await ask_for(stack, "backup fixes")
        made = await stack.hub.cards.tick(now=at)
        origins = sorted(r["origin"] for r in made)
        assert origins == ["command", "hourly"]
        day = at.astimezone(db.HEALTH_TZ).date()
        slot = await stack.hub.store.get_card_slot(day, 14)
        assert slot["origin"] == "hourly"
    finally:
        await _close_ready(cm, server, task)


async def test_two_command_cards_can_share_a_day_and_hour(dsn):
    stack, cm, server, task = await _ready_stack(dsn, FakeFreshRSS())
    try:
        store = stack.hub.store
        day = QUIET.astimezone(db.HEALTH_TZ).date()
        for n in range(2):
            await store.add_card(
                day=day, slot_hour=9, slot_label="On request", topic=f"t{n}", title="t",
                summary="s", source_items=[], origin="command",
            )
        await store.add_card(day=day, slot_hour=9, slot_label="9 AM", topic="x", title="t",
                             summary="s", source_items=[])
        try:
            await store.add_card(day=day, slot_hour=9, slot_label="9 AM", topic="x", title="t",
                                 summary="s", source_items=[])
            raised = False
        except asyncpg.UniqueViolationError:
            raised = True
        assert raised
    finally:
        await _close_ready(cm, server, task)


async def test_in_a_real_chat_turn_the_tool_returns_at_once_and_the_card_comes_after(dsn):
    stack, cm, server, task = await _ready_stack(dsn, FakeFreshRSS())
    try:
        from test_hub import send, until

        async with signed_in(stack) as ws:
            stack.flint.turns = [
                {"think": [], "answer": [], "tool_calls": [{
                    "id": "c_card", "type": "function",
                    "function": {"name": "make_card", "arguments": json.dumps({"topic": "backup fixes"})},
                }]},
                {"think": [], "answer": ["On it. It will show in your Cards tab."]},
            ]
            await send(ws, "make me a card about backup fixes", mode="auto")
            await recv(ws)
            events = await until(ws, lambda e: e["type"] == "chat.reply")
            reply = events[-1]
            assert reply["changes"][0]["kind"] == "card.request"
            assert len(await stack.hub.store.open_card_requests()) == 1
            stack.flint.turns = []
            stack.flint.answer = [CARD_JSON]
            made = await stack.hub.cards.tick(now=QUIET)
            assert len(made) == 1
    finally:
        await _close_ready(cm, server, task)
