"""Tests for the Health tab, database tables, tools, sync, planning, and check-ins (job 8)."""

from datetime import date, datetime, time, timezone
import json
import uuid
import pytest

from hub import db, tools
from hub.tools import ToolContext
from test_hub import recv, send, signed_in, until


async def test_health_tables_and_two_way_schedule_sync(dsn):
    pool = await db.connect(dsn)
    store = db.Store(pool)
    try:
        # 1. 'health' channel exists after migration 12.
        ch_name = await pool.fetchval("SELECT name FROM channels WHERE id = 'health'")
        assert ch_name == "Health"

        # 2. health_log: add, day query, idempotent external_id upsert, soft-delete.
        day = date(2026, 12, 17)
        meal = await store.add_health_log(
            "meal", "Oatmeal and berries", on_date=day, at_time=time(8, 30), source="button"
        )
        steps1 = await store.add_health_log(
            "steps",
            "4,120 steps",
            value_num=4120,
            unit="steps",
            on_date=day,
            at_time=None,
            source="health_connect",
            external_id="steps:2026-12-17",
        )
        steps2 = await store.add_health_log(
            "steps",
            "6,500 steps",
            value_num=6500,
            unit="steps",
            on_date=day,
            at_time=None,
            source="health_connect",
            external_id="steps:2026-12-17",
        )
        assert steps1["id"] == steps2["id"]
        assert steps2["value_num"] == 6500

        logs = await store.list_health_log(on_date=day)
        assert [r["kind"] for r in logs] == ["meal", "steps"]

        with pytest.raises(ValueError):
            await store.add_health_log("invalid_kind", "x")
        with pytest.raises(ValueError):
            await store.add_health_log("meal", "x", source="bad_source")

        # 3. health_plan_items <-> schedule_items two-way sync.
        plan = await store.add_health_plan_item(
            "meal", "Lunch", day, time(12, 0), detail="Sandwich + apple", made_by="dreaming"
        )
        sched_id = plan["schedule_item_id"]
        assert sched_id is not None

        sched = await store.get_schedule_item(sched_id)
        assert sched is not None
        assert sched["kind"] == "health"
        assert sched["title"] == "Lunch"
        assert sched["at_time"] == time(12, 0)

        # Updating plan item updates mirrored schedule row.
        plan2 = await store.update_health_plan_item(
            plan["id"], title="Late Lunch", at_time=time(13, 15), made_by="rules"
        )
        sched2 = await store.get_schedule_item(sched_id)
        assert sched2["title"] == "Late Lunch"
        assert sched2["at_time"] == time(13, 15)
        assert plan2["made_by"] == "rules"

        # Moving/editing mirrored schedule item updates linked health plan item.
        await store.update_schedule_item(sched_id, title="Lunch moved", at_time=time(13, 45))
        plan3 = await store.get_health_plan_item(plan["id"])
        assert plan3["title"] == "Lunch moved"
        assert plan3["at_time"] == time(13, 45)

        # Deleting mirrored schedule item soft-deletes the health plan item.
        assert await store.delete_schedule_item(sched_id) is True
        assert await store.get_health_plan_item(plan["id"]) is None
        assert await store.list_health_plan_items(day) == []

        # Deleting health plan item directly deletes its mirrored schedule row too.
        dinner = await store.add_health_plan_item("meal", "Dinner", day, time(18, 30), made_by="dreaming")
        assert await store.get_schedule_item(dinner["schedule_item_id"]) is not None
        await store.delete_health_plan_item(dinner["id"])
        assert await store.get_schedule_item(dinner["schedule_item_id"]) is None

        # 4. health_checkins record + last + ack.
        ci = await store.add_health_checkin("water", day, "Water check-in", "Had any water recently?")
        last = await store.last_health_checkin(day, kind="water")
        assert last["id"] == ci["id"]
        acked = await store.ack_health_checkin(ci["id"])
        assert acked["acked_at"] is not None
    finally:
        await pool.close()


async def test_undo_health_log_and_plan(dsn):
    pool = await db.connect(dsn)
    store = db.Store(pool)
    try:
        day = date(2026, 12, 17)
        ctx = ToolContext(hub=None, store=store, actor="flint")

        entry = await store.add_health_log("water", "Water (16 oz)", value_num=16, unit="oz", on_date=day)
        c1 = await ctx.record_change(
            "log_health", "health.log.add", "Logged water", target_id=str(entry["id"]), before=None, after=db.health_log_json(entry)
        )
        assert len(await store.list_health_log(on_date=day)) == 1
        await tools.undo(str(c1["id"]), None, store)
        assert await store.list_health_log(on_date=day) == []

        await store.add_health_plan_item("meal", "Lunch", day, time(12, 30), made_by="cassini")
        plan = await store.list_health_plan_items(day)
        c2 = await ctx.record_change(
            "plan_health", "health.plan.add", "Planned Lunch", target_id=str(plan[0]["id"]), before=None, after=db.health_plan_json(plan[0])
        )
        assert await store.get_schedule_item(plan[0]["schedule_item_id"]) is not None
        await tools.undo(str(c2["id"]), None, store)
        assert await store.get_health_plan_item(plan[0]["id"]) is None
        assert await store.get_schedule_item(plan[0]["schedule_item_id"]) is None
    finally:
        await pool.close()


async def test_health_profile_and_channel_isolation(poly_stack):
    store = poly_stack.hub.store
    await store.set_cassini_file("health.md", "Goal: 2L water daily.\nSensitive stomach.", who="riley", why="init")
    poly_stack.hub.s.warm_on_sign_in = False

    async with signed_in(poly_stack) as ws:
        # 1. Normal Everything chat excludes health.md unless read_health_profile is called.
        poly_stack.flint.turns = [
            {
                "think": [],
                "answer": [],
                "tool_calls": [
                    {"id": "h_r1", "type": "function", "function": {"name": "read_health_profile", "arguments": "{}"}},
                ],
            },
            {"think": [], "answer": ["Checked your profile."]},
        ]
        await send(ws, "how should I plan meals today?", mode="flint")
        ack = await recv(ws)
        assert ack["channel"] == "everything"
        rep1 = (await until(ws, lambda e: e["type"] == "chat.reply"))[-1]
        assert rep1["channel"] == "everything"

        sys_normal = poly_stack.flint.requests[-2]["messages"][0]["content"]
        assert "Sensitive stomach." not in sys_normal
        tool_msg = next(m for m in poly_stack.flint.requests[-1]["messages"] if m["role"] == "tool")
        assert "Sensitive stomach." in tool_msg["content"]

        # 2. edit_health_profile updates health.md and Undo restores it.
        poly_stack.flint.turns = [
            {
                "think": [],
                "answer": [],
                "tool_calls": [
                    {
                        "id": "h_e1",
                        "type": "function",
                        "function": {
                            "name": "edit_health_profile",
                            "arguments": json.dumps({"text": "Goal: 2.5L water daily.", "why": "bumped water"}),
                        },
                    }
                ],
            },
            {"think": [], "answer": ["Updated health.md."]},
        ]
        await send(ws, "raise my water goal", mode="flint", chat_id=ack["chat_id"])
        await recv(ws)
        rep2 = (await until(ws, lambda e: e["type"] == "chat.reply"))[-1]
        assert len(rep2["changes"]) == 1
        assert await store.get_cassini_file("health.md") == "Goal: 2.5L water daily."

        await ws.send(json.dumps({"type": "tool.undo", "id": rep2["changes"][0]["id"]}))
        assert (await recv(ws))["type"] == "tool.undone"
        assert "Sensitive stomach." in await store.get_cassini_file("health.md")

        # 3. Health channel always loads health.md automatically and isolates chat.history.
        poly_stack.flint.turns = [{"think": [], "answer": ["Got it, keeping meals light."]}]
        await ws.send(json.dumps({
            "type": "chat.send",
            "client_id": str(uuid.uuid4()),
            "text": "my stomach feels off",
            "mode": "flint",
            "channel": "health",
        }))
        hack = await recv(ws)
        assert hack["type"] == "chat.ack" and hack["channel"] == "health"
        hrep = (await until(ws, lambda e: e["type"] == "chat.reply"))[-1]
        assert hrep["channel"] == "health"

        sys_health = poly_stack.flint.requests[-1]["messages"][0]["content"]
        assert "## health.md" in sys_health
        assert "Sensitive stomach." in sys_health

        # Health history has only health messages; everything history excludes health messages.
        await ws.send(json.dumps({"type": "chat.history", "channel": "health", "id": "hh"}))
        hhist = await recv(ws)
        assert hhist["channel"] == "health"
        assert [m["text"] for m in hhist["messages"]] == ["my stomach feels off", "Got it, keeping meals light."]

        await ws.send(json.dumps({"type": "chat.history", "id": "eh"}))
        ehist = await recv(ws)
        assert ehist["channel"] == "everything"
        assert all(m["text"] != "my stomach feels off" for m in ehist["messages"])

        # Crossing chat_id between channels is rejected cleanly.
        await ws.send(json.dumps({
            "type": "chat.send",
            "client_id": str(uuid.uuid4()),
            "chat_id": hack["chat_id"],
            "channel": "everything",
            "text": "oops wrong channel",
            "mode": "flint",
        }))
        err = await recv(ws)
        assert err["type"] == "error" and "channel" in err["text"]


async def test_log_health_and_list_health_log_with_meds_and_undo(poly_stack):
    store = poly_stack.hub.store
    poly_stack.hub.s.warm_on_sign_in = False

    async with signed_in(poly_stack) as ws:
        poly_stack.flint.turns = [
            {
                "think": [],
                "answer": [],
                "tool_calls": [
                    {
                        "id": "lh_1",
                        "type": "function",
                        "function": {
                            "name": "log_health",
                            "arguments": json.dumps({
                                "kind": "med",
                                "title": "Evening magnesium",
                                "value": 400,
                                "unit": "mg",
                                "date": "2026-12-17",
                                "time": "21:00",
                            }),
                        },
                    },
                    {
                        "id": "lh_2",
                        "type": "function",
                        "function": {
                            "name": "log_health",
                            "arguments": json.dumps({
                                "kind": "water",
                                "title": "Water bottle",
                                "value": 16,
                                "unit": "oz",
                                "date": "2026-12-17",
                                "time": "21:05",
                            }),
                        },
                    },
                    {
                        "id": "lh_3",
                        "type": "function",
                        "function": {
                            "name": "list_health_log",
                            "arguments": json.dumps({"date": "2026-12-17"}),
                        },
                    },
                ],
            },
            {"think": [], "answer": ["Logged your evening meds and water."]},
        ]
        await ws.send(json.dumps({
            "type": "chat.send",
            "client_id": str(uuid.uuid4()),
            "text": "took my magnesium and finished a bottle of water",
            "mode": "flint",
            "channel": "health",
        }))
        await recv(ws)
        reply = (await until(ws, lambda e: e["type"] == "chat.reply"))[-1]
        assert len(reply["changes"]) == 2

        # list_health_log returned both entries in the tool turn.
        tool_list = next(
            m for m in reversed(poly_stack.flint.requests[-1]["messages"]) if m["role"] == "tool"
        )
        listed = json.loads(tool_list["content"])["entries"]
        assert [(e["kind"], e["title"], e["value"]) for e in listed] == [
            ("med", "Evening magnesium", 400.0),
            ("water", "Water bottle", 16.0),
        ]

        # Logging a medication creates NO schedule reminders.
        sched = await store.schedule_items(date(2026, 12, 17), date(2026, 12, 24))
        assert sched == []

        # Undo removes the med entry.
        await ws.send(json.dumps({"type": "tool.undo", "id": reply["changes"][0]["id"]}))
        assert (await recv(ws))["type"] == "tool.undone"
        remaining = await store.list_health_log(on_date=date(2026, 12, 17))
        assert [(r["kind"], r["title"]) for r in remaining] == [("water", "Water bottle")]


async def test_health_sync_over_websocket_is_idempotent(stack):
    store = stack.hub.store
    async with signed_in(stack) as ws:
        payload = {
            "type": "health.sync",
            "records": [
                {
                    "kind": "steps",
                    "external_id": "steps:2026-12-17",
                    "title": "4,200 steps",
                    "value": 4200,
                    "unit": "steps",
                    "date": "2026-12-17",
                    "time": None,
                    "logged_at": "2026-12-17T18:00:00+00:00",
                },
                {
                    "kind": "sleep",
                    "external_id": "sleep:sess-1",
                    "title": "Sleep (7h 30m)",
                    "value": 450,
                    "unit": "min",
                    "date": "2026-12-17",
                    "time": "07:00",
                    "logged_at": "2026-12-17T13:00:00+00:00",
                },
            ],
        }
        await ws.send(json.dumps(payload))
        ack1 = await recv(ws)
        assert ack1["type"] == "health.synced" and ack1["count"] == 2

        # Re-sending with updated steps overwrites the same steps row idempotently.
        payload["records"][0]["title"] = "7,100 steps"
        payload["records"][0]["value"] = 7100
        await ws.send(json.dumps(payload))
        ack2 = await recv(ws)
        assert ack2["type"] == "health.synced" and ack2["count"] == 2

        rows = await store.list_health_log(on_date=date(2026, 12, 17))
        assert len(rows) == 2
        by_ext = {r["external_id"]: r for r in rows}
        assert by_ext["steps:2026-12-17"]["value_num"] == 7100.0
        assert by_ext["sleep:sess-1"]["value_num"] == 450.0


async def test_nightly_health_plan_runs_at_background_and_mirrors_schedule(poly_stack):
    store = poly_stack.hub.store
    day = date(2026, 12, 23)
    await store.set_cassini_file(
        "health.md", "Prefer breakfast after 08:30. Lunch away from 12:00 lab.", who="riley", why="init"
    )
    await store.add_task("Finish systems report", status="todo")
    await store.add_schedule_item("session", "Systems lab", day, time(12, 0))
    await store.add_health_log(
        "meal", "Dinner", on_date=date(2026, 12, 22), at_time=time(19, 0), source="button"
    )

    # 4:05 AM Central on 2026-12-23 -> 10:05 UTC
    poly_stack.hub.now = lambda: datetime(2026, 12, 23, 10, 5, tzinfo=timezone.utc)
    plan_json = json.dumps({
        "items": [
            {"time": "08:45", "kind": "meal", "title": "Breakfast", "detail": "Eggs and oats"},
            {"time": "13:15", "kind": "meal", "title": "Lunch", "detail": "After Systems lab"},
            {"time": "15:30", "kind": "water", "title": "Hydrate", "detail": "16 oz water"},
        ]
    })
    poly_stack.flint.turns = [
        {"think": [], "answer": ["Dreaming complete."]},
        {"think": [], "answer": [plan_json]},
    ]

    run = await poly_stack.hub.dreamer.tick()
    assert run["status"] == "ran"

    # Both calls used Qwen3.6; the second carried schedule, tasks, health.md, and recent logs.
    chat_reqs = [r for r in poly_stack.flint.requests if r.get("max_tokens") != 1]
    assert len(chat_reqs) == 2
    assert chat_reqs[1]["model"] == "qwen3.6-test"
    plan_prompt = chat_reqs[1]["messages"][1]["content"]
    assert "Systems lab" in plan_prompt
    assert "Finish systems report" in plan_prompt
    assert "Prefer breakfast after 08:30." in plan_prompt
    assert "Dinner" in plan_prompt

    planned = await store.list_health_plan_items(day)
    assert [(p["kind"], p["title"], p["at_time"], p["made_by"]) for p in planned] == [
        ("meal", "Breakfast", time(8, 45), "dreaming"),
        ("meal", "Lunch", time(13, 15), "dreaming"),
        ("water", "Hydrate", time(15, 30), "dreaming"),
    ]
    sched_rows = await store.schedule_items(day, day)
    health_sched = [s for s in sched_rows if s["kind"] == "health"]
    assert [(s["title"], s["at_time"], s["created_by"]) for s in health_sched] == [
        ("Breakfast", time(8, 45), "dreaming"),
        ("Lunch", time(13, 15), "dreaming"),
        ("Hydrate", time(15, 30), "dreaming"),
    ]


async def test_day_replan_rules_and_minty_skip(poly_stack, caplog):
    import asyncio
    import logging

    caplog.set_level(logging.INFO, logger="hub.health_plan")
    store = poly_stack.hub.store
    day = date(2026, 12, 24)
    # 10:00 AM Central on 2026-12-24 -> 16:00 UTC
    poly_stack.hub.now = lambda: datetime(2026, 12, 24, 16, 0, tzinfo=timezone.utc)
    poly_stack.hub.s.warm_on_sign_in = False

    lunch = await store.add_health_plan_item("meal", "Lunch", day, time(12, 0), made_by="dreaming")
    dinner = await store.add_health_plan_item("meal", "Dinner", day, time(18, 0), made_by="dreaming")

    # 1. Schedule collision at 12:00 while Minty is unreachable (rules still shift instantly!).
    poly_stack.flint_server.should_exit = True
    await asyncio.sleep(0.2)

    async with signed_in(poly_stack) as ws:
        await ws.send(json.dumps({
            "type": "schedule.add",
            "client_id": str(uuid.uuid4()),
            "kind": "session",
            "title": "Team review",
            "date": day.isoformat(),
            "time": "12:00",
        }))
        ack = await recv(ws)
        assert ack["type"] == "schedule.ack"
        await asyncio.sleep(0.1)

    lunch_after = await store.get_health_plan_item(lunch["id"])
    assert lunch_after["made_by"] == "rules"
    assert lunch_after["at_time"] == time(12, 45) or lunch_after["at_time"] == time(13, 0)
    mirrored = await store.get_schedule_item(lunch["schedule_item_id"])
    assert mirrored["at_time"] == lunch_after["at_time"]
    assert "Health plan refinement skipped" in caplog.text

    # 2. Logging a late meal via ToolContext shifts Dinner >= 3.5h out via rules when gaming.
    poly_stack.hub.now = lambda: datetime(2026, 12, 24, 21, 0, tzinfo=timezone.utc)  # 15:00 CST
    poly_stack.hub.is_gaming = lambda: True
    ctx = ToolContext(hub=poly_stack.hub, store=store, actor="flint")
    await tools.run(
        "log_health",
        {"kind": "meal", "title": "Late tacos", "date": day.isoformat(), "time": "15:00"},
        ctx,
    )
    await asyncio.sleep(0.05)

    lunch_done = await store.get_health_plan_item(lunch["id"])
    assert lunch_done["status"] == "done"
    assert lunch_done["made_by"] == "rules"
    dinner_after = await store.get_health_plan_item(dinner["id"])
    assert dinner_after["made_by"] == "rules"
    assert dinner_after["at_time"] == time(18, 30)


async def test_health_checkins_avoid_schedule_and_respect_gaps(stack):
    hub = stack.hub
    store = hub.store
    day = date(2026, 12, 25)
    hub.s.health_meal_gap_hours = 4.0
    hub.s.health_water_gap_hours = 2.0

    # Breakfast at 08:30 CST (14:30 UTC), water at 09:00 CST (15:00 UTC).
    await store.add_health_log("meal", "Breakfast", on_date=day, at_time=time(8, 30), source="button")
    await store.add_health_log("water", "Water", on_date=day, at_time=time(9, 0), source="button")
    # Busy non-health meeting 11:00..11:45 CST.
    await store.add_schedule_item("session", "Design review", day, time(11, 0))

    async with signed_in(stack) as ws:
        # 11:15 CST (17:15 UTC): water gap (2.25h) has passed, but meeting blocks check-in!
        hub.now = lambda: datetime(2026, 12, 25, 17, 15, tzinfo=timezone.utc)
        assert await hub.health_checkins.tick() is None

        # 11:50 CST (17:50 UTC): meeting ended -> emits water check-in!
        hub.now = lambda: datetime(2026, 12, 25, 17, 50, tzinfo=timezone.utc)
        ev1 = await hub.health_checkins.tick()
        assert ev1 is not None and ev1["kind"] == "water"
        msg = await until(ws, lambda e: e["type"] == "health.checkin")
        assert msg[-1]["kind"] == "water"

        # 12:15 CST: within 1h minimum spacing -> rate-limited.
        hub.now = lambda: datetime(2026, 12, 25, 18, 15, tzinfo=timezone.utc)
        assert await hub.health_checkins.tick() is None

        # 13:00 CST (19:00 UTC): 4.5h after breakfast and >1h after water check-in -> meal check-in!
        hub.now = lambda: datetime(2026, 12, 25, 19, 0, tzinfo=timezone.utc)
        ev2 = await hub.health_checkins.tick()
        assert ev2 is not None and ev2["kind"] == "meal"

        # Reset gaps to None (default open choice) -> silent again.
        hub.s.health_meal_gap_hours = None
        hub.s.health_water_gap_hours = None
        hub.now = lambda: datetime(2026, 12, 25, 22, 0, tzinfo=timezone.utc)
        assert await hub.health_checkins.tick() is None


async def test_health_get_and_health_log_add_websocket_roundtrip(stack):
    hub = stack.hub
    store = hub.store
    day = date(2026, 12, 26)
    hub.now = lambda: datetime(2026, 12, 26, 18, 0, tzinfo=timezone.utc)  # 12:00 CST

    await store.add_health_plan_item("meal", "Lunch", day, time(12, 0), made_by="dreaming")
    await store.add_health_plan_item("meal", "Dinner", day, time(18, 0), made_by="dreaming")

    async with signed_in(stack) as ws:
        await ws.send(json.dumps({"type": "health.get", "date": day.isoformat()}))
        day_ev = await until(ws, lambda e: e["type"] == "health.day")
        assert day_ev[-1]["date"] == day.isoformat()
        assert len(day_ev[-1]["plan"]) == 2
        assert day_ev[-1]["logs"] == []

        cid = str(uuid.uuid4())
        await ws.send(json.dumps({
            "type": "health.log.add",
            "client_id": cid,
            "kind": "meal",
            "title": "Meal",
            "date": day.isoformat(),
            "time": "14:45",
        }))
        ack = await recv(ws)
        assert ack["type"] == "health.log.ack" and ack["client_id"] == cid
        assert ack["entry"]["source"] == "button"

        # Resending same client_id does not create a duplicate row.
        await ws.send(json.dumps({
            "type": "health.log.add",
            "client_id": cid,
            "kind": "meal",
            "title": "Meal",
            "date": day.isoformat(),
            "time": "14:45",
        }))
        events = await until(ws, lambda e: e["type"] == "health.day")
        assert len(events[-1]["logs"]) == 1
        assert events[-1]["logs"][0]["title"] == "Meal"


async def test_recent_health_meds_are_distinct_newest_first_and_skip_undone(dsn):
    pool = await db.connect(dsn)
    store = db.Store(pool)
    try:
        d1, d2, d3 = date(2026, 12, 10), date(2026, 12, 12), date(2026, 12, 14)
        await store.add_health_log("med", "Ibuprofen", on_date=d1, at_time=time(9, 0), source="chat")
        await store.add_health_log("med", "vitamin d", on_date=d2, at_time=time(8, 0), source="button")
        # The same med again, other case and spacing: one row, carrying the newest spelling.
        await store.add_health_log("med", " ibuprofen ", on_date=d3, at_time=time(7, 30), source="button")
        gone = await store.add_health_log("med", "melatonin", on_date=d3, at_time=time(22, 0), source="chat")
        await store.delete_health_log(gone["id"])
        # Not meds, and a blank one.
        await store.add_health_log("meal", "Breakfast", on_date=d3, at_time=time(8, 0), source="button")
        await store.add_health_log("med", "   ", on_date=d3, at_time=time(9, 0), source="button")

        rows = await store.recent_health_meds(8)
        assert [r["title"] for r in rows] == [" ibuprofen ", "vitamin d"]
        assert [r["title"] for r in await store.recent_health_meds(1)] == [" ibuprofen "]
    finally:
        await pool.close()


async def test_health_meds_get_websocket_roundtrip(stack):
    store = stack.hub.store
    day = date(2026, 12, 27)
    await store.add_health_log("med", "2 ibuprofen", on_date=day, at_time=time(9, 0), source="chat")
    await store.add_health_log("med", "vitamin d", on_date=day, at_time=time(10, 0), source="button")

    async with signed_in(stack) as ws:
        await ws.send(json.dumps({"type": "health.meds.get"}))
        ev = await until(ws, lambda e: e["type"] == "health.meds")
        meds = ev[-1]["meds"]
        assert [m["title"] for m in meds] == ["vitamin d", "2 ibuprofen"]
        assert all(m["last_at"] for m in meds)

        await ws.send(json.dumps({"type": "health.meds.get", "limit": 1}))
        ev = await until(ws, lambda e: e["type"] == "health.meds")
        assert [m["title"] for m in ev[-1]["meds"]] == ["vitamin d"]

        for bad in (0, 21, "3", True):
            await ws.send(json.dumps({"type": "health.meds.get", "limit": bad}))
            err = await until(ws, lambda e: e["type"] == "error")
            assert err[-1]["for"] == "health.meds.get"
