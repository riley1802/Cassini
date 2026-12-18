"""Problems file tool for the self-fix loop (job 2 step 6), registered in hub/tools.py."""

from .tools import Tool, ToolError

MAX_COMPLAINT = 2000
FIX_TONIGHT_PROMPT = "Want me to fix this tonight?"


async def _log_problem(ctx, args):
    complaint = args.get("complaint")
    if not isinstance(complaint, str) or not complaint.strip():
        raise ToolError("complaint must be a non-empty string")
    complaint = complaint.strip()
    if len(complaint) > MAX_COMPLAINT:
        raise ToolError(f"complaint is longer than {MAX_COMPLAINT} characters")
    row = await ctx.store.add_problem(complaint, message_id=ctx.message_id, status="waiting")
    pid = str(row["id"])
    short = complaint if len(complaint) <= 80 else complaint[:77] + "..."
    summary = f"Logged problem: {short}"
    change = await ctx.record_change(
        "log_problem",
        "problem.add",
        summary,
        target_id=pid,
        before=None,
        after={"id": pid, "complaint": row["complaint"], "status": row["status"]},
    )
    if FIX_TONIGHT_PROMPT not in ctx.prompts:
        ctx.prompts.append(FIX_TONIGHT_PROMPT)
    return {
        "ok": True,
        "change_id": str(change["id"]),
        "problem": {
            "id": pid,
            "complaint": row["complaint"],
            "status": row["status"],
            "created_at": row["created_at"].isoformat(),
        },
        "ask_user": FIX_TONIGHT_PROMPT,
    }


async def undo_problem_add(hub, store, row, actor="riley"):
    deleted = await store.delete_problem(row["target_id"])
    if deleted is None:
        raise ToolError("Nothing left to undo; that problem entry is already gone.")


LOG_PROBLEM = Tool(
    name="log_problem",
    description=(
        "Log a complaint or bug Riley reports about Cassini into the problems file so it can "
        "be fixed later. After calling this, ask: 'Want me to fix this tonight?'"
    ),
    parameters={
        "type": "object",
        "properties": {
            "complaint": {"type": "string", "description": "What Riley complained about or wants fixed."},
        },
        "required": ["complaint"],
    },
    mutates=True,
    fn=_log_problem,
)
