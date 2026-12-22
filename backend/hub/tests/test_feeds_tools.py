"""FreshRSS chat tools and Undo round trips."""

import tempfile
from pathlib import Path

from conftest import MODE_MODELS, _stack, free_port, serve
from fake_freshrss import FakeFreshRSS, RSS
from hub.tools import ToolContext, ToolError
from hub import tools


async def _feeds_stack(dsn):
    fake = FakeFreshRSS()
    port = free_port()
    server, task = await serve(fake.app, port)
    pw = Path(tempfile.mkdtemp()) / "freshrss"
    pw.write_text(fake.password + "\n")
    env = {
        "CASSINI_MODE_MODELS": MODE_MODELS,
        "CASSINI_FRESHRSS_URL": f"http://127.0.0.1:{port}",
        "CASSINI_FRESHRSS_PASSWORD_FILE": str(pw),
        "CASSINI_CARDS_WATCH_EVERY": "0",
    }
    cm = _stack(dsn, env, polystrata=True)
    stack = await cm.__aenter__()
    return stack, cm, server, task, fake, port


async def test_tools_report_not_set_up_without_password(dsn):
    async with _stack(dsn, {"CASSINI_CARDS_WATCH_EVERY": "0"}) as stack:
        ctx = ToolContext(hub=stack.hub, store=stack.hub.store)
        try:
            await tools.run("list_feeds", {}, ctx)
            raised = None
        except Exception as e:  # tools.run returns JSON errors, doesn't raise
            raised = e
        result = await tools.run("list_feeds", {}, ctx)
        assert "FreshRSS not set up" in result
        assert raised is None


async def test_add_edit_remove_undo_round_trips(dsn):
    stack, cm, server, task, fake, port = await _feeds_stack(dsn)
    try:
        ctx = ToolContext(hub=stack.hub, store=stack.hub.store, actor="flint")
        listed = await tools.run("list_feeds", {}, ctx)
        assert "Self-Host Weekly" in listed
        items = await tools.run("read_feed", {"category": "Self-hosting", "limit": 5}, ctx)
        assert "A new self-host release" in items

        added = await tools.run(
            "add_feed",
            {"url": f"http://127.0.0.1:{port}/feed.xml", "category": "Gaming"},
            ctx,
        )
        assert "Added feed" in added
        feed_id = ctx.changes[-1]["id"]
        change_id = ctx.changes[-1]["id"]
        # Undo add -> feed gone
        await tools.undo(change_id, stack.hub, stack.hub.store)
        titles = [f["title"] for f in await stack.hub.freshrss.list_feeds()]
        assert "Added feed" not in titles

        # add again, edit, undo edit
        ctx.changes.clear()
        await tools.run(
            "add_feed",
            {"url": f"http://127.0.0.1:{port}/feed.xml", "category": "Gaming"},
            ctx,
        )
        feeds = await stack.hub.freshrss.list_feeds()
        added_feed = next(f for f in feeds if f["url"].endswith("/feed.xml"))
        ctx.changes.clear()
        edited = await tools.run(
            "edit_feed",
            {"feed_id": added_feed["id"], "title": "Renamed feed", "category": "Self-hosting"},
            ctx,
        )
        assert "Renamed feed" in edited
        await tools.undo(ctx.changes[-1]["id"], stack.hub, stack.hub.store)
        restored = next(f for f in await stack.hub.freshrss.list_feeds() if f["id"] == added_feed["id"])
        assert restored["title"] == "Added feed"

        ctx.changes.clear()
        removed = await tools.run("remove_feed", {"feed_id": added_feed["id"]}, ctx)
        assert "Removed feed" in removed
        await tools.undo(ctx.changes[-1]["id"], stack.hub, stack.hub.store)
        urls = [f["url"] for f in await stack.hub.freshrss.list_feeds()]
        assert any(u.endswith("/feed.xml") for u in urls)
    finally:
        await cm.__aexit__(None, None, None)
        server.should_exit = True
        await task


async def test_add_feed_rejects_non_feed_url(dsn):
    stack, cm, server, task, fake, port = await _feeds_stack(dsn)
    try:
        ctx = ToolContext(hub=stack.hub, store=stack.hub.store)
        result = await tools.run(
            "add_feed",
            {"url": f"http://127.0.0.1:{port}/reader/api/0/token", "category": "Gaming"},
            ctx,
        )
        assert "error" in result
        assert fake.added == []
    finally:
        await cm.__aexit__(None, None, None)
        server.should_exit = True
        await task
_ = RSS
_ = Path
_ = ToolError
