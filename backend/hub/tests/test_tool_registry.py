"""Tests for the central tool registry and Job 2 tools."""

from datetime import date, datetime, timezone
import json
import uuid

from hub import tools
from test_hub import recv, send, signed_in, until


def test_registry_lists_tools_and_validates_every_schema():
    registered = tools.list_tools()
    names = [t.name for t in registered]
    assert {
        "search_history",
        "current_time",
        "list_tasks",
        "add_task",
        "update_task",
        "finish_task",
        "list_schedule",
        "add_schedule_item",
        "move_schedule_item",
    } <= set(names)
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


async def test_task_tools_record_changes_and_broadcast(poly_stack):
    poly_stack.hub.s.warm_on_sign_in = False
    async with signed_in(poly_stack) as ws:
        # 1) add_task via Flint
        poly_stack.flint.turns = [
            {
                "think": [],
                "answer": [],
                "tool_calls": [{
                    "id": "c_add",
                    "type": "function",
                    "function": {"name": "add_task", "arguments": json.dumps({"title": "Buy milk", "note": "2%"})},
                }],
            },
            {"think": [], "answer": ["Added Buy milk."]},
        ]
        await send(ws, "Add buy milk", mode="flint")
        ack1 = await recv(ws)
        events1 = await until(ws, lambda e: e["type"] == "chat.reply")

    changed1 = [e for e in events1 if e["type"] == "task.changed"]
    assert len(changed1) == 1
    task_id = changed1[0]["task"]["id"]
    assert changed1[0]["task"]["title"] == "Buy milk"
    assert changed1[0]["task"]["note"] == "2%"
    assert changed1[0]["task"]["by"] == "flint"

    changes1 = await poly_stack.hub.store.list_tool_changes(message_id=ack1["message_id"])
    assert len(changes1) == 1
    assert changes1[0]["kind"] == "task.add"
    assert changes1[0]["before"] is None
    assert changes1[0]["after"]["id"] == task_id
    assert str(changes1[0]["message_id"]) == ack1["message_id"]

    # 2) list_tasks, update_task, finish_task directly through tools.run & WebSocket broadcast
    async with signed_in(poly_stack) as ws:
        ctx = tools.ToolContext(hub=poly_stack.hub, store=poly_stack.hub.store, message_id=uuid.UUID(ack1["message_id"]))
        listed = json.loads(await tools.run("list_tasks", {"status": "open"}, ctx))
        assert [t["id"] for t in listed["tasks"]] == [task_id]

        upd = json.loads(await tools.run("update_task", {"id": task_id, "title": "Buy whole milk", "status": "working"}, ctx))
        assert upd["task"]["title"] == "Buy whole milk"
        assert upd["task"]["status"] == "working"
        ev_upd = await recv(ws)
        assert ev_upd["type"] == "task.changed" and ev_upd["task"]["title"] == "Buy whole milk"

        fin = json.loads(await tools.run("finish_task", {"id": task_id}, ctx))
        assert fin["task"]["status"] == "done"
        ev_fin = await recv(ws)
        assert ev_fin["type"] == "task.changed" and ev_fin["task"]["status"] == "done"

    all_changes = await poly_stack.hub.store.list_tool_changes(message_id=ack1["message_id"])
    assert [c["kind"] for c in all_changes] == ["task.add", "task.update", "task.finish"]
    assert all_changes[1]["before"]["title"] == "Buy milk"
    assert all_changes[1]["after"]["title"] == "Buy whole milk"
    assert all_changes[2]["before"]["status"] == "working"
    assert all_changes[2]["after"]["status"] == "done"


async def test_schedule_tools_record_changes_and_broadcast(poly_stack):
    poly_stack.hub.s.warm_on_sign_in = False
    async with signed_in(poly_stack) as ws:
        poly_stack.flint.turns = [
            {
                "think": [],
                "answer": [],
                "tool_calls": [{
                    "id": "c_sched_add",
                    "type": "function",
                    "function": {
                        "name": "add_schedule_item",
                        "arguments": json.dumps({
                            "title": "Dentist",
                            "kind": "reminder",
                            "date": "2026-12-20",
                            "time": "14:30",
                            "detail": "Room 4",
                        }),
                    },
                }],
            },
            {"think": [], "answer": ["Scheduled Dentist."]},
        ]
        await send(ws, "Remind me dentist Dec 20 2:30", mode="flint")
        ack = await recv(ws)
        events = await until(ws, lambda e: e["type"] == "chat.reply")

    changed = [e for e in events if e["type"] == "schedule.changed"]
    assert len(changed) == 1
    item_id = changed[0]["item"]["id"]
    assert (changed[0]["item"]["title"], changed[0]["item"]["date"], changed[0]["item"]["time"]) == (
        "Dentist", "2026-12-20", "14:30"
    )

    async with signed_in(poly_stack) as ws:
        ctx = tools.ToolContext(hub=poly_stack.hub, store=poly_stack.hub.store, message_id=uuid.UUID(ack["message_id"]))
        listed = json.loads(await tools.run("list_schedule", {"start_date": "2026-12-20", "days": 3}, ctx))
        assert [i["id"] for i in listed["items"]] == [item_id]

        moved = json.loads(await tools.run("move_schedule_item", {"id": item_id, "date": "2026-12-21", "time": "16:00"}, ctx))
        assert moved["item"]["date"] == "2026-12-21" and moved["item"]["time"] == "16:00"
        ev_move = await recv(ws)
        assert ev_move["type"] == "schedule.changed" and ev_move["item"]["date"] == "2026-12-21"

        bad_auto = json.loads(await tools.run("move_schedule_item", {"id": "run:nix-gc:2026-12-20T00:00", "date": "2026-12-21"}, ctx))
        assert "automatic" in bad_auto["error"]

    changes = await poly_stack.hub.store.list_tool_changes(message_id=ack["message_id"])
    assert [c["kind"] for c in changes] == ["schedule.add", "schedule.move"]
    assert changes[1]["before"]["date"] == "2026-12-20"
    assert changes[1]["after"]["date"] == "2026-12-21"


