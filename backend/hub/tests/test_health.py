"""Tests for the Health tab, database tables, tools, sync, planning, and check-ins (job 8)."""

from datetime import date, datetime, time, timezone
import pytest

from hub import db, tools
from hub.tools import ToolContext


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

        plan = await store.add_health_plan_item("meal", "Lunch", day, time(12, 30), made_by="cassini")
        c2 = await ctx.record_change(
            "plan_health", "health.plan.add", "Planned Lunch", target_id=str(plan["id"]), before=None, after=db.health_plan_json(plan)
        )
        assert await store.get_schedule_item(plan["schedule_item_id"]) is not None
        await tools.undo(str(c2["id"]), None, store)
        assert await store.get_health_plan_item(plan["id"]) is None
        assert await store.get_schedule_item(plan["schedule_item_id"]) is None
    finally:
        await pool.close()
