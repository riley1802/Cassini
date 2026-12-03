"""The hub's database: the "jarvis" database in the desktop's Postgres.

Schema changes are numbered steps in MIGRATIONS, applied in order at start,
each in its own transaction, under an advisory lock so two starts can't race.
A step that has run is never edited; a change is a new step at the end.
"""

import json
import uuid

import asyncpg

# Agents: everything that can write a message has an id (plan item 2).
AGENTS = [
    ("riley", "person", "Riley"),
    ("hub", "service", "Cassini hub"),
    ("router", "model", "Message router"),
    ("flint", "model", "Flint on Minty"),
    ("phone-fast", "model", "Phone fast model (LFM3-1.7B)"),
    ("phone-smart", "model", "Phone smart model (Spark-X2.6-4B)"),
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
]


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
                          route=None, route_model=None, route_by=None, router=None):
        mid = uuid.uuid4()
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

    async def history(self, chat_id, before=None):
        """The chat's messages in order, as (author, text), up to `before`."""
        rows = await self.pool.fetch(
            "SELECT id, author, text, created_at FROM messages WHERE chat_id = $1"
            " ORDER BY created_at, id",
            chat_id,
        )
        out = []
        for r in rows:
            out.append((r["author"], r["text"]))
            if before is not None and r["id"] == before:
                break
        return out
