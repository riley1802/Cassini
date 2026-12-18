"""Tasks and Schedule tools (job 2 step 3), registered in hub/tools.py."""

from datetime import date, datetime, timedelta
from zoneinfo import ZoneInfo

from . import db, health_plan
from .tools import Tool, ToolError

MAX_TITLE = 500
MAX_NOTE = 2000
CHICAGO = ZoneInfo("America/Chicago")


async def _broadcast(ctx, event):
    if ctx.hub is not None:
        await ctx.hub.broadcast(event)


def _req_str(args, field, limit):
    val = args.get(field)
    if not isinstance(val, str) or not val.strip():
        raise ToolError(f"{field} must be a non-empty string")
    val = val.strip()
    if len(val) > limit:
        raise ToolError(f"{field} is longer than {limit} characters")
    return val


def _opt_str(args, field, limit):
    if field not in args or args[field] is None:
        return None
    val = args[field]
    if not isinstance(val, str):
        raise ToolError(f"{field} must be a string")
    val = val.strip()
    if len(val) > limit:
        raise ToolError(f"{field} is longer than {limit} characters")
    return val or None


def _parse_date(value):
    try:
        return date.fromisoformat(value)
    except (TypeError, ValueError):
        raise ToolError("date must be YYYY-MM-DD") from None


def _parse_time(value):
    try:
        return datetime.strptime(value, "%H:%M").time()
    except (TypeError, ValueError):
        raise ToolError("time must be HH:MM (24-hour)") from None


async def _record_change(ctx, tool_name, kind, summary, *, target_id, before, after):
    return await ctx.record_change(
        tool_name, kind, summary, target_id=target_id, before=before, after=after
    )


async def _list_tasks(ctx, args):
    status = args.get("status")
    if status is not None and status not in (*db.TASK_STATUSES, "open", "all"):
        raise ToolError(f"status must be open, all, or one of {', '.join(db.TASK_STATUSES)}")
    rows = await ctx.store.tasks()
    items = [db.task_json(r) for r in rows]
    if status == "open":
        items = [t for t in items if t["status"] != "done"]
    elif status and status != "all":
        items = [t for t in items if t["status"] == status]
    return {"tasks": items}


async def _add_task(ctx, args):
    title = _req_str(args, "title", MAX_TITLE)
    note = _opt_str(args, "note", MAX_NOTE)
    owner = args.get("owner", "riley")
    if owner not in ("riley", "flint"):
        raise ToolError("owner must be 'riley' or 'flint'")
    status = args.get("status", "todo")
    if status not in db.TASK_STATUSES:
        raise ToolError(f"status must be one of {', '.join(db.TASK_STATUSES)}")
    row = await ctx.store.add_task(
        title, owner=owner, created_by=ctx.actor, note=note, status=status
    )
    task = db.task_json(row)
    summary = f"Added task: {task['title']}"
    change = await _record_change(
        ctx, "add_task", "task.add", summary, target_id=task["id"], before=None, after=task
    )
    await _broadcast(ctx, {"type": "task.changed", "task": task})
    return {"ok": True, "change_id": str(change["id"]), "task": task}


async def _update_task(ctx, args):
    task_id = args.get("id")
    try:
        old = await ctx.store.get_task(task_id)
    except ValueError:
        raise ToolError("id is not a valid task id") from None
    if old is None:
        raise ToolError("task not found")
    title = _req_str(args, "title", MAX_TITLE) if args.get("title") is not None else None
    clear_note = args.get("note") == ""
    note = None if clear_note else _opt_str(args, "note", MAX_NOTE)
    status = args.get("status")
    if status is not None and status not in db.TASK_STATUSES:
        raise ToolError(f"status must be one of {', '.join(db.TASK_STATUSES)}")
    if title is None and note is None and not clear_note and status is None:
        raise ToolError("provide at least one field to update: title, note, or status")
    before = db.task_json(old)
    row = await ctx.store.update_task(
        task_id, title=title, note=note, clear_note=clear_note, status=status, actor=ctx.actor
    )
    if row is None:
        raise ToolError("task not found")
    task = db.task_json(row)
    summary = f"Updated task: {task['title']}"
    change = await _record_change(
        ctx, "update_task", "task.update", summary, target_id=task["id"], before=before, after=task
    )
    await _broadcast(ctx, {"type": "task.changed", "task": task})
    return {"ok": True, "change_id": str(change["id"]), "task": task}


async def _finish_task(ctx, args):
    task_id = args.get("id")
    try:
        old = await ctx.store.get_task(task_id)
    except ValueError:
        raise ToolError("id is not a valid task id") from None
    if old is None:
        raise ToolError("task not found")
    before = db.task_json(old)
    row = await ctx.store.set_task_status(task_id, "done", actor=ctx.actor)
    if row is None:
        raise ToolError("task not found")
    task = db.task_json(row)
    summary = f"Finished task: {task['title']}"
    change = await _record_change(
        ctx, "finish_task", "task.finish", summary, target_id=task["id"], before=before, after=task
    )
    await _broadcast(ctx, {"type": "task.changed", "task": task})
    return {"ok": True, "change_id": str(change["id"]), "task": task}


async def _list_schedule(ctx, args):
    days = args.get("days", 7)
    if isinstance(days, bool) or not isinstance(days, int) or not 1 <= days <= 62:
        raise ToolError("days must be an integer from 1 to 62")
    if args.get("start_date") is not None:
        start = _parse_date(args["start_date"])
    else:
        now = ctx.now()
        start = (now.astimezone(CHICAGO).date() if now is not None else date.today())
    end = start + timedelta(days=days - 1)
    rows = await ctx.store.schedule_items(start, end)
    items = [db.item_json(r) for r in rows]
    if ctx.hub is not None and ctx.hub.timers.timers:
        runs, _ = await ctx.hub.timers.upcoming(start, end)
        items.extend(runs)
        items.sort(key=lambda i: (i["date"], i["time"] or "", i["title"]))
    return {"from": start.isoformat(), "to": end.isoformat(), "items": items}


async def _add_schedule_item(ctx, args):
    title = _req_str(args, "title", MAX_TITLE)
    kind = args.get("kind", "reminder")
    if kind not in db.SCHEDULE_KINDS:
        raise ToolError(f"kind must be one of {', '.join(db.SCHEDULE_KINDS)}")
    on_date = _parse_date(args.get("date"))
    at_time = _parse_time(args["time"]) if args.get("time") is not None else None
    detail = _opt_str(args, "detail", MAX_NOTE)
    row = await ctx.store.add_schedule_item(
        kind, title, on_date, at_time, detail=detail, created_by=ctx.actor
    )
    item = db.item_json(row)
    when = f"{item['date']} {item['time']}" if item["time"] else item["date"]
    summary = f"Added {kind}: {item['title']} ({when})"
    change = await _record_change(
        ctx,
        "add_schedule_item",
        "schedule.add",
        summary,
        target_id=item["id"],
        before=None,
        after=item,
    )
    await _broadcast(ctx, {"type": "schedule.changed", "item": item})
    if kind != "health" and ctx.hub is not None:
        await health_plan.trigger_day_replan(ctx.hub, on_date)
    return {"ok": True, "change_id": str(change["id"]), "item": item}


async def _move_schedule_item(ctx, args):
    item_id = args.get("id")
    if isinstance(item_id, str) and item_id.startswith("run:"):
        raise ToolError("automatic desktop runs come from systemd timers and cannot be moved")
    try:
        old = await ctx.store.get_schedule_item(item_id)
    except ValueError:
        raise ToolError("id is not a valid schedule item id") from None
    if old is None:
        raise ToolError("schedule item not found")
    on_date = _parse_date(args["date"]) if args.get("date") is not None else None
    clear_time = bool(args.get("clear_time", False))
    at_time = None if clear_time else (_parse_time(args["time"]) if args.get("time") is not None else None)
    title = _req_str(args, "title", MAX_TITLE) if args.get("title") is not None else None
    clear_detail = args.get("detail") == ""
    detail = None if clear_detail else _opt_str(args, "detail", MAX_NOTE)
    kind = args.get("kind")
    if kind is not None and kind not in db.SCHEDULE_KINDS:
        raise ToolError(f"kind must be one of {', '.join(db.SCHEDULE_KINDS)}")
    if (
        on_date is None
        and at_time is None
        and not clear_time
        and title is None
        and detail is None
        and not clear_detail
        and kind is None
    ):
        raise ToolError("provide date, time, clear_time, title, detail, or kind to move/update")
    before = db.item_json(old)
    row = await ctx.store.update_schedule_item(
        item_id,
        kind=kind,
        title=title,
        detail=detail,
        clear_detail=clear_detail,
        on_date=on_date,
        at_time=at_time,
        clear_time=clear_time,
    )
    if row is None:
        raise ToolError("schedule item not found")
    item = db.item_json(row)
    when = f"{item['date']} {item['time']}" if item["time"] else item["date"]
    summary = f"Moved {item['kind']}: {item['title']} ({when})"
    change = await _record_change(
        ctx,
        "move_schedule_item",
        "schedule.move",
        summary,
        target_id=item["id"],
        before=before,
        after=item,
    )
    await _broadcast(ctx, {"type": "schedule.changed", "item": item})
    if ctx.hub is not None and item["kind"] != "health":
        local_today = ctx.hub.now().astimezone(db.HEALTH_TZ).date()
        if old["on_date"] == local_today or row["on_date"] == local_today:
            await health_plan.trigger_day_replan(ctx.hub, local_today)
    return {"ok": True, "change_id": str(change["id"]), "item": item}


async def undo_task_add(hub, store, row, actor="riley"):
    deleted = await store.delete_task(row["target_id"], actor=actor)
    if deleted is None:
        raise ToolError("Nothing left to undo; that task is already gone.")
    if hub is not None:
        await hub.broadcast({"type": "task.deleted", "id": str(deleted["id"])})


async def undo_task_restore(hub, store, row, actor="riley"):
    before = row["before"]
    if not isinstance(before, dict):
        raise ToolError("Cannot restore that task; no previous state was saved.")
    restored = await store.restore_task(row["target_id"], before, actor=actor)
    if restored is None:
        raise ToolError("Nothing left to undo; that task is already gone.")
    if hub is not None:
        await hub.broadcast({"type": "task.changed", "task": db.task_json(restored)})


async def undo_schedule_add(hub, store, row, actor="riley"):
    deleted = await store.delete_schedule_item(row["target_id"])
    if not deleted:
        raise ToolError("Nothing left to undo; that schedule item is already gone.")
    if hub is not None:
        await hub.broadcast({"type": "schedule.deleted", "id": str(row["target_id"])})


async def undo_schedule_move(hub, store, row, actor="riley"):
    before = row["before"]
    if not isinstance(before, dict):
        raise ToolError("Cannot restore that schedule item; no previous state was saved.")
    on_date = date.fromisoformat(before["date"])
    at_time = datetime.strptime(before["time"], "%H:%M").time() if before.get("time") else None
    restored = await store.update_schedule_item(
        row["target_id"],
        kind=before["kind"],
        title=before["title"],
        detail=before.get("detail"),
        clear_detail=(before.get("detail") is None),
        on_date=on_date,
        at_time=at_time,
        clear_time=(at_time is None),
    )
    if restored is None:
        raise ToolError("Nothing left to undo; that schedule item is already gone.")
    if hub is not None:
        await hub.broadcast({"type": "schedule.changed", "item": db.item_json(restored)})


LIST_TASKS = Tool(
    name="list_tasks",
    description="List Riley's tasks and agent tasks with their ids, titles, notes, and statuses.",
    parameters={
        "type": "object",
        "properties": {
            "status": {
                "type": "string",
                "enum": ["open", "all", *db.TASK_STATUSES],
                "description": "Optional status filter (default includes open and recently done).",
            },
        },
        "required": [],
    },
    mutates=False,
    fn=_list_tasks,
)

ADD_TASK = Tool(
    name="add_task",
    description="Add a task for Riley or Cassini.",
    parameters={
        "type": "object",
        "properties": {
            "title": {"type": "string", "description": "Short task title."},
            "note": {"type": "string", "description": "Optional extra details."},
            "owner": {"type": "string", "enum": ["riley", "flint"], "description": "Default riley."},
            "status": {"type": "string", "enum": list(db.TASK_STATUSES), "description": "Default todo."},
        },
        "required": ["title"],
    },
    mutates=True,
    fn=_add_task,
)

UPDATE_TASK = Tool(
    name="update_task",
    description="Update an existing task's title, note, or status.",
    parameters={
        "type": "object",
        "properties": {
            "id": {"type": "string", "description": "Task UUID from list_tasks or search_history."},
            "title": {"type": "string", "description": "New task title."},
            "note": {"type": "string", "description": "New note (empty string clears the note)."},
            "status": {"type": "string", "enum": list(db.TASK_STATUSES)},
        },
        "required": ["id"],
    },
    mutates=True,
    fn=_update_task,
)

FINISH_TASK = Tool(
    name="finish_task",
    description="Mark a task as done.",
    parameters={
        "type": "object",
        "properties": {
            "id": {"type": "string", "description": "Task UUID from list_tasks or search_history."},
        },
        "required": ["id"],
    },
    mutates=True,
    fn=_finish_task,
)

LIST_SCHEDULE = Tool(
    name="list_schedule",
    description="List upcoming Schedule items (reminders, due dates, sessions, and automatic runs).",
    parameters={
        "type": "object",
        "properties": {
            "days": {"type": "integer", "description": "Number of days to list (1 to 62, default 7)."},
            "start_date": {"type": "string", "description": "Optional start date YYYY-MM-DD (default today)."},
        },
        "required": [],
    },
    mutates=False,
    fn=_list_schedule,
)

ADD_SCHEDULE_ITEM = Tool(
    name="add_schedule_item",
    description="Add a reminder, due date, or planned session to Riley's Schedule.",
    parameters={
        "type": "object",
        "properties": {
            "title": {"type": "string", "description": "Item title."},
            "date": {"type": "string", "description": "Local date YYYY-MM-DD."},
            "kind": {"type": "string", "enum": list(db.SCHEDULE_KINDS), "description": "Default reminder."},
            "time": {"type": "string", "description": "Optional 24-hour local time HH:MM."},
            "detail": {"type": "string", "description": "Optional detail note."},
        },
        "required": ["title", "date"],
    },
    mutates=True,
    fn=_add_schedule_item,
)

MOVE_SCHEDULE_ITEM = Tool(
    name="move_schedule_item",
    description="Move or reschedule an existing Schedule item (or update its title/detail/kind).",
    parameters={
        "type": "object",
        "properties": {
            "id": {"type": "string", "description": "Schedule item UUID from list_schedule or search_history."},
            "date": {"type": "string", "description": "New local date YYYY-MM-DD."},
            "time": {"type": "string", "description": "New 24-hour local time HH:MM."},
            "clear_time": {"type": "boolean", "description": "Set true to make the item all-day."},
            "title": {"type": "string", "description": "Updated title."},
            "detail": {"type": "string", "description": "Updated detail (empty string clears it)."},
            "kind": {"type": "string", "enum": list(db.SCHEDULE_KINDS)},
        },
        "required": ["id"],
    },
    mutates=True,
    fn=_move_schedule_item,
)
