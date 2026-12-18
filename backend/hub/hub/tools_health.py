"""Health tools and undo handlers (job 8), registered in hub/tools.py."""

from . import db, tools_files
from .tools import Tool, ToolError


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
