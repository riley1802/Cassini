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
        "save_memory",
        "log_problem",
        "web_search",
        "read_webpage",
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


async def test_reply_lists_changes_and_tool_undo_restores_every_kind(poly_stack):
    poly_stack.hub.s.warm_on_sign_in = False
    async with signed_in(poly_stack) as a, signed_in(poly_stack) as b:
        # 1) task.add -> tool.undo deletes task and broadcasts task.deleted + tool.undone
        poly_stack.flint.turns = [
            {
                "think": [],
                "answer": [],
                "tool_calls": [{
                    "id": "c_t_add",
                    "type": "function",
                    "function": {"name": "add_task", "arguments": json.dumps({"title": "Take out trash"})},
                }],
            },
            {"think": [], "answer": ["Added that task."]},
        ]
        await send(a, "add take out trash", mode="flint")
        await recv(a)
        await recv(b)
        events = await until(a, lambda e: e["type"] == "chat.reply")
        reply = events[-1]
        assert len(reply["changes"]) == 1
        ch_add = reply["changes"][0]
        assert ch_add["kind"] == "task.add"
        assert ch_add["summary"] == "Added task: Take out trash"
        assert ch_add["undone"] is False
        # Drain chat.changed + chat.reply on b
        await until(b, lambda e: e["type"] == "chat.reply")

        await a.send(json.dumps({"type": "tool.undo", "id": ch_add["id"]}))
        ev_a = [await recv(a), await recv(a)]
        ev_b = [await recv(b), await recv(b)]
        assert {e["type"] for e in ev_a} == {"task.deleted", "tool.undone"}
        assert {e["type"] for e in ev_b} == {"task.deleted", "tool.undone"}
        assert await poly_stack.hub.store.tasks() == []

        # Re-undoing fails cleanly.
        await a.send(json.dumps({"type": "tool.undo", "id": ch_add["id"]}))
        err = await recv(a)
        assert err["type"] == "error" and err["for"] == "tool.undo" and "already undone" in err["text"]

        # 2) task.update & task.finish undo
        task_row = await poly_stack.hub.store.add_task("Draft report", note="v1", status="todo")
        tid = str(task_row["id"])
        poly_stack.flint.turns = [
            {
                "think": [],
                "answer": [],
                "tool_calls": [
                    {
                        "id": "c_t_upd",
                        "type": "function",
                        "function": {"name": "update_task", "arguments": json.dumps({"id": tid, "title": "Final report", "note": "v2", "status": "working"})},
                    },
                    {
                        "id": "c_t_fin",
                        "type": "function",
                        "function": {"name": "finish_task", "arguments": json.dumps({"id": tid})},
                    },
                ],
            },
            {"think": [], "answer": ["Updated and finished."]},
        ]
        await send(a, "finish report", mode="flint")
        await recv(a)
        await recv(b)
        rep2 = (await until(a, lambda e: e["type"] == "chat.reply"))[-1]
        await until(b, lambda e: e["type"] == "chat.reply")
        ch_upd, ch_fin = rep2["changes"]

        # Undo finish -> back to working (not done)
        await a.send(json.dumps({"type": "tool.undo", "id": ch_fin["id"]}))
        und_fin = [await recv(a), await recv(a)]
        await until(b, lambda e: e["type"] == "tool.undone")
        t_after_fin = await poly_stack.hub.store.get_task(tid)
        assert t_after_fin["status"] == "working" and t_after_fin["done_at"] is None
        assert any(e["type"] == "task.changed" and e["task"]["status"] == "working" for e in und_fin)

        # Undo update -> back to Draft report, v1, todo
        await a.send(json.dumps({"type": "tool.undo", "id": ch_upd["id"]}))
        await until(a, lambda e: e["type"] == "tool.undone")
        await until(b, lambda e: e["type"] == "tool.undone")
        t_after_upd = await poly_stack.hub.store.get_task(tid)
        assert (t_after_upd["title"], t_after_upd["note"], t_after_upd["status"]) == ("Draft report", "v1", "todo")

        # 3) schedule.add & schedule.move undo
        sched_row = await poly_stack.hub.store.add_schedule_item(
            "session", "Study", date(2026, 12, 22), detail="Chapter 3"
        )
        sid = str(sched_row["id"])
        poly_stack.flint.turns = [
            {
                "think": [],
                "answer": [],
                "tool_calls": [
                    {
                        "id": "c_s_add",
                        "type": "function",
                        "function": {"name": "add_schedule_item", "arguments": json.dumps({"title": "Quiz", "kind": "due", "date": "2026-12-23"})},
                    },
                    {
                        "id": "c_s_mov",
                        "type": "function",
                        "function": {"name": "move_schedule_item", "arguments": json.dumps({"id": sid, "date": "2026-12-24", "time": "10:00"})},
                    },
                ],
            },
            {"think": [], "answer": ["Scheduled and moved."]},
        ]
        await send(a, "add quiz and move study", mode="flint")
        await recv(a)
        await recv(b)
        rep3 = (await until(a, lambda e: e["type"] == "chat.reply"))[-1]
        await until(b, lambda e: e["type"] == "chat.reply")
        ch_s_add, ch_s_mov = rep3["changes"]

        # Undo schedule.add -> item deleted
        await a.send(json.dumps({"type": "tool.undo", "id": ch_s_add["id"]}))
        und_s_add = [await recv(a), await recv(a)]
        await until(b, lambda e: e["type"] == "tool.undone")
        assert any(e["type"] == "schedule.deleted" for e in und_s_add)
        assert await poly_stack.hub.store.schedule_items(date(2026, 12, 23), date(2026, 12, 23)) == []

        # Undo schedule.move -> restored to 2026-12-22, all-day, Chapter 3
        await a.send(json.dumps({"type": "tool.undo", "id": ch_s_mov["id"]}))
        await until(a, lambda e: e["type"] == "tool.undone")
        await until(b, lambda e: e["type"] == "tool.undone")
        restored_s = await poly_stack.hub.store.get_schedule_item(sid)
        assert restored_s["on_date"] == date(2026, 12, 22)
        assert restored_s["at_time"] is None
        assert restored_s["detail"] == "Chapter 3"

        # Invalid or missing change id returns error
        await a.send(json.dumps({"type": "tool.undo", "id": "bad"}))
        assert (await recv(a))["type"] == "error"
        await a.send(json.dumps({"type": "tool.undo", "id": str(uuid.uuid4())}))
        assert (await recv(a))["type"] == "error"


async def test_save_memory_is_searchable_and_undoable(poly_stack):
    poly_stack.hub.s.warm_on_sign_in = False
    async with signed_in(poly_stack) as ws:
        poly_stack.flint.turns = [
            {
                "think": [],
                "answer": [],
                "tool_calls": [{
                    "id": "c_mem",
                    "type": "function",
                    "function": {"name": "save_memory", "arguments": json.dumps({"text": "Riley hates the color orange."})},
                }],
            },
            {"think": [], "answer": ["Remembered."]},
        ]
        await send(ws, "remember I hate orange", mode="flint")
        ack = await recv(ws)
        reply = (await until(ws, lambda e: e["type"] == "chat.reply"))[-1]

        assert len(reply["changes"]) == 1
        ch = reply["changes"][0]
        assert ch["kind"] == "memory.add"
        assert "Saved memory: Riley hates the color orange." == ch["summary"]

        rows = await poly_stack.hub.store.list_memories()
        assert len(rows) == 1
        assert rows[0]["text"] == "Riley hates the color orange."
        assert str(rows[0]["message_id"]) == ack["message_id"]

        # Searchable via Job 1's search_history tool.
        hits = await poly_stack.hub.store.search("orange", kind="memories")
        assert len(hits) == 1 and hits[0]["kind"] == "memories"
        assert "orange" in hits[0]["text"]
        assert "Riley hates the color orange." in [
            h["text"] for h in await poly_stack.hub.store.search("orange")
        ]

        # Undo deletes the memory from search.
        await ws.send(json.dumps({"type": "tool.undo", "id": ch["id"]}))
        assert (await recv(ws))["type"] == "tool.undone"
        assert await poly_stack.hub.store.search("orange", kind="memories") == []
        assert await poly_stack.hub.store.list_memories() == []


async def test_log_problem_stores_waiting_and_asks_fix_tonight(poly_stack):
    poly_stack.hub.s.warm_on_sign_in = False
    async with signed_in(poly_stack) as ws:
        poly_stack.flint.turns = [
            {
                "think": [],
                "answer": [],
                "tool_calls": [{
                    "id": "c_prob",
                    "type": "function",
                    "function": {"name": "log_problem", "arguments": json.dumps({"complaint": "Voice transcription drops the last word."})},
                }],
            },
            {"think": [], "answer": ["I logged that complaint."]},
        ]
        await send(ws, "Voice keeps dropping the last word", mode="flint")
        ack = await recv(ws)
        events = await until(ws, lambda e: e["type"] == "chat.reply")

    reply = events[-1]
    assert "Want me to fix this tonight?" in reply["text"]
    deltas = "".join(e["text"] for e in events if e["type"] == "chat.delta")
    assert deltas == reply["text"]
    assert len(reply["changes"]) == 1
    assert reply["changes"][0]["kind"] == "problem.add"

    problems = await poly_stack.hub.store.list_problems()
    assert len(problems) == 1
    assert problems[0]["complaint"] == "Voice transcription drops the last word."
    assert problems[0]["status"] == "waiting"
    assert str(problems[0]["message_id"]) == ack["message_id"]

    # Undo removes the problem entry.
    async with signed_in(poly_stack) as ws:
        await ws.send(json.dumps({"type": "tool.undo", "id": reply["changes"][0]["id"]}))
        assert (await recv(ws))["type"] == "tool.undone"
    assert await poly_stack.hub.store.list_problems() == []


async def test_web_search_and_read_webpage_with_fake_searxng_and_crawl4ai(poly_stack):
    from fastapi import FastAPI, Request
    from fastapi.responses import JSONResponse
    from conftest import free_port, serve

    searx_queries = []
    crawl_reqs = []

    searx = FastAPI()

    @searx.get("/search")
    async def search(q: str = "", format: str = ""):
        searx_queries.append((q, format))
        return {
            "results": [
                {"title": "Cassini docs", "url": "https://example.com/cassini", "content": "Overview snippet"},
                {"title": "Extra", "url": "https://example.com/extra", "content": "Extra snippet"},
            ]
        }

    crawl = FastAPI()

    @crawl.post("/crawl")
    async def crawl_page(request: Request):
        if request.headers.get("authorization") != "Bearer secret-crawl-token":
            return JSONResponse({"detail": "Authentication required"}, 401)
        body = await request.json()
        crawl_reqs.append(body["urls"])
        return {
            "success": True,
            "results": [
                {"url": u, "markdown": {"raw_markdown": f"# Page for {u}\nBody text."}}
                for u in body["urls"]
            ],
        }

    sp, cp = free_port(), free_port()
    s_srv, s_task = await serve(searx, sp)
    c_srv, c_task = await serve(crawl, cp)
    try:
        poly_stack.hub.s.searxng_url = f"http://127.0.0.1:{sp}"
        poly_stack.hub.s.crawl4ai_url = f"http://127.0.0.1:{cp}"
        poly_stack.hub.s.crawl4ai_key = "secret-crawl-token"
        poly_stack.hub.s.warm_on_sign_in = False

        async with signed_in(poly_stack) as ws:
            poly_stack.flint.turns = [
                {
                    "think": [],
                    "answer": [],
                    "tool_calls": [{
                        "id": "c_web",
                        "type": "function",
                        "function": {"name": "web_search", "arguments": json.dumps({"query": "cassini"})},
                    }],
                },
                {"think": [], "answer": ["Found Cassini docs."]},
            ]
            await send(ws, "search web for cassini", mode="flint")
            ack = await recv(ws)
            events = await until(ws, lambda e: e["type"] == "chat.reply")

        assert searx_queries == [("cassini", "json")]
        assert crawl_reqs == [["https://example.com/cassini"]]
        chat_reqs = [r for r in poly_stack.flint.requests if r.get("max_tokens") != 1]
        tool_out = json.loads(chat_reqs[1]["messages"][-1]["content"])
        assert tool_out["results"][0]["title"] == "Cassini docs"
        assert "Page for https://example.com/cassini" in tool_out["results"][0]["markdown"]
        assert "searching_web" in [e["stage"] for e in events if e["type"] == "flint.stage" and e["message_id"] == ack["message_id"]]

        # read_webpage directly and missing-token fallback
        ctx = tools.ToolContext(hub=poly_stack.hub, store=poly_stack.hub.store)
        page = json.loads(await tools.run("read_webpage", {"url": "https://example.com/extra"}, ctx))
        assert "Page for https://example.com/extra" in page["markdown"]

        poly_stack.hub.s.crawl4ai_key = None
        fallback = json.loads(await tools.run("web_search", {"query": "cassini"}, ctx))
        assert len(fallback["results"]) == 2
        assert "authentication" in fallback["crawl_error"].lower()
    finally:
        for srv, tsk in ((c_srv, c_task), (s_srv, s_task)):
            srv.should_exit = True
            await tsk






