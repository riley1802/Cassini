"""Tests for Cassini files, prompts, opinions, editing, seeding, and forgetting (job 3)."""

from hub import db, prompts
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
    assert sent[1] == {"role": "user", "content": "hello cassini"}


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
