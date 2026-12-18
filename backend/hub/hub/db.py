"""The hub's database: the "jarvis" database in the desktop's Postgres.

Schema changes are numbered steps in MIGRATIONS, applied in order at start,
each in its own transaction, under an advisory lock so two starts can't race.
A step that has run is never edited; a change is a new step at the end.
"""

from datetime import datetime, time
import json
import uuid

import asyncpg

from . import prompts

# Agents: everything that can write a message has an id (plan item 2).
AGENTS = [
    ("riley", "person", "Riley"),
    ("hub", "service", "Cassini hub"),
    ("router", "model", "Message router"),
    ("flint", "model", "Flint on Minty"),
    ("phone-fast", "model", "Phone fast model (LFM3-1.7B)"),
    ("phone-smart", "model", "Phone smart model (Spark-X2.6-4B)"),
    ("dreaming", "service", "Nightly dreaming"),
]

MODES = ("auto", "fast", "smart", "flint")

MIGRATIONS = [
    # 1: channels, agents, chats, messages. Only the "everything" channel
    # exists for now (plan item 19), but every row carries its channel.
    """
    CREATE TABLE channels (
        id         text PRIMARY KEY,
        name       text NOT NULL,
        created_at timestamptz NOT NULL DEFAULT now()
    );
    INSERT INTO channels (id, name) VALUES ('everything', 'Everything');

    CREATE TABLE agents (
        id         text PRIMARY KEY,
        kind       text NOT NULL CHECK (kind IN ('person', 'service', 'model')),
        name       text NOT NULL,
        created_at timestamptz NOT NULL DEFAULT now()
    );

    CREATE TABLE chats (
        id         uuid PRIMARY KEY,
        channel_id text NOT NULL REFERENCES channels (id),
        title      text,
        mode       text NOT NULL DEFAULT 'auto'
                   CHECK (mode IN ('auto', 'fast', 'smart', 'flint')),
        created_at timestamptz NOT NULL DEFAULT now(),
        updated_at timestamptz NOT NULL DEFAULT now()
    );

    CREATE TABLE messages (
        id          uuid PRIMARY KEY,
        chat_id     uuid NOT NULL REFERENCES chats (id) ON DELETE CASCADE,
        channel_id  text NOT NULL REFERENCES channels (id),
        author      text NOT NULL REFERENCES agents (id),
        reply_to    uuid REFERENCES messages (id) ON DELETE SET NULL,
        client_id   text UNIQUE,
        text        text NOT NULL,
        -- For Riley's messages: where it went and who decided.
        route       text CHECK (route IN ('phone', 'flint')),
        route_model text CHECK (route_model IN ('fast', 'smart')),
        route_by    text CHECK (route_by IN ('router', 'riley')),
        router      jsonb,
        created_at  timestamptz NOT NULL DEFAULT now()
    );
    CREATE INDEX messages_chat_time ON messages (chat_id, created_at);
    """,
    # 2: sign-in (plan item 12; hub/auth.py). One person, so one PIN row
    # and one passkey user handle; any number of passkeys.
    """
    CREATE TABLE auth_pin (
        id           int PRIMARY KEY CHECK (id = 1),
        hash         bytea NOT NULL,
        salt         bytea NOT NULL,
        failed       int NOT NULL DEFAULT 0,
        locked_until timestamptz,
        changed_at   timestamptz NOT NULL DEFAULT now()
    );

    CREATE TABLE auth_user (
        id     int PRIMARY KEY CHECK (id = 1),
        handle bytea NOT NULL
    );

    CREATE TABLE passkeys (
        credential_id bytea PRIMARY KEY,
        public_key    bytea NOT NULL,
        sign_count    bigint NOT NULL DEFAULT 0,
        name          text NOT NULL,
        backed_up     boolean NOT NULL DEFAULT false,
        created_at    timestamptz NOT NULL DEFAULT now(),
        last_used_at  timestamptz
    );

    -- Every sign-in try, right or wrong; no PINs or keys, only the outcome.
    CREATE TABLE auth_events (
        id     bigserial PRIMARY KEY,
        at     timestamptz NOT NULL DEFAULT now(),
        method text NOT NULL,
        ok     boolean NOT NULL,
        reason text
    );
    """,
    # 3: sign-ins that last until the app closes (Riley's pick, Dec 2 2026).
    # Only a hash of each resume token is kept.
    """
    CREATE TABLE auth_sessions (
        token_hash   bytea PRIMARY KEY,
        method       text NOT NULL,
        created_at   timestamptz NOT NULL DEFAULT now(),
        last_used_at timestamptz NOT NULL DEFAULT now()
    );
    """,
    # 4: Tasks and Schedule on real data (Riley's picks, Dec 3 2026).
    # Tasks: agents' work and Riley's own to-dos, one table; `owner` says
    # whose it is. A deleted task is only marked, so its events stay.
    # Schedule: what Riley or an agent added. Times are Riley's local wall
    # clock (the hub's time zone), as the app shows them. The desktop's
    # timed jobs are not stored here; hub/schedule.py reads them from systemd.
    """
    CREATE TABLE tasks (
        id         uuid PRIMARY KEY,
        channel_id text NOT NULL REFERENCES channels (id),
        owner      text NOT NULL REFERENCES agents (id),
        created_by text NOT NULL REFERENCES agents (id),
        client_id  text UNIQUE,
        title      text NOT NULL,
        note       text,
        status     text NOT NULL DEFAULT 'todo' CHECK (status IN
                   ('todo', 'needs_input', 'ready_for_review', 'working', 'waiting', 'done')),
        created_at timestamptz NOT NULL DEFAULT now(),
        updated_at timestamptz NOT NULL DEFAULT now(),
        done_at    timestamptz,
        deleted_at timestamptz
    );
    CREATE INDEX tasks_live ON tasks (updated_at DESC) WHERE deleted_at IS NULL;

    -- What happened to each task, by whom: added, status, note, deleted.
    CREATE TABLE task_events (
        id      bigserial PRIMARY KEY,
        task_id uuid NOT NULL REFERENCES tasks (id) ON DELETE CASCADE,
        at      timestamptz NOT NULL DEFAULT now(),
        actor   text NOT NULL REFERENCES agents (id),
        kind    text NOT NULL CHECK (kind IN ('added', 'status', 'note', 'deleted')),
        detail  jsonb
    );
    CREATE INDEX task_events_task ON task_events (task_id, at);

    CREATE TABLE schedule_items (
        id         uuid PRIMARY KEY,
        channel_id text NOT NULL REFERENCES channels (id),
        created_by text NOT NULL REFERENCES agents (id),
        client_id  text UNIQUE,
        kind       text NOT NULL CHECK (kind IN ('session', 'due', 'reminder')),
        title      text NOT NULL,
        detail     text,
        on_date    date NOT NULL,
        at_time    time,
        created_at timestamptz NOT NULL DEFAULT now()
    );
    CREATE INDEX schedule_items_date ON schedule_items (on_date, at_time);
    """,
    # 5: keyword search (tsvector + GIN) across messages, tasks and schedule items.
    """
    ALTER TABLE messages
        ADD COLUMN search tsvector GENERATED ALWAYS AS (to_tsvector('english', text)) STORED;
    CREATE INDEX messages_search ON messages USING GIN (search);

    ALTER TABLE tasks
        ADD COLUMN search tsvector GENERATED ALWAYS AS (
            to_tsvector('english', title) || to_tsvector('english', coalesce(note, ''))
        ) STORED;
    CREATE INDEX tasks_search ON tasks USING GIN (search);

    ALTER TABLE schedule_items
        ADD COLUMN search tsvector GENERATED ALWAYS AS (
            to_tsvector('english', title) || to_tsvector('english', coalesce(detail, ''))
        ) STORED;
    CREATE INDEX schedule_items_search ON schedule_items USING GIN (search);
    """,
    # 6: tool changes log for Undo and morning summaries (job 2 step 3).
    """
    CREATE TABLE tool_changes (
        id         uuid PRIMARY KEY,
        message_id uuid REFERENCES messages (id) ON DELETE SET NULL,
        actor      text NOT NULL REFERENCES agents (id),
        tool       text NOT NULL,
        kind       text NOT NULL,
        target_id  text,
        summary    text NOT NULL,
        before     jsonb,
        after      jsonb,
        undone_at  timestamptz,
        created_at timestamptz NOT NULL DEFAULT now()
    );
    CREATE INDEX tool_changes_msg ON tool_changes (message_id, created_at);
    CREATE INDEX tool_changes_pending ON tool_changes (created_at) WHERE undone_at IS NULL;
    """,
    # 7: saved memories table with keyword search (job 2 step 5).
    """
    CREATE TABLE memories (
        id         uuid PRIMARY KEY,
        channel_id text NOT NULL REFERENCES channels (id),
        message_id uuid REFERENCES messages (id) ON DELETE SET NULL,
        text       text NOT NULL,
        created_at timestamptz NOT NULL DEFAULT now(),
        deleted_at timestamptz,
        search     tsvector GENERATED ALWAYS AS (to_tsvector('english', text)) STORED
    );
    CREATE INDEX memories_search ON memories USING GIN (search);
    CREATE INDEX memories_live ON memories (created_at DESC) WHERE deleted_at IS NULL;
    """,
    # 8: problems file table for the self-fix loop (job 2 step 6).
    """
    CREATE TABLE problems (
        id         uuid PRIMARY KEY,
        message_id uuid REFERENCES messages (id) ON DELETE SET NULL,
        complaint  text NOT NULL,
        status     text NOT NULL DEFAULT 'waiting'
                   CHECK (status IN ('waiting', 'approved', 'fixing', 'fixed', 'dismissed')),
        created_at timestamptz NOT NULL DEFAULT now(),
        updated_at timestamptz NOT NULL DEFAULT now(),
        deleted_at timestamptz
    );
    CREATE INDEX problems_live ON problems (created_at DESC) WHERE deleted_at IS NULL;
    """,
    # 9: Cassini files and full version history (job 3 step 1).
    """
    CREATE TABLE cassini_files (
        name       text PRIMARY KEY,
        text       text NOT NULL DEFAULT '',
        updated_at timestamptz NOT NULL DEFAULT now()
    );

    CREATE TABLE cassini_file_versions (
        id         bigserial PRIMARY KEY,
        name       text NOT NULL REFERENCES cassini_files (name) ON DELETE CASCADE,
        text       text NOT NULL,
        created_at timestamptz NOT NULL DEFAULT now(),
        who        text NOT NULL CHECK (who IN ('riley', 'cassini', 'dreaming')),
        why        text NOT NULL DEFAULT ''
    );
    CREATE INDEX cassini_file_versions_name ON cassini_file_versions (name, created_at DESC, id DESC);
    """,
    # 10: searchable opinions table synced from opinions.md (job 3 step 4).
    """
    CREATE TABLE opinions (
        id         bigserial PRIMARY KEY,
        text       text NOT NULL,
        is_core    boolean NOT NULL DEFAULT false,
        updated_at timestamptz NOT NULL DEFAULT now(),
        search     tsvector GENERATED ALWAYS AS (to_tsvector('english', text)) STORED
    );
    CREATE INDEX opinions_search ON opinions USING GIN (search);
    """,
    # 11: nightly dreaming runs and tool_changes link (job 4 step 1).
    """
    CREATE TABLE dream_runs (
        id              uuid PRIMARY KEY,
        dream_date      date NOT NULL UNIQUE,
        status          text NOT NULL CHECK (status IN ('running', 'ran', 'skipped', 'failed')),
        reason          text,
        summary         text,
        started_at      timestamptz NOT NULL DEFAULT now(),
        finished_at     timestamptz,
        summary_sent_at timestamptz,
        summary_msg_id  uuid REFERENCES messages (id) ON DELETE SET NULL
    );

    ALTER TABLE tool_changes
        ADD COLUMN dream_run_id uuid REFERENCES dream_runs (id) ON DELETE SET NULL;
    CREATE INDEX tool_changes_dream ON tool_changes (dream_run_id, created_at);
    """,
]

TASK_STATUSES = ("todo", "needs_input", "ready_for_review", "working", "waiting", "done")
SCHEDULE_KINDS = ("session", "due", "reminder")
SEARCH_KINDS = ("messages", "tasks", "schedule", "memories", "opinions")
PROBLEM_STATUSES = ("waiting", "approved", "fixing", "fixed", "dismissed")
FILE_EDITORS = ("riley", "cassini", "dreaming")


async def connect(dsn):
    pool = await asyncpg.create_pool(dsn, min_size=1, max_size=8, init=_init)
    async with pool.acquire() as con:
        await migrate(con)
    return pool


async def _init(con):
    await con.set_type_codec("jsonb", encoder=json.dumps, decoder=json.loads, schema="pg_catalog")


async def migrate(con):
    async with con.transaction():
        await con.execute("SELECT pg_advisory_xact_lock(7271)")
        await con.execute(
            "CREATE TABLE IF NOT EXISTS schema_steps ("
            " step int PRIMARY KEY, applied_at timestamptz NOT NULL DEFAULT now())"
        )
        done = await con.fetchval("SELECT coalesce(max(step), 0) FROM schema_steps")
        for step, sql in enumerate(MIGRATIONS, start=1):
            if step <= done:
                continue
            await con.execute(sql)
            await con.execute("INSERT INTO schema_steps (step) VALUES ($1)", step)
        await con.executemany(
            "INSERT INTO agents (id, kind, name) VALUES ($1, $2, $3)"
            " ON CONFLICT (id) DO UPDATE SET kind = EXCLUDED.kind, name = EXCLUDED.name",
            AGENTS,
        )


class Store:
    def __init__(self, pool):
        self.pool = pool

    async def ensure_chat(self, chat_id=None, mode="auto", channel="everything"):
        """The chat with this id, made if new. Returns (id, mode)."""
        cid = uuid.UUID(str(chat_id)) if chat_id else uuid.uuid4()
        row = await self.pool.fetchrow(
            "INSERT INTO chats (id, channel_id, mode) VALUES ($1, $2, $3)"
            " ON CONFLICT (id) DO UPDATE SET updated_at = now()"
            " RETURNING id, mode",
            cid,
            channel,
            mode,
        )
        return row["id"], row["mode"]

    async def set_mode(self, chat_id, mode):
        if mode not in MODES:
            raise ValueError(f"unknown mode {mode!r}")
        cid, _ = await self.ensure_chat(chat_id, mode)
        await self.pool.execute("UPDATE chats SET mode = $2 WHERE id = $1", cid, mode)
        return cid

    async def find_client_message(self, client_id):
        return await self.pool.fetchrow(
            "SELECT id, chat_id, route, route_model, route_by FROM messages WHERE client_id = $1",
            client_id,
        )

    async def add_message(self, chat_id, author, text, *, client_id=None, reply_to=None,
                          route=None, route_model=None, route_by=None, router=None,
                          message_id=None):
        mid = uuid.UUID(str(message_id)) if message_id else uuid.uuid4()
        await self.pool.execute(
            "INSERT INTO messages (id, chat_id, channel_id, author, reply_to, client_id, text,"
            " route, route_model, route_by, router)"
            " SELECT $1, id, channel_id, $3, $4, $5, $6, $7, $8, $9, $10 FROM chats WHERE id = $2",
            mid,
            chat_id,
            author,
            reply_to,
            client_id,
            text,
            route,
            route_model,
            route_by,
            router,
        )
        await self.pool.execute("UPDATE chats SET updated_at = now() WHERE id = $1", chat_id)
        return mid

    async def get_message(self, message_id):
        return await self.pool.fetchrow(
            "SELECT id, chat_id, author, text, route, route_model FROM messages WHERE id = $1",
            uuid.UUID(str(message_id)),
        )

    async def history(self, chat_id, before=None, limit=40):
        """The chat's last `limit` messages up to `before`, oldest first, as (author, text)."""
        cid = _uuid(chat_id)
        if before is None:
            rows = await self.pool.fetch(
                "SELECT author, text FROM messages WHERE chat_id = $1"
                " ORDER BY created_at DESC, id DESC LIMIT $2",
                cid, limit,
            )
        else:
            rows = await self.pool.fetch(
                "SELECT author, text FROM messages WHERE chat_id = $1"
                " AND (created_at, id) <= (SELECT created_at, id FROM messages WHERE id = $2)"
                " ORDER BY created_at DESC, id DESC LIMIT $3",
                cid, _uuid(before), limit,
            )
        return [(r["author"], r["text"]) for r in reversed(rows)]

    async def messages_before(self, before=None, limit=30, channel="everything"):
        """A page of the channel's messages, newest first, older than `before`, which is the
        (created_at, id) of the oldest message the caller already has (None: from the newest).
        One extra row is read, so the caller can tell whether there is more."""
        if before is None:
            return await self.pool.fetch(
                "SELECT id, chat_id, author, text, created_at FROM messages"
                " WHERE channel_id = $1 ORDER BY created_at DESC, id DESC LIMIT $2",
                channel, limit + 1,
            )
        at, mid = before
        return await self.pool.fetch(
            "SELECT id, chat_id, author, text, created_at FROM messages"
            " WHERE channel_id = $1 AND (created_at, id) < ($2, $3)"
            " ORDER BY created_at DESC, id DESC LIMIT $4",
            channel, at, mid, limit + 1,
        )

    # ------------------------------------------------------------ tasks

    _TASK_COLS = ("id, owner, created_by, client_id, title, note, status,"
                  " created_at, updated_at, done_at")

    async def tasks(self, done_within_days=14):
        """Every task not deleted: all open ones, and those done in the last
        `done_within_days` days. Newest change first."""
        return await self.pool.fetch(
            f"SELECT {self._TASK_COLS} FROM tasks WHERE deleted_at IS NULL"
            " AND (status <> 'done' OR done_at > now() - make_interval(days => $1))"
            " ORDER BY updated_at DESC, id",
            done_within_days,
        )

    async def get_task(self, task_id):
        return await self.pool.fetchrow(
            f"SELECT {self._TASK_COLS} FROM tasks WHERE id = $1 AND deleted_at IS NULL",
            _uuid(task_id),
        )

    async def find_client_task(self, client_id):
        return await self.pool.fetchrow(
            f"SELECT {self._TASK_COLS} FROM tasks WHERE client_id = $1", client_id)

    async def add_task(self, title, *, owner="riley", created_by="riley", note=None,
                       status="todo", client_id=None, channel="everything"):
        if status not in TASK_STATUSES:
            raise ValueError(f"unknown status {status!r}")
        tid = uuid.uuid4()
        async with self.pool.acquire() as con, con.transaction():
            row = await con.fetchrow(
                "INSERT INTO tasks (id, channel_id, owner, created_by, client_id, title, note,"
                " status, done_at) VALUES ($1, $2, $3, $4, $5, $6, $7, $8,"
                " CASE WHEN $8 = 'done' THEN now() END)"
                f" RETURNING {self._TASK_COLS}",
                tid, channel, owner, created_by, client_id, title, note, status,
            )
            await con.execute(
                "INSERT INTO task_events (task_id, actor, kind, detail) VALUES ($1, $2, 'added', $3)",
                tid, created_by, {"status": status},
            )
        return row

    async def set_task_status(self, task_id, status, actor="riley", note=None):
        """The task with its new status, or None if there's no such task.
        `note` replaces the note when given."""
        if status not in TASK_STATUSES:
            raise ValueError(f"unknown status {status!r}")
        async with self.pool.acquire() as con, con.transaction():
            old = await con.fetchrow(
                "SELECT status FROM tasks WHERE id = $1 AND deleted_at IS NULL FOR UPDATE",
                _uuid(task_id),
            )
            if old is None:
                return None
            row = await con.fetchrow(
                "UPDATE tasks SET status = $2, note = coalesce($3, note), updated_at = now(),"
                " done_at = CASE WHEN $2 = 'done' THEN coalesce(done_at, now()) END"
                f" WHERE id = $1 RETURNING {self._TASK_COLS}",
                _uuid(task_id), status, note,
            )
            if old["status"] != status:
                await con.execute(
                    "INSERT INTO task_events (task_id, actor, kind, detail)"
                    " VALUES ($1, $2, 'status', $3)",
                    row["id"], actor, {"from": old["status"], "to": status},
                )
        return row

    async def update_task(self, task_id, *, title=None, note=None, clear_note=False,
                          status=None, actor="flint"):
        """Updates a live task's title, note, or status, recording task_events."""
        if status is not None and status not in TASK_STATUSES:
            raise ValueError(f"unknown status {status!r}")
        tid = _uuid(task_id)
        async with self.pool.acquire() as con, con.transaction():
            old = await con.fetchrow(
                f"SELECT {self._TASK_COLS} FROM tasks WHERE id = $1 AND deleted_at IS NULL FOR UPDATE",
                tid,
            )
            if old is None:
                return None
            new_title = title if title is not None else old["title"]
            new_note = None if clear_note else (note if note is not None else old["note"])
            new_status = status if status is not None else old["status"]
            row = await con.fetchrow(
                "UPDATE tasks SET title = $2, note = $3, status = $4, updated_at = now(),"
                " done_at = CASE WHEN $4 = 'done' THEN coalesce(done_at, now()) END"
                f" WHERE id = $1 RETURNING {self._TASK_COLS}",
                tid, new_title, new_note, new_status,
            )
            if old["status"] != new_status:
                await con.execute(
                    "INSERT INTO task_events (task_id, actor, kind, detail)"
                    " VALUES ($1, $2, 'status', $3)",
                    tid, actor, {"from": old["status"], "to": new_status},
                )
            if new_note != old["note"] or new_title != old["title"]:
                await con.execute(
                    "INSERT INTO task_events (task_id, actor, kind, detail)"
                    " VALUES ($1, $2, 'note', $3)",
                    tid, actor, {"title": new_title, "note": new_note},
                )
        return row

    async def restore_task(self, task_id, before, actor="riley"):
        """Restores a task's title, note, status, and done_at from a saved `before` snapshot."""
        tid = _uuid(task_id)
        status = before["status"]
        if status not in TASK_STATUSES:
            raise ValueError(f"unknown status {status!r}")
        done_at = datetime.fromisoformat(before["done_at"]) if before.get("done_at") else None
        async with self.pool.acquire() as con, con.transaction():
            old = await con.fetchrow(
                f"SELECT {self._TASK_COLS} FROM tasks WHERE id = $1 AND deleted_at IS NULL FOR UPDATE",
                tid,
            )
            if old is None:
                return None
            row = await con.fetchrow(
                "UPDATE tasks SET title = $2, note = $3, status = $4, done_at = $5,"
                f" updated_at = now() WHERE id = $1 RETURNING {self._TASK_COLS}",
                tid, before["title"], before.get("note"), status, done_at,
            )
            if old["status"] != status:
                await con.execute(
                    "INSERT INTO task_events (task_id, actor, kind, detail)"
                    " VALUES ($1, $2, 'status', $3)",
                    tid, actor, {"from": old["status"], "to": status},
                )
        return row

    async def status_before_done(self, task_id):
        """What a done task was before it was ticked, to put it back on
        un-tick: the last status change into done says. 'todo' if none."""
        prev = await self.pool.fetchval(
            "SELECT detail->>'from' FROM task_events WHERE task_id = $1 AND kind = 'status'"
            " AND detail->>'to' = 'done' ORDER BY at DESC, id DESC LIMIT 1",
            _uuid(task_id),
        )
        return prev if prev in TASK_STATUSES and prev != "done" else "todo"

    async def delete_task(self, task_id, actor="riley"):
        """Marks the task deleted. Returns the task as it was, or None."""
        async with self.pool.acquire() as con, con.transaction():
            row = await con.fetchrow(
                "UPDATE tasks SET deleted_at = now() WHERE id = $1 AND deleted_at IS NULL"
                f" RETURNING {self._TASK_COLS}",
                _uuid(task_id),
            )
            if row is not None:
                await con.execute(
                    "INSERT INTO task_events (task_id, actor, kind) VALUES ($1, $2, 'deleted')",
                    row["id"], actor,
                )
        return row

    # ------------------------------------------------------------ schedule

    _ITEM_COLS = "id, created_by, client_id, kind, title, detail, on_date, at_time, created_at"

    async def schedule_items(self, start, end):
        """Items on `start` up to and including `end` (dates), in time order;
        an item with no time comes first on its day."""
        return await self.pool.fetch(
            f"SELECT {self._ITEM_COLS} FROM schedule_items"
            " WHERE on_date BETWEEN $1 AND $2 ORDER BY on_date, at_time NULLS FIRST, id",
            start, end,
        )

    async def get_schedule_item(self, item_id):
        return await self.pool.fetchrow(
            f"SELECT {self._ITEM_COLS} FROM schedule_items WHERE id = $1", _uuid(item_id)
        )

    async def update_schedule_item(self, item_id, *, kind=None, title=None, detail=None,
                                   clear_detail=False, on_date=None, at_time=None,
                                   clear_time=False):
        if kind is not None and kind not in SCHEDULE_KINDS:
            raise ValueError(f"unknown kind {kind!r}")
        iid = _uuid(item_id)
        async with self.pool.acquire() as con, con.transaction():
            old = await con.fetchrow(
                f"SELECT {self._ITEM_COLS} FROM schedule_items WHERE id = $1 FOR UPDATE",
                iid,
            )
            if old is None:
                return None
            new_kind = kind if kind is not None else old["kind"]
            new_title = title if title is not None else old["title"]
            new_detail = None if clear_detail else (detail if detail is not None else old["detail"])
            new_date = on_date if on_date is not None else old["on_date"]
            new_time = None if clear_time else (at_time if at_time is not None else old["at_time"])
            return await con.fetchrow(
                "UPDATE schedule_items SET kind = $2, title = $3, detail = $4,"
                f" on_date = $5, at_time = $6 WHERE id = $1 RETURNING {self._ITEM_COLS}",
                iid, new_kind, new_title, new_detail, new_date, new_time,
            )

    async def find_client_item(self, client_id):
        return await self.pool.fetchrow(
            f"SELECT {self._ITEM_COLS} FROM schedule_items WHERE client_id = $1", client_id)

    async def add_schedule_item(self, kind, title, on_date, at_time=None, *, detail=None,
                                created_by="riley", client_id=None, channel="everything"):
        if kind not in SCHEDULE_KINDS:
            raise ValueError(f"unknown kind {kind!r}")
        return await self.pool.fetchrow(
            "INSERT INTO schedule_items (id, channel_id, created_by, client_id, kind, title,"
            " detail, on_date, at_time) VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9)"
            f" RETURNING {self._ITEM_COLS}",
            uuid.uuid4(), channel, created_by, client_id, kind, title, detail, on_date, at_time,
        )

    async def delete_schedule_item(self, item_id):
        """True if an item was deleted."""
        status = await self.pool.execute(
            "DELETE FROM schedule_items WHERE id = $1", _uuid(item_id))
        return status.endswith(" 1")

    # ------------------------------------------------------------ search

    async def search(self, query, kind=None, limit=10, channel="everything",
                     exclude_message_id=None):
        """Keyword search across messages, tasks and schedule items, newest first."""
        if not isinstance(query, str) or not query.strip():
            return []
        if kind is not None and kind not in SEARCH_KINDS:
            raise ValueError(f"unknown search kind {kind!r}")
        cap = max(1, min(int(limit), 10))
        kinds = (kind,) if kind is not None else SEARCH_KINDS
        hits = []
        if "messages" in kinds:
            excl = _uuid(exclude_message_id) if exclude_message_id is not None else None
            rows = await self.pool.fetch(
                "SELECT author, text, created_at FROM messages"
                " WHERE channel_id = $1 AND ($2::uuid IS NULL OR id <> $2)"
                " AND search @@ websearch_to_tsquery('english', $3)"
                " ORDER BY created_at DESC, id DESC LIMIT $4",
                channel, excl, query, cap,
            )
            for r in rows:
                local_dt = r["created_at"].astimezone()
                hits.append((
                    local_dt,
                    {
                        "kind": "messages",
                        "date": local_dt.date().isoformat(),
                        "author": r["author"],
                        "text": r["text"],
                    },
                ))
        if "tasks" in kinds:
            rows = await self.pool.fetch(
                "SELECT id, title, note, status, updated_at FROM tasks"
                " WHERE channel_id = $1 AND deleted_at IS NULL"
                " AND search @@ websearch_to_tsquery('english', $2)"
                " ORDER BY updated_at DESC, id DESC LIMIT $3",
                channel, query, cap,
            )
            for r in rows:
                local_dt = r["updated_at"].astimezone()
                text = f"{r['title']} — {r['note']}" if r["note"] else r["title"]
                hits.append((
                    local_dt,
                    {
                        "kind": "tasks",
                        "id": str(r["id"]),
                        "date": local_dt.date().isoformat(),
                        "status": r["status"],
                        "text": text,
                    },
                ))
        if "schedule" in kinds:
            rows = await self.pool.fetch(
                "SELECT id, title, detail, on_date, at_time FROM schedule_items"
                " WHERE channel_id = $1"
                " AND search @@ websearch_to_tsquery('english', $2)"
                " ORDER BY on_date DESC, at_time DESC NULLS LAST, id DESC LIMIT $3",
                channel, query, cap,
            )
            for r in rows:
                sort_dt = datetime.combine(r["on_date"], r["at_time"] or time.min).astimezone()
                text = r["title"]
                if r["at_time"] is not None:
                    text = f"{text} ({r['at_time'].strftime('%H:%M')})"
                if r["detail"]:
                    text = f"{text} — {r['detail']}"
                hits.append((
                    sort_dt,
                    {
                        "kind": "schedule",
                        "id": str(r["id"]),
                        "date": r["on_date"].isoformat(),
                        "text": text,
                    },
                ))
        if "memories" in kinds:
            rows = await self.pool.fetch(
                "SELECT id, text, created_at FROM memories"
                " WHERE channel_id = $1 AND deleted_at IS NULL"
                " AND search @@ websearch_to_tsquery('english', $2)"
                " ORDER BY created_at DESC, id DESC LIMIT $3",
                channel, query, cap,
            )
            for r in rows:
                local_dt = r["created_at"].astimezone()
                hits.append((
                    local_dt,
                    {
                        "kind": "memories",
                        "id": str(r["id"]),
                        "date": local_dt.date().isoformat(),
                        "text": r["text"],
                    },
                ))
        if "opinions" in kinds:
            rows = await self.pool.fetch(
                "SELECT text, is_core, updated_at FROM opinions"
                " WHERE search @@ websearch_to_tsquery('english', $1)"
                " ORDER BY is_core ASC, updated_at DESC, id DESC LIMIT $2",
                query, cap,
            )
            for r in rows:
                local_dt = r["updated_at"].astimezone()
                hits.append((
                    local_dt,
                    {
                        "kind": "opinions",
                        "date": local_dt.date().isoformat(),
                        "core": r["is_core"],
                        "text": r["text"],
                    },
                ))
        hits.sort(key=lambda item: item[0], reverse=True)
        return [hit for _, hit in hits[:cap]]

    # ------------------------------------------------------------ memories

    _MEMORY_COLS = "id, channel_id, message_id, text, created_at, deleted_at"

    async def add_memory(self, text, *, message_id=None, channel="everything"):
        mid = _uuid(message_id) if message_id is not None else None
        return await self.pool.fetchrow(
            "INSERT INTO memories (id, channel_id, message_id, text)"
            f" VALUES ($1, $2, $3, $4) RETURNING {self._MEMORY_COLS}",
            uuid.uuid4(), channel, mid, text,
        )

    async def delete_memory(self, memory_id):
        return await self.pool.fetchrow(
            f"UPDATE memories SET deleted_at = now() WHERE id = $1 AND deleted_at IS NULL"
            f" RETURNING {self._MEMORY_COLS}",
            _uuid(memory_id),
        )

    async def list_memories(self, limit=50, channel="everything"):
        return await self.pool.fetch(
            f"SELECT {self._MEMORY_COLS} FROM memories"
            " WHERE channel_id = $1 AND deleted_at IS NULL"
            " ORDER BY created_at DESC, id DESC LIMIT $2",
            channel, limit,
        )

    # ------------------------------------------------------------ problems

    _PROBLEM_COLS = "id, message_id, complaint, status, created_at, updated_at, deleted_at"

    async def add_problem(self, complaint, *, message_id=None, status="waiting"):
        if status not in PROBLEM_STATUSES:
            raise ValueError(f"unknown problem status {status!r}")
        mid = _uuid(message_id) if message_id is not None else None
        return await self.pool.fetchrow(
            "INSERT INTO problems (id, message_id, complaint, status)"
            f" VALUES ($1, $2, $3, $4) RETURNING {self._PROBLEM_COLS}",
            uuid.uuid4(), mid, complaint, status,
        )

    async def delete_problem(self, problem_id):
        return await self.pool.fetchrow(
            f"UPDATE problems SET deleted_at = now(), updated_at = now()"
            f" WHERE id = $1 AND deleted_at IS NULL RETURNING {self._PROBLEM_COLS}",
            _uuid(problem_id),
        )

    async def list_problems(self, status=None, limit=50):
        if status is not None:
            if status not in PROBLEM_STATUSES:
                raise ValueError(f"unknown problem status {status!r}")
            return await self.pool.fetch(
                f"SELECT {self._PROBLEM_COLS} FROM problems"
                " WHERE deleted_at IS NULL AND status = $1"
                " ORDER BY created_at DESC, id DESC LIMIT $2",
                status, limit,
            )
        return await self.pool.fetch(
            f"SELECT {self._PROBLEM_COLS} FROM problems"
            " WHERE deleted_at IS NULL ORDER BY created_at DESC, id DESC LIMIT $1",
            limit,
        )

    # ------------------------------------------------------------ cassini files

    async def get_cassini_file(self, name):
        return await self.pool.fetchval(
            "SELECT text FROM cassini_files WHERE name = $1", name
        )

    async def set_cassini_file(self, name, text, *, who, why=""):
        if who not in FILE_EDITORS:
            raise ValueError(f"unknown file editor {who!r}")
        opinions_entries = None
        if name == "opinions.md":
            opinions_entries = prompts.parse_opinions(text)
            core_count = sum(1 for is_core, _ in opinions_entries if is_core)
            if core_count > prompts.MAX_CORE_OPINIONS:
                raise ValueError(
                    f"Core opinions are capped at {prompts.MAX_CORE_OPINIONS}; demote one before adding another."
                )
        async with self.pool.acquire() as con, con.transaction():
            file_row = await con.fetchrow(
                "INSERT INTO cassini_files (name, text) VALUES ($1, $2)"
                " ON CONFLICT (name) DO UPDATE SET text = EXCLUDED.text, updated_at = now()"
                " RETURNING name, text, updated_at",
                name, text,
            )
            ver_row = await con.fetchrow(
                "INSERT INTO cassini_file_versions (name, text, who, why)"
                " VALUES ($1, $2, $3, $4) RETURNING id, name, text, created_at, who, why",
                name, text, who, why or "",
            )
            if opinions_entries is not None:
                await con.execute("DELETE FROM opinions")
                if opinions_entries:
                    await con.executemany(
                        "INSERT INTO opinions (text, is_core) VALUES ($1, $2)",
                        [(line, is_core) for is_core, line in opinions_entries],
                    )
        return file_row, ver_row

    async def cassini_file_versions(self, name, limit=50):
        return await self.pool.fetch(
            "SELECT id, name, text, created_at, who, why FROM cassini_file_versions"
            " WHERE name = $1 ORDER BY created_at DESC, id DESC LIMIT $2",
            name, limit,
        )

    async def get_cassini_file_version(self, version_id):
        return await self.pool.fetchrow(
            "SELECT id, name, text, created_at, who, why FROM cassini_file_versions WHERE id = $1",
            version_id,
        )

    async def forget_file_line(self, name, line):
        """Removes `line` from current text, every version row, and prior tool_changes; adds no version."""
        target = line.strip()
        if not target:
            raise ValueError("line must be non-empty")
        is_opinions = name == "opinions.md"
        matched = False
        versions_updated = 0
        async with self.pool.acquire() as con, con.transaction():
            current = await con.fetchval(
                "SELECT text FROM cassini_files WHERE name = $1 FOR UPDATE", name
            )
            if current is not None:
                cleaned = _strip_line(current, target, is_opinions=is_opinions)
                if cleaned != current:
                    matched = True
                    await con.execute(
                        "UPDATE cassini_files SET text = $2, updated_at = now() WHERE name = $1",
                        name, cleaned,
                    )
                if is_opinions:
                    entries = prompts.parse_opinions(cleaned)
                    await con.execute("DELETE FROM opinions")
                    if entries:
                        await con.executemany(
                            "INSERT INTO opinions (text, is_core) VALUES ($1, $2)",
                            [(op, is_core) for is_core, op in entries],
                        )

            ver_rows = await con.fetch(
                "SELECT id, text FROM cassini_file_versions WHERE name = $1 FOR UPDATE", name
            )
            for vr in ver_rows:
                cleaned_ver = _strip_line(vr["text"], target, is_opinions=is_opinions)
                if cleaned_ver != vr["text"]:
                    matched = True
                    versions_updated += 1
                    await con.execute(
                        "UPDATE cassini_file_versions SET text = $2 WHERE id = $1",
                        vr["id"], cleaned_ver,
                    )

            change_rows = await con.fetch(
                "SELECT id, before, after FROM tool_changes WHERE target_id = $1 FOR UPDATE",
                name,
            )
            for cr in change_rows:
                before = dict(cr["before"]) if isinstance(cr["before"], dict) else cr["before"]
                after = dict(cr["after"]) if isinstance(cr["after"], dict) else cr["after"]
                changed = False
                for snap in (before, after):
                    if isinstance(snap, dict) and isinstance(snap.get("text"), str):
                        cleaned_snap = _strip_line(snap["text"], target, is_opinions=is_opinions)
                        if cleaned_snap != snap["text"]:
                            snap["text"] = cleaned_snap
                            changed = True
                if changed:
                    no_diff = (
                        isinstance(before, dict)
                        and isinstance(after, dict)
                        and before.get("text") == after.get("text")
                    )
                    if no_diff:
                        await con.execute(
                            "UPDATE tool_changes SET before = $2, after = $3,"
                            " undone_at = coalesce(undone_at, now()) WHERE id = $1",
                            cr["id"], before, after,
                        )
                    else:
                        await con.execute(
                            "UPDATE tool_changes SET before = $2, after = $3 WHERE id = $1",
                            cr["id"], before, after,
                        )
        return {"matched": matched, "versions_updated": versions_updated}

    # ------------------------------------------------------------ tool changes

    _CHANGE_COLS = "id, message_id, dream_run_id, actor, tool, kind, target_id, summary, before, after, undone_at, created_at"

    async def record_tool_change(self, tool, kind, summary, *, target_id=None,
                                 before=None, after=None, message_id=None,
                                 dream_run_id=None, actor="flint"):
        cid = uuid.uuid4()
        mid = _uuid(message_id) if message_id is not None else None
        did = _uuid(dream_run_id) if dream_run_id is not None else None
        return await self.pool.fetchrow(
            "INSERT INTO tool_changes (id, message_id, dream_run_id, actor, tool, kind, target_id, summary, before, after)"
            f" VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10) RETURNING {self._CHANGE_COLS}",
            cid, mid, did, actor, tool, kind, target_id, summary, before, after,
        )

    async def get_tool_change(self, change_id):
        return await self.pool.fetchrow(
            f"SELECT {self._CHANGE_COLS} FROM tool_changes WHERE id = $1", _uuid(change_id)
        )

    async def list_tool_changes(self, message_id=None, dream_run_id=None, limit=50):
        if message_id is not None:
            return await self.pool.fetch(
                f"SELECT {self._CHANGE_COLS} FROM tool_changes WHERE message_id = $1"
                " ORDER BY created_at, id LIMIT $2",
                _uuid(message_id), limit,
            )
        if dream_run_id is not None:
            return await self.pool.fetch(
                f"SELECT {self._CHANGE_COLS} FROM tool_changes WHERE dream_run_id = $1"
                " ORDER BY created_at, id LIMIT $2",
                _uuid(dream_run_id), limit,
            )
        return await self.pool.fetch(
            f"SELECT {self._CHANGE_COLS} FROM tool_changes ORDER BY created_at DESC, id DESC LIMIT $1",
            limit,
        )

    # ------------------------------------------------------------ dreaming

    _DREAM_COLS = "id, dream_date, status, reason, summary, started_at, finished_at, summary_sent_at, summary_msg_id"

    async def messages_between(self, start, end, channel="everything"):
        return await self.pool.fetch(
            "SELECT id, chat_id, author, text, created_at FROM messages"
            " WHERE channel_id = $1 AND created_at >= $2 AND created_at < $3"
            " ORDER BY created_at ASC, id ASC",
            channel, start, end,
        )

    async def latest_chat_id(self, channel="everything"):
        return await self.pool.fetchval(
            "SELECT id FROM chats WHERE channel_id = $1 ORDER BY updated_at DESC, created_at DESC LIMIT 1",
            channel,
        )

    async def get_dream_run(self, dream_date):
        return await self.pool.fetchrow(
            f"SELECT {self._DREAM_COLS} FROM dream_runs WHERE dream_date = $1",
            dream_date,
        )

    async def start_dream_run(self, dream_date, *, status="running", reason=None):
        """Inserts today's dream_runs row if none exists yet; returns the row or None if already present."""
        return await self.pool.fetchrow(
            "INSERT INTO dream_runs (id, dream_date, status, reason)"
            " VALUES ($1, $2, $3, $4)"
            " ON CONFLICT (dream_date) DO NOTHING"
            f" RETURNING {self._DREAM_COLS}",
            uuid.uuid4(), dream_date, status, reason,
        )

    async def finish_dream_run(self, run_id, *, status, reason=None, summary=None):
        return await self.pool.fetchrow(
            "UPDATE dream_runs SET status = $2, reason = $3, summary = $4, finished_at = now()"
            f" WHERE id = $1 RETURNING {self._DREAM_COLS}",
            _uuid(run_id), status, reason, summary,
        )

    async def pending_morning_summary(self):
        return await self.pool.fetchrow(
            f"SELECT {self._DREAM_COLS} FROM dream_runs"
            " WHERE status = 'ran' AND summary_sent_at IS NULL"
            " ORDER BY dream_date DESC LIMIT 1",
        )

    async def mark_morning_summary_sent(self, run_id, message_id=None):
        mid = _uuid(message_id) if message_id is not None else None
        return await self.pool.fetchrow(
            "UPDATE dream_runs SET summary_sent_at = now(), summary_msg_id = $2"
            f" WHERE id = $1 AND summary_sent_at IS NULL RETURNING {self._DREAM_COLS}",
            _uuid(run_id), mid,
        )

    async def mark_tool_change_undone(self, change_id):
        return await self.pool.fetchrow(
            f"UPDATE tool_changes SET undone_at = now() WHERE id = $1 AND undone_at IS NULL"
            f" RETURNING {self._CHANGE_COLS}",
            _uuid(change_id),
        )


def _iso(t):
    return t.isoformat() if t is not None else None


def task_json(r):
    return {"id": str(r["id"]), "title": r["title"], "note": r["note"], "status": r["status"],
            "owner": r["owner"], "by": r["created_by"], "created_at": _iso(r["created_at"]),
            "updated_at": _iso(r["updated_at"]), "done_at": _iso(r["done_at"])}


def item_json(r):
    return {"id": str(r["id"]), "kind": r["kind"], "title": r["title"], "detail": r["detail"],
            "date": r["on_date"].isoformat(),
            "time": r["at_time"].strftime("%H:%M") if r["at_time"] is not None else None,
            "by": r["created_by"]}


def _strip_line(text, target, *, is_opinions=False):
    kept = []
    for raw in text.splitlines():
        s = raw.strip()
        if s == target:
            continue
        if is_opinions and s == f"{prompts.CORE_PREFIX}{target}":
            continue
        kept.append(raw)
    return "\n".join(kept)


def _uuid(value):
    """A UUID from the app's string; ValueError for anything else."""
    if isinstance(value, uuid.UUID):
        return value
    if not isinstance(value, str):
        raise ValueError("not an id")
    return uuid.UUID(value)
