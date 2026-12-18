"""Save memory tool (job 2 step 5), registered in hub/tools.py."""

from .tools import Tool, ToolError

MAX_MEMORY = 2000


async def _save_memory(ctx, args):
    text = args.get("text")
    if not isinstance(text, str) or not text.strip():
        raise ToolError("text must be a non-empty string")
    text = text.strip()
    if len(text) > MAX_MEMORY:
        raise ToolError(f"text is longer than {MAX_MEMORY} characters")
    row = await ctx.store.add_memory(text, message_id=ctx.message_id)
    mem_id = str(row["id"])
    short = text if len(text) <= 80 else text[:77] + "..."
    summary = f"Saved memory: {short}"
    change = await ctx.record_change(
        "save_memory",
        "memory.add",
        summary,
        target_id=mem_id,
        before=None,
        after={"id": mem_id, "text": row["text"]},
    )
    return {
        "ok": True,
        "change_id": str(change["id"]),
        "memory": {
            "id": mem_id,
            "text": row["text"],
            "created_at": row["created_at"].isoformat(),
        },
    }


async def undo_memory_add(hub, store, row, actor="riley"):
    deleted = await store.delete_memory(row["target_id"])
    if deleted is None:
        raise ToolError("Nothing left to undo; that memory is already gone.")


SAVE_MEMORY = Tool(
    name="save_memory",
    description=(
        "Save a lasting fact about Riley, his preferences, or his projects so it can be "
        "found later with search_history."
    ),
    parameters={
        "type": "object",
        "properties": {
            "text": {"type": "string", "description": "The fact to remember, written clearly."},
        },
        "required": ["text"],
    },
    mutates=True,
    fn=_save_memory,
)
