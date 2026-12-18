"""Tools to edit user.md, soul.md, and opinions.md with Undo (job 3 step 5)."""

from . import prompts
from .tools import Tool, ToolError

MAX_FILE_CHARS = 32000
MAX_WHY = 300
FORGETTABLE_FILES = ("user.md", "soul.md", "opinions.md", "health.md")
FORGET_NOTE = "This cannot be undone."


def _req_str(args, field, limit):
    val = args.get(field)
    if not isinstance(val, str) or not val.strip():
        raise ToolError(f"{field} must be a non-empty string")
    val = val.strip()
    if len(val) > limit:
        raise ToolError(f"{field} is longer than {limit} characters")
    return val


async def edit_cassini_file(ctx, *, name, new_text, why, tool_name, summary):
    old_text = await ctx.store.get_cassini_file(name)
    file_who = "dreaming" if ctx.actor == "dreaming" else "cassini"
    try:
        _, ver = await ctx.store.set_cassini_file(name, new_text, who=file_who, why=why)
    except ValueError as e:
        raise ToolError(str(e)) from None
    change = await ctx.record_change(
        tool_name,
        "file.edit",
        summary,
        target_id=name,
        before={"name": name, "text": old_text},
        after={"name": name, "text": new_text, "version_id": ver["id"]},
    )
    return {
        "ok": True,
        "change_id": str(change["id"]),
        "file": name,
        "version_id": ver["id"],
    }


async def _edit_user(ctx, args):
    text = _req_str(args, "text", MAX_FILE_CHARS)
    why = _req_str(args, "why", MAX_WHY)
    short = why if len(why) <= 60 else why[:57] + "..."
    return await edit_cassini_file(
        ctx,
        name="user.md",
        new_text=text,
        why=why,
        tool_name="edit_user",
        summary=f"Updated user.md: {short}",
    )


async def _edit_soul(ctx, args):
    text = _req_str(args, "text", MAX_FILE_CHARS)
    why = _req_str(args, "why", MAX_WHY)
    short = why if len(why) <= 60 else why[:57] + "..."
    return await edit_cassini_file(
        ctx,
        name="soul.md",
        new_text=text,
        why=why,
        tool_name="edit_soul",
        summary=f"Updated soul.md: {short}",
    )


async def _edit_opinion(ctx, args):
    action = args.get("action")
    if action not in ("add", "promote", "demote", "remove", "replace"):
        raise ToolError("action must be one of add, promote, demote, remove, replace")
    opinion = _req_str(args, "opinion", 500)
    if "\n" in opinion:
        raise ToolError("opinion must be a single line")
    if opinion.startswith(prompts.CORE_PREFIX):
        opinion = opinion[len(prompts.CORE_PREFIX):].strip()
    why = _req_str(args, "why", MAX_WHY)

    raw = await ctx.store.get_cassini_file("opinions.md")
    entries = prompts.parse_opinions(raw)

    if action == "add":
        core = args.get("core", True)
        if not isinstance(core, bool):
            raise ToolError("core must be true or false")
        if any(text == opinion for _, text in entries):
            raise ToolError("that opinion already exists; use promote, demote, or replace")
        entries.append((core, opinion))
    elif action in ("promote", "demote"):
        target_core = action == "promote"
        idx = next((i for i, (_, t) in enumerate(entries) if t == opinion), None)
        if idx is None:
            raise ToolError("opinion not found")
        entries[idx] = (target_core, opinion)
    elif action == "remove":
        new_entries = [(c, t) for c, t in entries if t != opinion]
        if len(new_entries) == len(entries):
            raise ToolError("opinion not found")
        entries = new_entries
    elif action == "replace":
        old_opinion = _req_str(args, "old_opinion", 500)
        if old_opinion.startswith(prompts.CORE_PREFIX):
            old_opinion = old_opinion[len(prompts.CORE_PREFIX):].strip()
        idx = next((i for i, (_, t) in enumerate(entries) if t == old_opinion), None)
        if idx is None:
            raise ToolError("old_opinion not found")
        core = args.get("core", entries[idx][0])
        if not isinstance(core, bool):
            raise ToolError("core must be true or false")
        entries[idx] = (core, opinion)

    new_text = prompts.format_opinions(entries)
    short = opinion if len(opinion) <= 55 else opinion[:52] + "..."
    return await edit_cassini_file(
        ctx,
        name="opinions.md",
        new_text=new_text,
        why=why,
        tool_name="edit_opinion",
        summary=f"Updated opinions.md ({action}): {short}",
    )


async def undo_file_edit(hub, store, row, actor="riley"):
    before = row["before"]
    if not isinstance(before, dict) or "name" not in before:
        raise ToolError("Cannot restore that file; no previous version was saved.")
    prev_text = before.get("text")
    try:
        await store.set_cassini_file(
            before["name"],
            "" if prev_text is None else prev_text,
            who="riley",
            why="Undid edit",
        )
    except ValueError as e:
        raise ToolError(str(e)) from None


async def _forget(ctx, args):
    name = args.get("name")
    if name not in FORGETTABLE_FILES:
        raise ToolError(f"name must be one of {', '.join(FORGETTABLE_FILES)}")
    line = _req_str(args, "line", 1000)
    if "\n" in line:
        raise ToolError("line must be a single exact line")
    res = await ctx.store.forget_file_line(name, line)
    if not res["matched"]:
        raise ToolError(f"Exact line not found in {name} or its history.")
    if FORGET_NOTE not in ctx.prompts:
        ctx.prompts.append(FORGET_NOTE)
    return {
        "ok": True,
        "file": name,
        "versions_updated": res["versions_updated"],
        "undoable": False,
        "note": FORGET_NOTE,
    }


EDIT_USER = Tool(
    name="edit_user",
    description="Update user.md (what Cassini knows about Riley). Keeps full history and shows Undo.",
    parameters={
        "type": "object",
        "properties": {
            "text": {"type": "string", "description": "Full updated markdown text for user.md."},
            "why": {"type": "string", "description": "Short one-line reason for the change."},
        },
        "required": ["text", "why"],
    },
    mutates=True,
    fn=_edit_user,
)

EDIT_SOUL = Tool(
    name="edit_soul",
    description="Update soul.md (Cassini's character and how it talks). Keeps full history and shows Undo.",
    parameters={
        "type": "object",
        "properties": {
            "text": {"type": "string", "description": "Full updated markdown text for soul.md."},
            "why": {"type": "string", "description": "Short one-line reason for the change."},
        },
        "required": ["text", "why"],
    },
    mutates=True,
    fn=_edit_soul,
)

EDIT_OPINION = Tool(
    name="edit_opinion",
    description=(
        "Add, promote, demote, replace, or remove a single-line opinion in opinions.md "
        "(up to 75 core opinions; the rest stay searchable). Keeps full history and shows Undo."
    ),
    parameters={
        "type": "object",
        "properties": {
            "action": {"type": "string", "enum": ["add", "promote", "demote", "remove", "replace"]},
            "opinion": {"type": "string", "description": "Single-line opinion text."},
            "core": {"type": "boolean", "description": "True for core (always in prompt, max 75); false for searchable."},
            "old_opinion": {"type": "string", "description": "Required when action is replace."},
            "why": {"type": "string", "description": "Short one-line reason for the change."},
        },
        "required": ["action", "opinion", "why"],
    },
    mutates=True,
    fn=_edit_opinion,
)

FORGET = Tool(
    name="forget",
    description=(
        "Permanently forget an exact line from user.md, soul.md, opinions.md, or health.md "
        "and remove it from every past version with no Undo."
    ),
    parameters={
        "type": "object",
        "properties": {
            "name": {"type": "string", "enum": list(FORGETTABLE_FILES)},
            "line": {"type": "string", "description": "The exact line to remove outright."},
        },
        "required": ["name", "line"],
    },
    mutates=True,
    fn=_forget,
)
