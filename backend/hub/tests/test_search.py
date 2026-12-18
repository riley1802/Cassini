"""Keyword search in Postgres (step 3): tsvector columns + GIN indexes."""

from datetime import date, datetime, time, timedelta, timezone

import pytest

from hub import db


async def make_store(dsn):
    pool = await db.connect(dsn)
    return db.Store(pool)


async def test_schema_adds_tsvector_columns_and_gin_indexes(dsn):
    store = await make_store(dsn)
    try:
        cols = await store.pool.fetch(
            "SELECT table_name, data_type FROM information_schema.columns"
            " WHERE column_name = 'search' AND table_name = ANY($1)"
            " ORDER BY table_name",
            ["messages", "schedule_items", "tasks"],
        )
        assert [(r["table_name"], r["data_type"]) for r in cols] == [
            ("messages", "tsvector"),
            ("schedule_items", "tsvector"),
            ("tasks", "tsvector"),
        ]
        idxs = await store.pool.fetch(
            "SELECT indexname, indexdef FROM pg_indexes"
            " WHERE indexname = ANY($1) ORDER BY indexname",
            ["messages_search", "schedule_items_search", "tasks_search"],
        )
        assert len(idxs) == 3
        assert all("USING gin" in r["indexdef"] for r in idxs)
    finally:
        await store.pool.close()


async def test_finds_a_message_by_a_word_and_skips_unrelated_words(dsn):
    store = await make_store(dsn)
    try:
        chat_id, _ = await store.ensure_chat()
        t0 = datetime(2026, 12, 3, 18, 0, tzinfo=timezone.utc)
        mid = await store.add_message(chat_id, "riley", "Remember to renew the Vaultwarden certificate")
        await store.pool.execute("UPDATE messages SET created_at = $2 WHERE id = $1", mid, t0)
        await store.add_message(chat_id, "flint", "Got it, I will remind you next week.")

        found = await store.search("Vaultwarden")
        assert len(found) == 1
        assert found[0]["kind"] == "messages"
        assert found[0]["date"] == t0.astimezone().date().isoformat()
        assert "Vaultwarden" in found[0]["text"]

        assert await store.search("submarine") == []
        # Excluding the current message skips it.
        assert await store.search("Vaultwarden", exclude_message_id=mid) == []
    finally:
        await store.pool.close()


async def test_searches_tasks_and_schedule_and_caps_at_10(dsn):
    store = await make_store(dsn)
    try:
        chat_id, _ = await store.ensure_chat()
        t_task = await store.add_task("Fix printer", note="Replace toner cartridge")
        t_del = await store.add_task("Deleted printer task", note="toner")
        await store.delete_task(t_del["id"])
        await store.add_schedule_item(
            "reminder", "Call dentist", date(2026, 12, 3), time(14, 30), detail="Bring toner receipt"
        )

        # Searches both task title/note and schedule title/detail.
        hits = await store.search("toner")
        assert [(h["kind"], h["date"]) for h in hits] == [
            ("tasks", t_task["updated_at"].astimezone().date().isoformat()),
            ("schedule", "2026-12-03"),
        ]
        assert "Replace toner cartridge" in hits[0]["text"]
        assert "14:30" in hits[1]["text"]
        assert "Deleted printer task" not in [h["text"] for h in hits]

        # Optional kind filter narrows to one source.
        assert [h["kind"] for h in await store.search("toner", kind="schedule")] == ["schedule"]
        assert [h["kind"] for h in await store.search("toner", kind="tasks")] == ["tasks"]
        assert await store.search("toner", kind="messages") == []

        with pytest.raises(ValueError):
            await store.search("toner", kind="notes")

        # Capped at 10, newest first.
        base = datetime(2026, 12, 1, 12, 0, tzinfo=timezone.utc)
        for i in range(15):
            mid = await store.add_message(chat_id, "riley", f"telescope entry {i}")
            await store.pool.execute(
                "UPDATE messages SET created_at = $2 WHERE id = $1", mid, base + timedelta(hours=i)
            )
        many = await store.search("telescope")
        assert len(many) == 10
        assert [h["text"] for h in many] == [f"telescope entry {i}" for i in range(14, 4, -1)]
    finally:
        await store.pool.close()
