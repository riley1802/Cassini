"""Tasks over the socket: Riley's own to-dos added, ticked, un-ticked and
deleted from the app, and agents' tasks, which he can tick but not delete."""

import json
import uuid

from test_hub import recv, signed_in


async def ask(ws, **msg):
    await ws.send(json.dumps(msg))
    return await recv(ws)


async def add(ws, title, **extra):
    return await ask(ws, type="task.add", client_id=str(uuid.uuid4()), title=title, **extra)


async def test_add_list_and_resend(stack):
    async with signed_in(stack) as ws:
        msg = {"type": "task.add", "client_id": "c-1", "title": "  Buy milk ", "note": "2%"}
        ack = await ask(ws, **msg)
        assert ack["type"] == "task.ack" and ack["client_id"] == "c-1"
        task = ack["task"]
        assert task["title"] == "Buy milk" and task["note"] == "2%"
        assert task["status"] == "todo" and task["owner"] == "riley" and task["by"] == "riley"
        uuid.UUID(task["id"])

        # A resend after a dropped connection adds nothing.
        again = await ask(ws, **msg)
        assert again["duplicate"] is True and again["task"]["id"] == task["id"]

        listed = await ask(ws, type="tasks.list")
        assert listed["type"] == "tasks"
        assert [t["id"] for t in listed["items"]] == [task["id"]]


async def test_other_devices_hear_about_changes(stack):
    async with signed_in(stack) as a, signed_in(stack) as b:
        ack = await add(a, "Call the dentist")
        changed = await recv(b)
        assert changed == {"type": "task.changed", "task": ack["task"]}

        tid = ack["task"]["id"]
        await a.send(json.dumps({"type": "task.done", "id": tid}))
        for ws in (a, b):
            ev = await recv(ws)
            assert ev["type"] == "task.changed" and ev["task"]["status"] == "done"
            assert ev["task"]["done_at"] is not None

        await a.send(json.dumps({"type": "task.delete", "id": tid}))
        for ws in (a, b):
            assert await recv(ws) == {"type": "task.deleted", "id": tid}

        assert (await ask(a, type="tasks.list"))["items"] == []


async def test_untick_puts_it_back(stack):
    async with signed_in(stack) as ws:
        tid = (await add(ws, "Mine"))["task"]["id"]
        assert (await ask(ws, type="task.done", id=tid))["task"]["status"] == "done"
        back = (await ask(ws, type="task.done", id=tid, done=False))["task"]
        assert back["status"] == "todo" and back["done_at"] is None


async def test_agent_task_can_be_ticked_but_not_deleted(stack):
    row = await stack.hub.store.add_task("Build the router", owner="flint", created_by="hub",
                                         status="working", note="Writing examples")
    tid = str(row["id"])
    async with signed_in(stack) as ws:
        listed = (await ask(ws, type="tasks.list"))["items"]
        assert listed[0]["owner"] == "flint" and listed[0]["status"] == "working"

        err = await ask(ws, type="task.delete", id=tid)
        assert err["type"] == "error" and err["for"] == "task.delete" and err["id"] == tid
        assert "agent" in err["text"]

        assert (await ask(ws, type="task.done", id=tid))["task"]["status"] == "done"
        # Un-ticking goes back to what it was, not to a to-do.
        assert (await ask(ws, type="task.done", id=tid, done=False))["task"]["status"] == "working"


async def test_bad_requests(stack):
    async with signed_in(stack) as ws:
        for msg, words in [
            ({"type": "task.add", "client_id": "x", "title": "  "}, "title is empty"),
            ({"type": "task.add", "title": "No id"}, "client_id"),
            ({"type": "task.add", "client_id": "y", "title": "x" * 501}, "longer"),
            ({"type": "task.done", "id": "not-a-uuid"}, "not a task id"),
            ({"type": "task.done", "id": str(uuid.uuid4())}, "gone"),
            ({"type": "task.delete", "id": str(uuid.uuid4())}, "gone"),
        ]:
            err = await ask(ws, **msg)
            assert err["type"] == "error" and words in err["text"], (msg, err)


async def test_deleted_task_is_gone_twice(stack):
    async with signed_in(stack) as ws:
        tid = (await add(ws, "Once"))["task"]["id"]
        assert (await ask(ws, type="task.delete", id=tid))["type"] == "task.deleted"
        err = await ask(ws, type="task.delete", id=tid)
        assert err["type"] == "error" and "gone" in err["text"]


async def test_old_done_tasks_drop_off_the_list(stack):
    async with signed_in(stack) as ws:
        old = (await add(ws, "Done long ago"))["task"]["id"]
        new = (await add(ws, "Done today"))["task"]["id"]
        for tid in (old, new):
            await ask(ws, type="task.done", id=tid)
        await stack.hub.store.pool.execute(
            "UPDATE tasks SET done_at = now() - interval '15 days' WHERE id = $1", uuid.UUID(old))
        ids = [t["id"] for t in (await ask(ws, type="tasks.list"))["items"]]
        assert ids == [new]


async def test_events_are_kept(stack):
    async with signed_in(stack) as ws:
        tid = (await add(ws, "Track me"))["task"]["id"]
        await ask(ws, type="task.done", id=tid)
        await ask(ws, type="task.delete", id=tid)
    kinds = await stack.hub.store.pool.fetch(
        "SELECT kind, actor FROM task_events WHERE task_id = $1 ORDER BY id", uuid.UUID(tid))
    assert [(r["kind"], r["actor"]) for r in kinds] == [
        ("added", "riley"), ("status", "riley"), ("deleted", "riley")]


async def test_needs_sign_in(stack):
    from websockets.asyncio.client import connect

    async with connect(stack.url) as ws:
        assert (await recv(ws))["type"] == "ready"
        err = await ask(ws, type="tasks.list")
        assert err["reason"] == "sign_in_first"
