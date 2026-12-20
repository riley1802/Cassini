"""Central tool registry for Cassini's Minty models.

Each job's tools live in their own module and register here with one line each
so concurrent work stays clean and merges without conflicts.
"""

from dataclasses import dataclass, field
import json

VALID_JSON_TYPES = {"string", "integer", "number", "boolean", "array", "object"}


class ToolError(Exception):
    """A tool input or execution problem that goes back to the model as JSON."""


@dataclass
class ToolContext:
    """State and helpers passed to a tool during one model turn."""

    hub: object
    store: object
    chat_id: object = None
    message_id: object = None
    dream_run_id: object = None
    emit: object = None
    actor: str = "flint"
    used_dates: set = field(default_factory=set)
    changes: list = field(default_factory=list)
    prompts: list = field(default_factory=list)

    def now(self):
        return self.hub.now() if self.hub is not None else None

    async def record_change(self, tool_name, kind, summary, *, target_id=None, before=None, after=None):
        row = await self.store.record_tool_change(
            tool_name,
            kind,
            summary,
            target_id=target_id,
            before=before,
            after=after,
            message_id=self.message_id,
            dream_run_id=self.dream_run_id,
            actor=self.actor,
        )
        self.changes.append({"id": str(row["id"]), "kind": kind, "summary": summary, "undone": False})
        return row


@dataclass(frozen=True)
class Tool:
    name: str
    description: str
    parameters: dict
    mutates: bool
    fn: object

    def schema(self):
        return {
            "type": "function",
            "function": {
                "name": self.name,
                "description": self.description,
                "parameters": self.parameters,
            },
        }


def validate_tool(tool):
    """Checks that a tool definition has a valid name, flag, callable, and OpenAI JSON schema."""
    if not isinstance(tool.name, str) or not tool.name.strip():
        raise ValueError("tool name must be a non-empty string")
    if not isinstance(tool.description, str) or not tool.description.strip():
        raise ValueError(f"{tool.name}: description must be a non-empty string")
    if not isinstance(tool.mutates, bool):
        raise ValueError(f"{tool.name}: mutates must be a bool")
    if not callable(tool.fn):
        raise ValueError(f"{tool.name}: fn must be callable")
    params = tool.parameters
    if not isinstance(params, dict) or params.get("type") != "object":
        raise ValueError(f"{tool.name}: parameters must be a JSON object schema")
    props = params.get("properties")
    if not isinstance(props, dict):
        raise ValueError(f"{tool.name}: parameters.properties must be a dict")
    for pname, spec in props.items():
        if not isinstance(spec, dict) or spec.get("type") not in VALID_JSON_TYPES:
            raise ValueError(f"{tool.name}: property {pname!r} has invalid type {spec!r}")
    required = params.get("required", [])
    if not isinstance(required, list) or any(r not in props for r in required):
        raise ValueError(f"{tool.name}: required keys must exist in properties")


class ToolRegistry:
    def __init__(self):
        self._tools = {}
        self._undo = {}

    def register(self, tool):
        validate_tool(tool)
        if tool.name in self._tools:
            raise ValueError(f"duplicate tool {tool.name!r}")
        self._tools[tool.name] = tool
        return tool

    def register_undo(self, kind, fn):
        if kind in self._undo:
            raise ValueError(f"duplicate undo handler {kind!r}")
        self._undo[kind] = fn
        return fn

    def get(self, name):
        return self._tools.get(name)

    def get_undo(self, kind):
        return self._undo.get(kind)

    def list(self):
        return list(self._tools.values())

    def schemas(self, names=None):
        if names is None:
            return [t.schema() for t in self._tools.values()]
        wanted = set(names)
        return [t.schema() for t in self._tools.values() if t.name in wanted]

    async def run(self, name, args, ctx):
        tool = self._tools.get(name)
        if tool is None:
            return json.dumps({"error": f"unknown tool {name!r}"})
        if not isinstance(args, dict):
            return json.dumps({"error": "arguments must be a JSON object"})
        try:
            result = await tool.fn(ctx, args)
        except ToolError as e:
            return json.dumps({"error": str(e)})
        return result if isinstance(result, str) else json.dumps(result)

    async def undo(self, change_id, hub, store, actor="riley"):
        row = await store.get_tool_change(change_id)
        if row is None:
            raise ToolError("That change does not exist.")
        if row["undone_at"] is not None:
            raise ToolError("That change was already undone.")
        handler = self._undo.get(row["kind"])
        if handler is None:
            raise ToolError("That change cannot be undone.")
        await handler(hub, store, row, actor=actor)
        updated = await store.mark_tool_change_undone(row["id"])
        if updated is None:
            raise ToolError("That change was already undone.")
        return {
            "id": str(row["id"]),
            "kind": row["kind"],
            "summary": row["summary"],
        }


REGISTRY = ToolRegistry()
register = REGISTRY.register
register_undo = REGISTRY.register_undo
list_tools = REGISTRY.list
schemas = REGISTRY.schemas
run = REGISTRY.run
undo = REGISTRY.undo

from . import tools_cards, tools_feeds, tools_files, tools_health, tools_history, tools_memory, tools_problems, tools_time, tools_web, tools_work  # noqa: E402

register(tools_history.SEARCH_HISTORY)
register(tools_time.CURRENT_TIME)
register(tools_work.LIST_TASKS)
register(tools_work.ADD_TASK)
register(tools_work.UPDATE_TASK)
register(tools_work.FINISH_TASK)
register(tools_work.LIST_SCHEDULE)
register(tools_work.ADD_SCHEDULE_ITEM)
register(tools_work.MOVE_SCHEDULE_ITEM)
register(tools_memory.SAVE_MEMORY)
register(tools_problems.LOG_PROBLEM)
register(tools_web.WEB_SEARCH)
register(tools_web.READ_WEBPAGE)
register(tools_files.EDIT_USER)
register(tools_files.EDIT_SOUL)
register(tools_files.EDIT_OPINION)
register(tools_files.FORGET)
register(tools_health.READ_HEALTH_PROFILE)
register(tools_health.EDIT_HEALTH_PROFILE)
register(tools_health.LOG_HEALTH)
register(tools_health.LIST_HEALTH_LOG)
register(tools_feeds.LIST_FEEDS)
register(tools_feeds.READ_FEED)
register(tools_feeds.ADD_FEED)
register(tools_feeds.EDIT_FEED)
register(tools_feeds.REMOVE_FEED)
register(tools_cards.MAKE_CARD)
register_undo("task.add", tools_work.undo_task_add)
register_undo("task.update", tools_work.undo_task_restore)
register_undo("task.finish", tools_work.undo_task_restore)
register_undo("schedule.add", tools_work.undo_schedule_add)
register_undo("schedule.move", tools_work.undo_schedule_move)
register_undo("memory.add", tools_memory.undo_memory_add)
register_undo("problem.add", tools_problems.undo_problem_add)
register_undo("file.edit", tools_files.undo_file_edit)
register_undo("health.log.add", tools_health.undo_health_log)
register_undo("health.plan.add", tools_health.undo_health_plan)
register_undo("health.plan.update", tools_health.undo_health_plan)
register_undo("feed.add", tools_feeds.undo_feed_add)
register_undo("feed.remove", tools_feeds.undo_feed_remove)
register_undo("feed.edit", tools_feeds.undo_feed_edit)
register_undo("card.request", tools_cards.undo_card_request)
