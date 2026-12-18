"""Health tools and undo handlers (job 8), registered in hub/tools.py."""

from datetime import datetime, time, timedelta, timezone

from . import db, health_plan, tools_files, tools_work
from .tools import Tool, ToolError

LOG_TOOL_KINDS = ("meal", "snack", "water", "med", "note")


async def _broadcast(hub, event):
    if hub is not None and hasattr(hub, "broadcast"):
        await hub.broadcast(event)


async def _read_health_profile(ctx, _args):
    text = await ctx.store.get_cassini_file("health.md")
    clean = (text or "").strip()
    return {
        "ok": True,
        "file": "health.md",
        "text": clean,
        "empty": not clean,
    }


async def _edit_health_profile(ctx, args):
    text = tools_files._req_str(args, "text", tools_files.MAX_FILE_CHARS)
    why = tools_files._req_str(args, "why", tools_files.MAX_WHY)
    short = why if len(why) <= 60 else why[:57] + "..."
    return await tools_files.edit_cassini_file(
        ctx,
        name="health.md",
        new_text=text,
        why=why,
        tool_name="edit_health_profile",
        summary=f"Updated health.md: {short}",
    )


async def _log_health(ctx, args):
    kind = args.get("kind")
    if kind not in LOG_TOOL_KINDS:
        raise ToolError(f"kind must be one of {', '.join(LOG_TOOL_KINDS)}")
    title = tools_work._req_str(args, "title", tools_work.MAX_TITLE)
    detail = tools_work._opt_str(args, "detail", tools_work.MAX_NOTE)
    value_num = args.get("value")
    if value_num is not None:
        if isinstance(value_num, bool) or not isinstance(value_num, (int, float)):
            raise ToolError("value must be a number")
        value_num = float(value_num)
    unit = tools_work._opt_str(args, "unit", 40)

    now_utc = ctx.now() or datetime.now(timezone.utc)
    now_local = now_utc.astimezone(db.HEALTH_TZ)
    has_date = args.get("date") is not None
    has_time = args.get("time") is not None
    on_date = tools_work._parse_date(args["date"]) if has_date else now_local.date()
    if has_time:
        at_time = tools_work._parse_time(args["time"])
    elif on_date == now_local.date():
        at_time = now_local.time().replace(tzinfo=None, microsecond=0)
    else:
        at_time = time(12, 0)
    logged_at = now_utc if (not has_date and not has_time) else datetime.combine(
        on_date, at_time, tzinfo=db.HEALTH_TZ
    ).astimezone(timezone.utc)

    row = await ctx.store.add_health_log(
        kind,
        title,
        detail=detail,
        value_num=value_num,
        unit=unit,
        logged_at=logged_at,
        on_date=on_date,
        at_time=at_time,
        created_by=ctx.actor,
        source="chat",
    )
    entry = db.health_log_json(row)
    summary = f"Logged {kind}: {entry['title']}"
    change = await ctx.record_change(
        "log_health",
        "health.log.add",
        summary,
        target_id=entry["id"],
        before=None,
        after=entry,
    )
    if kind == "meal" and ctx.hub is not None:
        await health_plan.trigger_day_replan(ctx.hub, on_date)
    return {"ok": True, "change_id": str(change["id"]), "entry": entry}


async def _list_health_log(ctx, args):
    now_utc = ctx.now() or datetime.now(timezone.utc)
    today = now_utc.astimezone(db.HEALTH_TZ).date()
    end = tools_work._parse_date(args["date"]) if args.get("date") is not None else today
    days = args.get("days", 1)
    if isinstance(days, bool) or not isinstance(days, int) or not 1 <= days <= 30:
        raise ToolError("days must be a whole number from 1 to 30")
    kind = args.get("kind")
    if kind is not None and kind not in db.HEALTH_LOG_KINDS:
        raise ToolError(f"kind must be one of {', '.join(db.HEALTH_LOG_KINDS)}")
    start = end - timedelta(days=days - 1)
    rows = await ctx.store.list_health_log(start_date=start, end_date=end, kind=kind)
    return {
        "from": start.isoformat(),
        "to": end.isoformat(),
        "entries": [db.health_log_json(r) for r in rows],
    }


async def undo_health_log(hub, store, row, actor="riley"):
    """Reverts a logged health entry: soft-deletes additions or restores previous state."""
    target_id = row["target_id"]
    if not target_id:
        raise ToolError("Nothing left to undo; missing health log entry id.")
    before = row["before"]
    if before is None:
        deleted = await store.delete_health_log(target_id)
        if deleted is None:
            raise ToolError("Nothing left to undo; that health log entry is already gone.")
        return
    restored = await store.restore_health_log(target_id, before)
    if restored is None:
        raise ToolError("Nothing left to undo; that health log entry could not be restored.")


async def undo_health_plan(hub, store, row, actor="riley"):
    """Reverts a health plan item change and keeps mirrored schedule_items in sync."""
    target_id = row["target_id"]
    if not target_id:
        raise ToolError("Nothing left to undo; missing health plan item id.")
    before = row["before"]
    if before is None:
        deleted = await store.delete_health_plan_item(target_id)
        if deleted is None:
            raise ToolError("Nothing left to undo; that health plan item is already gone.")
        if deleted["schedule_item_id"] is not None:
            await _broadcast(hub, {"type": "schedule.deleted", "id": str(deleted["schedule_item_id"])})
        return
    restored = await store.restore_health_plan_item(target_id, before)
    if restored is None:
        raise ToolError("Nothing left to undo; that health plan item could not be restored.")
    if restored["schedule_item_id"] is not None:
        sched = await store.get_schedule_item(restored["schedule_item_id"])
        if sched is not None:
            await _broadcast(hub, {"type": "schedule.changed", "item": db.item_json(sched)})
    elif isinstance(row["after"], dict) and row["after"].get("schedule_item_id"):
        await _broadcast(hub, {"type": "schedule.deleted", "id": str(row["after"]["schedule_item_id"])})


READ_HEALTH_PROFILE = Tool(
    name="read_health_profile",
    description=(
        "Read health.md (Riley's health context, meds, food notes, and constraints). "
        "Required in normal chat when health context is relevant."
    ),
    parameters={
        "type": "object",
        "properties": {},
        "required": [],
    },
    mutates=False,
    fn=_read_health_profile,
)

EDIT_HEALTH_PROFILE = Tool(
    name="edit_health_profile",
    description="Update health.md (Riley's health profile). Keeps full version history and shows Undo.",
    parameters={
        "type": "object",
        "properties": {
            "text": {"type": "string", "description": "Full updated markdown text for health.md."},
            "why": {"type": "string", "description": "Short one-line reason for the change."},
        },
        "required": ["text", "why"],
    },
    mutates=True,
    fn=_edit_health_profile,
)

LOG_HEALTH = Tool(
    name="log_health",
    description=(
        "Log a meal, snack, water, medication dose, or health note for Riley. "
        "Keeps Undo; logging a medication creates no schedule reminder."
    ),
    parameters={
        "type": "object",
        "properties": {
            "kind": {"type": "string", "enum": list(LOG_TOOL_KINDS)},
            "title": {"type": "string", "description": "Short description (e.g. 'Chicken bowl', 'Water', 'Magnesium')."},
            "detail": {"type": "string", "description": "Optional note."},
            "value": {"type": "number", "description": "Optional quantity (e.g. 16 for water oz)."},
            "unit": {"type": "string", "description": "Optional unit (e.g. 'oz', 'mg')."},
            "date": {"type": "string", "description": "Optional YYYY-MM-DD (default today)."},
            "time": {"type": "string", "description": "Optional 24-hour HH:MM (default now)."},
        },
        "required": ["kind", "title"],
    },
    mutates=True,
    fn=_log_health,
)

LIST_HEALTH_LOG = Tool(
    name="list_health_log",
    description="List Riley's logged health entries (meals, snacks, water, meds, sleep, steps, heart rate) for a date range.",
    parameters={
        "type": "object",
        "properties": {
            "date": {"type": "string", "description": "End date YYYY-MM-DD (default today)."},
            "days": {"type": "integer", "description": "Number of days ending on date (1 to 30, default 1)."},
            "kind": {"type": "string", "enum": list(db.HEALTH_LOG_KINDS)},
        },
        "required": [],
    },
    mutates=False,
    fn=_list_health_log,
)
