"""History search tool (from job 1), registered in hub/tools.py."""

from . import db
from .tools import Tool, ToolError


async def _search_history(ctx, args):
    query = args.get("query")
    if not isinstance(query, str) or not query.strip():
        raise ToolError("query must be a non-empty string")
    kind = args.get("kind")
    if kind is not None and kind not in db.SEARCH_KINDS:
        raise ToolError(f"kind must be one of {', '.join(db.SEARCH_KINDS)}")
    if ctx.emit is not None:
        await ctx.emit("searching")
    hits = await ctx.store.search(query, kind=kind, exclude_message_id=ctx.message_id)
    ctx.used_dates.update(h["date"] for h in hits if h.get("date"))
    return hits


SEARCH_HISTORY = Tool(
    name="search_history",
    description=(
        "Search older chat messages, tasks, schedule items, memories, and opinions by keyword. "
        "Use this when Riley asks about past conversations, tasks, scheduled items, saved memories, "
        "or non-core opinions not shown in the prompt."
    ),
    parameters={
        "type": "object",
        "properties": {
            "query": {"type": "string", "description": "Keywords to search for."},
            "kind": {
                "type": "string",
                "enum": list(db.SEARCH_KINDS),
                "description": "Optional filter: only search a single kind.",
            },
        },
        "required": ["query"],
    },
    mutates=False,
    fn=_search_history,
)
