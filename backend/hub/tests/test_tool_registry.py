"""Tests for the central tool registry and Job 2 tools."""

from datetime import datetime, timezone
import json

from hub import tools
from test_hub import recv, send, signed_in, until


def test_registry_lists_tools_and_validates_every_schema():
    registered = tools.list_tools()
    names = [t.name for t in registered]
    assert {"search_history", "current_time"} <= set(names)
    assert len(names) == len(set(names))

    schemas = tools.schemas()
    assert len(schemas) == len(registered)
    for tool, schema in zip(registered, schemas):
        tools.validate_tool(tool)
        assert schema["type"] == "function"
        fn = schema["function"]
        assert fn["name"] == tool.name
        assert fn["description"] == tool.description
        assert fn["parameters"] == tool.parameters


async def test_registry_rejects_unknown_tool_and_non_object_args():
    ctx = tools.ToolContext(hub=None, store=None)
    missing = json.loads(await tools.run("does_not_exist", {}, ctx))
    assert "unknown tool" in missing["error"]
    bad_args = json.loads(await tools.run("search_history", ["not", "dict"], ctx))
    assert "JSON object" in bad_args["error"]


async def test_current_time_uses_america_chicago_with_frozen_clock(poly_stack):
    # 2026-12-17 20:15:30 UTC -> 14:15:30 CST (-06:00)
    poly_stack.hub.now = lambda: datetime(2026, 12, 17, 20, 15, 30, tzinfo=timezone.utc)
    poly_stack.flint.turns = [
        {
            "think": [],
            "answer": [],
            "tool_calls": [
                {"id": "call_time", "type": "function", "function": {"name": "current_time", "arguments": "{}"}}
            ],
        },
        {"think": [], "answer": ["It is 2:15 PM."]},
    ]
    poly_stack.hub.s.warm_on_sign_in = False
    async with signed_in(poly_stack) as ws:
        await send(ws, "What time is it?", mode="flint")
        await recv(ws)
        events = await until(ws, lambda e: e["type"] == "chat.reply")

    chat_reqs = [r for r in poly_stack.flint.requests if r.get("max_tokens") != 1]
    tool_msg = chat_reqs[1]["messages"][-1]
    payload = json.loads(tool_msg["content"])
    assert payload["date"] == "2026-12-17"
    assert payload["time"] == "14:15:30"
    assert payload["timezone"] == "America/Chicago"
    assert payload["day_of_week"] == "Thursday"
    assert payload["iso"] == "2026-12-17T14:15:30-06:00"
    assert events[-1]["text"] == "It is 2:15 PM."

    # Also verify CDT in July (-05:00).
    poly_stack.hub.now = lambda: datetime(2026, 7, 10, 20, 15, 30, tzinfo=timezone.utc)
    summer = json.loads(await tools.run("current_time", {}, tools.ToolContext(hub=poly_stack.hub, store=poly_stack.hub.store)))
    assert summer["iso"] == "2026-07-10T15:15:30-05:00"

