"""Tests for Cassini files, prompts, opinions, editing, seeding, and forgetting (job 3)."""

import json
import pytest

from hub import db, prompts, tools
from test_hub import recv, send, signed_in, until


async def test_hub_loads_approved_system_prompt(stack):
    expected = prompts.PROMPTS_DIR.joinpath("system.md").read_text(encoding="utf-8").strip()
    assert stack.hub.system_prompt == expected
    assert "You are Cassini, a personal assistant running on Sir's own machines." in stack.hub.system_prompt
    assert "Never share what you know about Sir with anyone else." in stack.hub.system_prompt


async def test_prompt_assembly_order_with_fake_files(stack):
    store = stack.hub.store
    await store.set_cassini_file("soul.md", "FAKE_SOUL_LINE", who="riley", why="test")
    opinions = "\n".join(
        [f"[core] core_op_{i}" for i in range(75)] + ["non_core_op_extra"]
    )
    await store.set_cassini_file("opinions.md", opinions, who="cassini", why="test")
    await store.set_cassini_file("user.md", "FAKE_USER_LINE", who="riley", why="test")

    async with signed_in(stack) as ws:
        await send(ws, "hello cassini", mode="flint")
        await recv(ws)
        await until(ws, lambda e: e["type"] == "chat.reply")

    sent = stack.flint.requests[-1]["messages"]
    assert len(sent) == 2
    assert sent[0]["role"] == "system"
    sys_text = sent[0]["content"]
    idx_sys = sys_text.index("You are Cassini, a personal assistant")
    idx_soul = sys_text.index("FAKE_SOUL_LINE")
    idx_op = sys_text.index("core_op_0")
    idx_op_last = sys_text.index("core_op_74")
    idx_user = sys_text.index("FAKE_USER_LINE")
    assert idx_sys < idx_soul < idx_op < idx_op_last < idx_user
    assert "non_core_op_extra" not in sys_text
    assert sent[1]["role"] == "user"
    assert sent[1]["content"].startswith("[Current time:")
    assert sent[1]["content"].endswith("\nhello cassini")


async def test_cassini_files_keep_full_version_history(dsn):
    pool = await db.connect(dsn)
    store = db.Store(pool)
    try:
        assert await store.get_cassini_file("user.md") is None

        _, v1 = await store.set_cassini_file("user.md", "Likes coffee.", who="riley", why="Initial profile")
        _, v2 = await store.set_cassini_file("user.md", "Likes espresso.", who="cassini", why="Learned preference")
        _, v3 = await store.set_cassini_file("user.md", "Likes black espresso.", who="dreaming", why="Nightly review")

        assert await store.get_cassini_file("user.md") == "Likes black espresso."
        versions = await store.cassini_file_versions("user.md")
        assert [(v["text"], v["who"], v["why"]) for v in versions] == [
            ("Likes black espresso.", "dreaming", "Nightly review"),
            ("Likes espresso.", "cassini", "Learned preference"),
            ("Likes coffee.", "riley", "Initial profile"),
        ]
        old = await store.get_cassini_file_version(v1["id"])
        assert old["text"] == "Likes coffee."
    finally:
        await pool.close()


async def test_core_opinions_capped_at_75_and_rest_searchable(dsn):
    pool = await db.connect(dsn)
    store = db.Store(pool)
    try:
        entries = [(True, f"Core opinion {i} about systems") for i in range(75)]
        await store.set_cassini_file("opinions.md", prompts.format_opinions(entries), who="cassini", why="seed 75")

        # 76th core opinion is refused.
        too_many = entries + [(True, "76th core opinion about espresso")]
        with pytest.raises(ValueError, match="75"):
            await store.set_cassini_file("opinions.md", prompts.format_opinions(too_many), who="cassini", why="over")

        # Adding a 76th non-core opinion succeeds and is searchable via kind='opinions'.
        with_non_core = entries + [(False, "Espresso tastes better pulled at 9 bars.")]
        await store.set_cassini_file("opinions.md", prompts.format_opinions(with_non_core), who="cassini", why="non-core")
        hits = await store.search("espresso", kind="opinions")
        assert len(hits) == 1
        assert hits[0]["kind"] == "opinions"
        assert hits[0]["core"] is False
        assert "9 bars" in hits[0]["text"]

        # Demoting one core opinion frees a slot for a new core opinion.
        demoted = [(False, entries[0][1])] + entries[1:] + [(True, "New 75th core opinion on rust.")]
        await store.set_cassini_file("opinions.md", prompts.format_opinions(demoted), who="cassini", why="swap")
        assert len(prompts.core_opinions_block(await store.get_cassini_file("opinions.md")).splitlines()) == 75
    finally:
        await pool.close()


async def test_edit_user_soul_opinion_tools_and_undo(poly_stack):
    store = poly_stack.hub.store
    await store.set_cassini_file("user.md", "Lives in Canyon, TX.", who="riley", why="init")
    await store.set_cassini_file("soul.md", "Short and plain.", who="riley", why="init")

    poly_stack.hub.s.warm_on_sign_in = False
    async with signed_in(poly_stack) as ws:
        poly_stack.flint.turns = [
            {
                "think": [],
                "answer": [],
                "tool_calls": [
                    {
                        "id": "c_u",
                        "type": "function",
                        "function": {"name": "edit_user", "arguments": json.dumps({"text": "Lives in Canyon, TX.\nPrefers titanium accents.", "why": "noted preference"})},
                    },
                    {
                        "id": "c_s",
                        "type": "function",
                        "function": {"name": "edit_soul", "arguments": json.dumps({"text": "Short and plain.\nCalls Sir.", "why": "clarified address"})},
                    },
                    {
                        "id": "c_o",
                        "type": "function",
                        "function": {"name": "edit_opinion", "arguments": json.dumps({"action": "add", "opinion": "Orange belongs nowhere in UI.", "core": True, "why": "observed dislike"})},
                    },
                ],
            },
            {"think": [], "answer": ["Updated all three files."]},
        ]
        await send(ws, "update files", mode="flint")
        await recv(ws)
        reply = (await until(ws, lambda e: e["type"] == "chat.reply"))[-1]

        assert len(reply["changes"]) == 3
        assert await store.get_cassini_file("user.md") == "Lives in Canyon, TX.\nPrefers titanium accents."
        assert await store.get_cassini_file("soul.md") == "Short and plain.\nCalls Sir."
        assert "[core] Orange belongs nowhere in UI." in await store.get_cassini_file("opinions.md")

        # Undo all three and verify previous versions restored.
        for ch in reply["changes"]:
            await ws.send(json.dumps({"type": "tool.undo", "id": ch["id"]}))
            assert (await recv(ws))["type"] == "tool.undone"

    assert await store.get_cassini_file("user.md") == "Lives in Canyon, TX."
    assert await store.get_cassini_file("soul.md") == "Short and plain."
    assert await store.get_cassini_file("opinions.md") == ""
    assert await store.search("Orange", kind="opinions") == []


async def test_soul_seed_loads_once_and_never_overwrites_or_reads_again(dsn, monkeypatch):
    from hub.app import Hub, Settings

    seed_text = prompts.PROMPTS_DIR.joinpath("soul-seed.md").read_text(encoding="utf-8").strip()
    h1 = Hub(Settings({"CASSINI_DB_DSN": dsn, "CASSINI_FLINT_URL": ""}))
    await h1.startup()
    try:
        assert await h1.store.get_cassini_file("soul.md") == seed_text
        versions = await h1.store.cassini_file_versions("soul.md")
        assert len(versions) == 1
        assert versions[0]["who"] == "riley"

        await h1.store.set_cassini_file("soul.md", "Edited soul text.", who="cassini", why="grown")
    finally:
        await h1.shutdown()

    def must_not_read():
        raise AssertionError("soul-seed.md must never be read once soul.md exists")

    monkeypatch.setattr(prompts, "load_soul_seed", must_not_read)
    h2 = Hub(Settings({"CASSINI_DB_DSN": dsn, "CASSINI_FLINT_URL": ""}))
    await h2.startup()
    try:
        assert await h2.store.get_cassini_file("soul.md") == "Edited soul text."
    finally:
        await h2.shutdown()


async def test_forget_removes_line_from_current_and_all_versions_with_no_undo(poly_stack):
    store = poly_stack.hub.store
    poly_stack.hub.s.warm_on_sign_in = False

    async with signed_in(poly_stack) as ws:
        # Create two versions containing the line to forget.
        poly_stack.flint.turns = [
            {
                "think": [],
                "answer": [],
                "tool_calls": [{
                    "id": "c_u1",
                    "type": "function",
                    "function": {"name": "edit_user", "arguments": json.dumps({"text": "Line A\nSecret line B", "why": "v1"})},
                }],
            },
            {"think": [], "answer": ["Added."]},
        ]
        await send(ws, "add v1", mode="flint")
        await recv(ws)
        rep1 = (await until(ws, lambda e: e["type"] == "chat.reply"))[-1]
        edit_change_id = rep1["changes"][0]["id"]

        await store.set_cassini_file("user.md", "Line A\nSecret line B\nLine C", who="cassini", why="v2")
        versions_before = await store.cassini_file_versions("user.md")
        assert len(versions_before) == 2

        # Now call forget on "Secret line B".
        poly_stack.flint.turns = [
            {
                "think": [],
                "answer": [],
                "tool_calls": [{
                    "id": "c_forget",
                    "type": "function",
                    "function": {"name": "forget", "arguments": json.dumps({"name": "user.md", "line": "Secret line B"})},
                }],
            },
            {"think": [], "answer": ["Forgotten."]},
        ]
        await send(ws, "forget Secret line B", mode="flint")
        await recv(ws)
        rep_forget = (await until(ws, lambda e: e["type"] == "chat.reply"))[-1]

        assert "cannot be undone" in rep_forget["text"].lower()
        assert "changes" not in rep_forget  # forget adds no Undo button

        current = await store.get_cassini_file("user.md")
        assert current == "Line A\nLine C"
        versions_after = await store.cassini_file_versions("user.md")
        # No new version was added, and no past version still holds the line.
        assert len(versions_after) == len(versions_before)
        assert all("Secret line B" not in v["text"] for v in versions_after)

        # Undoing the earlier edit also cannot bring back "Secret line B".
        await ws.send(json.dumps({"type": "tool.undo", "id": edit_change_id}))
        ev = await recv(ws)
        assert ev["type"] in ("tool.undone", "error")
        assert "Secret line B" not in (await store.get_cassini_file("user.md"))




