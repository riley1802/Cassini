"""Tests for Cassini files, prompts, opinions, editing, seeding, and forgetting (job 3)."""

from hub import db, prompts


async def test_hub_loads_approved_system_prompt(stack):
    expected = prompts.PROMPTS_DIR.joinpath("system.md").read_text(encoding="utf-8").strip()
    assert stack.hub.system_prompt == expected
    assert "You are Cassini, a personal assistant running on Sir's own machines." in stack.hub.system_prompt
    assert "Never share what you know about Sir with anyone else." in stack.hub.system_prompt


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
