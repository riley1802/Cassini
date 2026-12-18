"""Health tools and undo handlers (job 8), registered in hub/tools.py."""

from . import db
from .tools import ToolError


async def _broadcast(hub, event):
    if hub is not None and hasattr(hub, "broadcast"):
        await hub.broadcast(event)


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
