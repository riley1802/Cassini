"""Cards schedule, watcher, skip paths, protocol, and migration 13."""

import json
import tempfile
from datetime import datetime, timedelta, timezone
from pathlib import Path
from zoneinfo import ZoneInfo

import asyncpg
import pytest

from conftest import MODE_MODELS, _stack, free_port, serve
from fake_freshrss import FakeFreshRSS
from hub import cards, db
from test_hub import recv, signed_in

CHICAGO = ZoneInfo("America/Chicago")
CARD_JSON = json.dumps({
    "pick_index": 0,
    "title": "Self-host release",
    "summary": "Version 2 is out. It fixes backups. That matters if you self-host.",
    "notable": False,
    "score": 5,
})


def utc_at(year, month, day, hour, minute=0):
    local = datetime(year, month, day, hour, minute, tzinfo=CHICAGO)
    return local.astimezone(timezone.utc)


async def cards_stack(dsn, fake, extra=None):
    port = free_port()
    server, task = await serve(fake.app, port)
    pw = Path(tempfile.mkdtemp()) / "freshrss"
    pw.write_text(fake.password + "\n")
    env = {
        "CASSINI_MODE_MODELS": MODE_MODELS,
        "CASSINI_FRESHRSS_URL": f"http://127.0.0.1:{port}",
        "CASSINI_FRESHRSS_USER": "admin",
        "CASSINI_FRESHRSS_PASSWORD_FILE": str(pw),
        "CASSINI_CARDS_WATCH_EVERY": "0",
        **(extra or {}),
    }
    return server, task, env


def test_schedule_has_fifteen_slots_and_keeps_us_and_national_apart():
    assert len(cards.SCHEDULE) == 15
    assert cards.SCHEDULE[13]["topic"] == "U.S. news"
    assert cards.SCHEDULE[16]["topic"] == "national news"
    assert cards.SCHEDULE[13]["category"] == "U.S. news"
    assert cards.SCHEDULE[16]["category"] == "National news"
    assert cards.SCHEDULE[0]["topic"] == "self-hosting"


def test_midnight_belongs_to_the_day_that_started_at_10am():
    local = datetime(2026, 12, 20, 0, 15, tzinfo=CHICAGO)
    day, hour, spec = cards.slot_for(local)
    assert hour == 0
    assert day.isoformat() == "2026-12-19"
    assert spec["label"] == "12 AM"


def test_dst_days_still_resolve_slot_hours():
    spring = datetime(2026, 3, 8, 10, 5, tzinfo=CHICAGO)
    fall = datetime(2026, 11, 1, 10, 5, tzinfo=CHICAGO)
    assert cards.slot_for(spring)[1] == 10
    assert cards.slot_for(fall)[1] == 10
    midnight_spring = datetime(2026, 3, 9, 0, 10, tzinfo=CHICAGO)
    day, hour, _ = cards.slot_for(midnight_spring)
    assert hour == 0 and day.isoformat() == "2026-03-08"


def test_hours_outside_the_schedule_have_no_slot():
    assert cards.slot_for(datetime(2026, 12, 19, 9, 0, tzinfo=CHICAGO)) is None
    assert cards.slot_for(datetime(2026, 12, 19, 1, 0, tzinfo=CHICAGO)) is None


async def test_migration_13_on_empty_db_and_from_step_12(dsn):
    con = await asyncpg.connect(dsn)
    await db.migrate(con)
    steps = await con.fetchval("SELECT max(step) FROM schema_steps")
    tables = await con.fetchval("SELECT to_regclass('cards')")
    await con.close()
    assert steps == 15
    assert tables == "cards"

    name = dsn.split("/")[-1].split("?")[0]
    # Fresh database already migrated by connect() in other tests; here we
    # apply steps by hand on a second empty database via the same dsn fixture
    # after dropping to simulate step 12 only.
    con = await asyncpg.connect(dsn)
    await con.execute("DROP TABLE card_requests")
    await con.execute("ALTER TABLE messages DROP COLUMN card_id")
    await con.execute("DROP TABLE card_popups")
    await con.execute("DROP TABLE cards")
    await con.execute("DELETE FROM schema_steps WHERE step >= 13")
    await db.migrate(con)
    tables = await con.fetchval("SELECT to_regclass('cards')")
    popups = await con.fetchval("SELECT to_regclass('card_popups')")
    steps = await con.fetchval("SELECT max(step) FROM schema_steps")
    await con.close()
    assert tables == "cards" and popups == "card_popups" and steps == 15


async def _ready_stack(dsn, fake):
    server, task, env = await cards_stack(dsn, fake)
    cm = _stack(dsn, env, polystrata=True)
    stack = await cm.__aenter__()
    stack.hub.s.warm_on_sign_in = False
    stack.flint.loaded = "qwen3.6-test"
    stack.flint.think = []
    stack.flint.answer = [CARD_JSON]
    stack.flint.polystrata = True
    return stack, cm, server, task


async def _close_ready(cm, server, task):
    await cm.__aexit__(None, None, None)
    server.should_exit = True
    await task


async def test_watcher_makes_one_card_and_never_backfills(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    try:
        now = utc_at(2026, 12, 19, 14, 5)
        made = await stack.hub.cards.tick(now=now)
        assert len(made) == 1
        again = await stack.hub.cards.tick(now=now)
        assert again == []
        later = utc_at(2026, 12, 19, 17, 5)
        # 15 and 16 were missed; only the current hour (17, Gaming) may be made.
        fake.items[0]["categories"] = ["user/-/label/Gaming"]
        fake.items[0]["unread"] = True
        fake.items[0]["canonical"] = [{"href": "https://example.test/game"}]
        made_evening = await stack.hub.cards.tick(now=later)
        hours = [r["slot_hour"] for r in await stack.hub.store.list_active_cards()]
        assert 15 not in hours and 16 not in hours
        assert 14 in hours
        assert made_evening == [] or made_evening[0]["slot_hour"] == 17
    finally:
        await _close_ready(cm, server, task)


async def test_skip_when_password_file_unset(dsn):
    async with _stack(dsn, {"CASSINI_CARDS_WATCH_EVERY": "0", "CASSINI_MODE_MODELS": MODE_MODELS}, polystrata=True) as stack:
        now = utc_at(2026, 12, 19, 10, 5)
        made = await stack.hub.cards.tick(now=now)
        assert made == []
        async with signed_in(stack) as ws:
            await ws.send(json.dumps({"type": "cards.list"}))
            msg = await recv(ws)
        assert msg["type"] == "cards" and msg["freshrss"] == "not_set_up"


async def test_skip_when_freshrss_down(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    try:
        server.should_exit = True
        await task
        made = await stack.hub.cards.tick(now=utc_at(2026, 12, 19, 10, 5))
        assert made == []
        assert await stack.hub.store.list_active_cards() == []
    finally:
        await cm.__aexit__(None, None, None)


async def test_skip_empty_or_missing_category(dsn):
    fake = FakeFreshRSS()
    fake.categories = ["Gaming"]
    fake.items = []
    stack, cm, server, task = await _ready_stack(dsn, fake)
    try:
        made = await stack.hub.cards.tick(now=utc_at(2026, 12, 19, 10, 5))
        assert made == []
    finally:
        await _close_ready(cm, server, task)


async def test_skip_when_minty_busy_with_another_model(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    try:
        stack.flint.loaded = "qwen4-test"
        before = len(stack.flint.requests)
        made = await stack.hub.cards.tick(now=utc_at(2026, 12, 19, 14, 5))
        assert made == []
        assert len(stack.flint.requests) == before
    finally:
        await _close_ready(cm, server, task)


async def test_bad_model_json_twice_skips(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    try:
        stack.flint.answer = ["not json"]
        made = await stack.hub.cards.tick(now=utc_at(2026, 12, 19, 14, 5))
        assert made == []
        asks = [r for r in stack.flint.requests if r.get("max_tokens") != 1]
        assert len(asks) == 2
    finally:
        await _close_ready(cm, server, task)


async def test_gaming_makes_zero_model_calls_for_card_and_deep_page(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    try:
        stack.hub.is_gaming = lambda: True
        before = len([r for r in stack.flint.requests if r.get("max_tokens") != 1])
        made = await stack.hub.cards.tick(now=utc_at(2026, 12, 19, 14, 5))
        assert made == []
        after = len([r for r in stack.flint.requests if r.get("max_tokens") != 1])
        assert after == before

        stack.hub.is_gaming = lambda: False
        made = await stack.hub.cards.tick(now=utc_at(2026, 12, 19, 14, 6))
        # first tick scheduled a retry; force by clearing retry and writing directly
        if not made:
            stack.hub.cards._retry.clear()
            stack.hub.cards._gave_up.clear()
            made = await stack.hub.cards.tick(now=utc_at(2026, 12, 19, 14, 6))
        assert made
        card_id = made[0]["id"]
        stack.hub.is_gaming = lambda: True
        before = len([r for r in stack.flint.requests if r.get("max_tokens") != 1])
        async with signed_in(stack) as ws:
            await ws.send(json.dumps({"type": "cards.deep", "id": str(card_id)}))
            progress = await recv(ws)
            deep = await recv(ws)
        assert progress["type"] == "cards.deep.progress"
        assert deep["markdown"] == cards.GAMING_DEEP
        after = len([r for r in stack.flint.requests if r.get("max_tokens") != 1])
        assert after == before
        row = await stack.hub.store.get_card(card_id)
        assert row["deep_page"] is None
    finally:
        await _close_ready(cm, server, task)


async def test_protocol_list_archive_and_cards_new(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    try:
        async with signed_in(stack) as ws:
            made = await stack.hub.cards.tick(now=utc_at(2026, 12, 19, 14, 5))
            assert made
            ev = await recv(ws)
            assert ev["type"] == "cards.new"
            await ws.send(json.dumps({"type": "cards.list"}))
            listed = await recv(ws)
            assert listed["type"] == "cards" and listed["items"][0]["title"] == "Self-host release"
            cid = listed["items"][0]["id"]
            await ws.send(json.dumps({"type": "cards.archive", "id": cid}))
            changed = await recv(ws)
            assert changed["type"] == "cards.changed" and changed["card"]["status"] == "archived"
            await ws.send(json.dumps({"type": "cards.archived", "limit": 10}))
            archived = await recv(ws)
            assert archived["type"] == "cards.archive" and archived["items"][0]["id"] == cid
    finally:
        await _close_ready(cm, server, task)


def _score_json(score):
    return json.dumps({
        "pick_index": 0,
        "title": "Self-host release",
        "summary": "Version 2 is out. It fixes backups. That matters if you self-host.",
        "notable": False,
        "score": score,
    })


async def test_score_is_stored_from_the_card_call(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    try:
        stack.flint.answer = [_score_json(8)]
        made = await stack.hub.cards.tick(now=utc_at(2026, 12, 19, 14, 5))
        assert made and made[0]["score"] == 8
        row = await stack.hub.store.get_card(made[0]["id"])
        assert row["score"] == 8
    finally:
        await _close_ready(cm, server, task)


async def test_score_below_nine_does_not_popup(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    events = []
    orig = stack.hub.broadcast

    async def capture(event):
        events.append(event)
        await orig(event)

    stack.hub.broadcast = capture
    try:
        stack.flint.answer = [_score_json(8)]
        made = await stack.hub.cards.tick(now=utc_at(2026, 12, 19, 14, 5))
        assert made
        assert not any(e.get("type") == "cards.popup" for e in events)
        assert await stack.hub.store.card_popup_for_day(utc_at(2026, 12, 19, 14, 5).astimezone(CHICAGO).date()) is None
    finally:
        await _close_ready(cm, server, task)


async def test_second_high_score_same_day_does_not_popup(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    events = []
    orig = stack.hub.broadcast

    async def capture(event):
        events.append(event)
        await orig(event)

    stack.hub.broadcast = capture
    try:
        stack.flint.answer = [_score_json(9)]
        first = await stack.hub.cards.tick(now=utc_at(2026, 12, 19, 14, 5))
        assert first
        fake.items[0]["unread"] = True
        fake.items[0]["categories"] = ["user/-/label/Gaming"]
        fake.items[0]["canonical"] = [{"href": "https://example.test/game-popup"}]
        stack.flint.answer = [_score_json(10)]
        second = await stack.hub.cards.tick(now=utc_at(2026, 12, 19, 17, 5))
        assert second
        popups = [e for e in events if e.get("type") == "cards.popup"]
        assert len(popups) == 1
        assert popups[0]["id"] == str(first[0]["id"])
        stored = await stack.hub.store.card_popup_for_day(utc_at(2026, 12, 19, 14, 5).astimezone(CHICAGO).date())
        assert str(stored["card_id"]) == str(first[0]["id"])
    finally:
        await _close_ready(cm, server, task)


async def test_popup_day_resets_on_a_new_local_date(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    events = []
    orig = stack.hub.broadcast

    async def capture(event):
        events.append(event)
        await orig(event)

    stack.hub.broadcast = capture
    try:
        stack.flint.answer = [_score_json(9)]
        first = await stack.hub.cards.tick(now=utc_at(2026, 12, 19, 14, 5))
        assert first
        fake.items[0]["unread"] = True
        fake.items[0]["canonical"] = [{"href": "https://example.test/next-day"}]
        stack.flint.answer = [_score_json(9)]
        second = await stack.hub.cards.tick(now=utc_at(2026, 12, 20, 14, 5))
        assert second
        popups = [e for e in events if e.get("type") == "cards.popup"]
        assert [p["id"] for p in popups] == [str(first[0]["id"]), str(second[0]["id"])]
    finally:
        await _close_ready(cm, server, task)


async def test_retry_once_after_minty_busy(dsn):
    fake = FakeFreshRSS()
    stack, cm, server, task = await _ready_stack(dsn, fake)
    try:
        stack.flint.loaded = "qwen4-test"
        t0 = utc_at(2026, 12, 19, 14, 0)
        assert await stack.hub.cards.tick(now=t0) == []
        stack.flint.loaded = "qwen3.6-test"
        too_soon = t0 + timedelta(minutes=5)
        assert await stack.hub.cards.tick(now=too_soon) == []
        later = t0 + timedelta(minutes=15)
        made = await stack.hub.cards.tick(now=later)
        assert len(made) == 1
    finally:
        await _close_ready(cm, server, task)
