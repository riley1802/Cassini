"""Cassini hub: the one service the app talks to (plan item 2).

The app keeps one WebSocket open to /v1/ws (item 2, "a live connection").
Everything it sends and receives is a JSON object with a "type"; the full
list is in PROTOCOL.md next to this package.

On connect the hub answers "ready" at once, from state it already holds
(the database pool, Flint's state from a 5 s watcher), so the app can show
"connected, ready" without waiting on anything (the 200 ms target).

Then the app signs in (hub/auth.py): with a passkey or the PIN. Until it
has, the hub takes only "ping" and "auth.*" messages from that connection
and sends it nothing but their answers.
"""

import asyncio
import contextlib
import json
import os
import time
import uuid
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

import httpx
from fastapi import FastAPI, WebSocket, WebSocketDisconnect

from . import cards
from . import db
from . import health_checkins
from . import health_plan
from . import prompts
from . import tools
from . import tools_health
from .freshrss import FreshRSS
from .auth import Auth, Challenge, Fail
from .dreaming import Dreamer, default_minty_status_url
from .flint import CHAT, Flint, FlintError
from .schedule import Timers, parse_config
from .voice import Voice

MAX_TEXT = 20000
MAX_TITLE = 500
MAX_NOTE = 2000
HEALTH_MEDS_DEFAULT = 8
HEALTH_MEDS_MAX = 20
SCHEDULE_DAYS = 7  # how far ahead schedule.list looks unless the app asks
MAX_SCHEDULE_DAYS = 62
HISTORY_PAGE = 30  # messages per chat.history page unless the app asks for another size
HISTORY_MAX = 100
CONTEXT_MESSAGES = 40  # recent messages sent to Minty per reply


class NamedEnv:
    """The hub's settings under their new CASSINI_ names, with the old JARVIS_
    names still read as a fallback while the desktop moves over (Nix-forge
    restructure, Dec 2026). A later change reads only CASSINI_ names.
    """

    def __init__(self, env):
        self._env = env

    def get(self, key, default=None):
        if key.startswith("JARVIS_"):
            value = self._env.get("CASSINI_" + key[len("JARVIS_"):])
            if value is not None:
                return value
        return self._env.get(key, default)


class Settings:
    def __init__(self, env=os.environ):
        env = NamedEnv(env)
        self.db_dsn = env.get("JARVIS_DB_DSN", "postgresql:///jarvis?host=/run/postgresql")
        self.router_url = env.get("JARVIS_ROUTER_URL", "http://127.0.0.1:8091").rstrip("/")
        self.flint_url = env.get("JARVIS_FLINT_URL", "")
        key_file = env.get("JARVIS_FLINT_KEY_FILE")
        self.flint_key = Path(key_file).read_text().strip() if key_file else None
        self.flint_start_timeout = float(env.get("JARVIS_FLINT_START_TIMEOUT", "30"))
        # One job must not hold the whole chat line (see hub/flint.py): the longest Minty's stream may
        # say nothing, the longest a chat may run, and the longest one tool may run, in seconds.
        self.flint_stall_seconds = float(env.get("JARVIS_FLINT_STALL_SECONDS", "120"))
        self.flint_job_seconds = float(env.get("JARVIS_FLINT_JOB_SECONDS", "600"))
        self.flint_tool_seconds = float(env.get("JARVIS_FLINT_TOOL_SECONDS", "90"))
        # Which phone model answers when Auto's router picks the phone.
        self.auto_phone_model = env.get("JARVIS_AUTO_PHONE_MODEL", "fast")
        self.flint_watch_every = float(env.get("JARVIS_FLINT_WATCH_EVERY", "5"))
        # Load Auto's model on Minty when the app signs in (Riley's pick,
        # Dec 15 2026, "Warm on app open"). "0" turns it off.
        self.warm_on_sign_in = env.get("JARVIS_WARM_ON_SIGN_IN", "1") != "0"
        # Which model on Minty answers each chat mode, as "mode=model,..."
        # (Riley's picks, Dec 15 2026: Auto and Fast Qwen3.6, Smart Qwen4,
        # Flint Flint). A mode named here is answered by the hub on Minty
        # (route "flint"); a mode left out keeps its old way (the phone, or
        # the router for Auto).
        self.mode_models = parse_mode_models(env.get("JARVIS_MODE_MODELS", ""))
        # Passkeys: the relying party (the desktop's tailnet name) and the
        # SHA-256 of each signing certificate the app may be signed with.
        # Either one empty: passkeys are off and only the PIN works.
        self.rp_id = env.get("JARVIS_RP_ID", "")
        self.app_certs = [c for c in env.get("JARVIS_APP_CERTS", "").replace(",", " ").split() if c]
        # The desktop's timers that Schedule shows as automatic runs
        # (hub/schedule.py). Empty: Schedule shows only what was added.
        self.schedule_timers = parse_config(env.get("JARVIS_SCHEDULE_TIMERS", ""))
        self.systemd_analyze = env.get("JARVIS_SYSTEMD_ANALYZE", "systemd-analyze")
        # Speech-to-text (Nemotron) and the voice (Chatterbox). Both on the
        # desktop. A voice turn still runs if either is down: the phone hears
        # voice.error, and a down voice service does not drop the text reply.
        self.stt_url = env.get("JARVIS_STT_URL", "http://127.0.0.1:8089")
        self.tts_url = env.get("JARVIS_TTS_URL", "http://127.0.0.1:8092")
        # Local web search (SearXNG) and page reader (Crawl4AI) on loopback.
        self.searxng_url = env.get("JARVIS_SEARXNG_URL", "http://127.0.0.1:8888").rstrip("/")
        self.crawl4ai_url = env.get("JARVIS_CRAWL4AI_URL", "http://127.0.0.1:11235").rstrip("/")
        crawl_key_file = env.get("JARVIS_CRAWL4AI_KEY_FILE")
        self.crawl4ai_key = _read_token_file(crawl_key_file) if crawl_key_file else None
        # Nightly dreaming (job 4): runs around 4 AM America/Chicago with Qwen3.6.
        self.dream_model = env.get("JARVIS_DREAM_MODEL") or self.mode_models.get("auto") or self.mode_models.get("fast")
        self.dream_hour = int(env.get("JARVIS_DREAM_HOUR", "4"))
        self.dream_watch_every = float(env.get("JARVIS_DREAM_WATCH_EVERY", "60"))
        self.minty_status_url = env.get("JARVIS_MINTY_STATUS_URL", default_minty_status_url(self.flint_url)).rstrip("/")
        dt = env.get("JARVIS_DREAM_TIMEOUT")
        self.dream_timeout = float(dt) if dt else None
        # Health check-ins (job 8 step 8): unset by default until Riley chooses gap lengths.
        meal_gap = env.get("JARVIS_HEALTH_MEAL_GAP_HOURS")
        water_gap = env.get("JARVIS_HEALTH_WATER_GAP_HOURS")
        self.health_meal_gap_hours = float(meal_gap) if meal_gap else None
        self.health_water_gap_hours = float(water_gap) if water_gap else None
        self.health_checkin_watch_every = float(env.get("JARVIS_HEALTH_CHECKIN_WATCH_EVERY", "300"))
        # FreshRSS (Cards and feed tools). Password file unset: cards and tools
        # report "FreshRSS not set up" and do nothing else. The password is read
        # from the file at use time and never logged.
        self.freshrss_url = env.get("JARVIS_FRESHRSS_URL", "http://127.0.0.1:8095/api/greader.php")
        self.freshrss_user = env.get("JARVIS_FRESHRSS_USER", "admin")
        self.freshrss_password_file = env.get("JARVIS_FRESHRSS_PASSWORD_FILE") or None
        self.cards_model = env.get("JARVIS_CARDS_MODEL") or self.mode_models.get("auto") or self.mode_models.get("fast")
        self.cards_watch_every = float(env.get("JARVIS_CARDS_WATCH_EVERY", "60"))
        # Hours a card asked for in chat may wait (a game on Minty, another model loaded)
        # before the hub gives up and says so. Riley, Dec 20 2026: 12.
        self.card_request_expiry_hours = float(env.get("JARVIS_CARD_REQUEST_EXPIRY_HOURS", "12"))


class Conn:
    """One app connection's own state."""

    def __init__(self, ws):
        self.ws = ws
        self.signed_in = None  # "pin" or "passkey" once signed in
        self.token = None  # the resume token this connection holds
        self.challenge = None


class Hub:
    def __init__(self, settings):
        self.s = settings
        self.store = None
        self.auth = None
        self.flint = None
        self.http = None
        self.clients = set()
        self.tasks = set()
        self.started = None
        self.timers = Timers(settings.schedule_timers, binary=settings.systemd_analyze)
        self.voice = Voice(self)
        self.now = lambda: datetime.now(timezone.utc)
        self._undo_lock = asyncio.Lock()
        self.system_prompt = prompts.load_system_prompt()
        self.is_gaming = None
        self.dreamer = Dreamer(self)
        self.health_checkins = health_checkins.CheckinWatcher(self)
        self.freshrss = None
        self.cards = cards.CardWatcher(self)

    async def startup(self):
        # trust_env=False: only loopback and tailnet addresses, never a proxy.
        self.http = httpx.AsyncClient(timeout=httpx.Timeout(5.0, read=600.0), trust_env=False)
        self.freshrss = FreshRSS(
            self.s.freshrss_url, self.s.freshrss_user, self.s.freshrss_password_file, self.http
        )
        self.store = db.Store(await db.connect(self.s.db_dsn))
        if await self.store.get_cassini_file("soul.md") is None:
            await self.store.set_cassini_file(
                "soul.md", prompts.load_soul_seed(), who="riley", why="Initial soul.md seed"
            )
        self.auth = Auth(self.store.pool, self.s.rp_id, self.s.app_certs)
        self.flint = Flint(
            self.s.flint_url,
            self.s.flint_key,
            start_timeout=self.s.flint_start_timeout,
            client=self.http,
            stall_timeout=self.s.flint_stall_seconds,
            job_timeout=self.s.flint_job_seconds,
            tool_timeout=self.s.flint_tool_seconds,
        )
        self.flint.on_state(lambda st: self.broadcast({"type": "flint.state", "state": st}))
        self.flint.start()
        # One look before serving, so the first "ready" already says where
        # Flint is (at most a few seconds at boot when Minty is off).
        self.flint.state = await self.flint.probe()
        self._spawn(self.flint.watch(self.s.flint_watch_every))
        if self.s.dream_watch_every > 0:
            self._spawn(self.dreamer.watch())
        if self.s.health_checkin_watch_every > 0 and (
            self.s.health_meal_gap_hours is not None or self.s.health_water_gap_hours is not None
        ):
            self._spawn(self.health_checkins.watch())
        if self.s.cards_watch_every > 0:
            self._spawn(self.cards.watch())
        self.started = time.time()

    async def shutdown(self):
        await self.voice.shutdown()
        for t in list(self.tasks):
            t.cancel()
        if self.store:
            await self.store.pool.close()
        if self.http:
            await self.http.aclose()

    def _spawn(self, coro):
        t = asyncio.create_task(coro)
        self.tasks.add(t)
        t.add_done_callback(self.tasks.discard)
        return t

    async def broadcast(self, event):
        for ws in list(self.clients):
            try:
                await ws.send_json(event)
            except Exception:  # noqa: BLE001 - a dead socket is dropped
                self.clients.discard(ws)

    # ------------------------------------------------------------ routing

    async def route(self, text, mode):
        """(route, model, route_by, router_result) for one of Riley's messages."""
        if mode in self.s.mode_models:
            return "flint", None, "riley", None
        if mode == "fast":
            return "phone", "fast", "riley", None
        if mode == "smart":
            return "phone", "smart", "riley", None
        if mode == "flint":
            return "flint", None, "riley", None
        try:
            r = await self.http.post(f"{self.s.router_url}/route", json={"text": text}, timeout=3.0)
            r.raise_for_status()
            result = r.json()
        except (httpx.HTTPError, ValueError) as e:
            raise RouteError(
                "The router didn't answer, so Auto can't pick. "
                "Set this chat to Fast, Smart or Flint for now."
            ) from e
        if result.get("route") == "flint":
            return "flint", None, "router", result
        return "phone", self.s.auto_phone_model, "router", result

    # ------------------------------------------------------------ sign-in

    async def handle_auth(self, conn, msg):
        kind = msg.get("type")
        ws = conn.ws
        try:
            if kind == "auth.pin":
                await self.auth.check_pin(msg.get("pin"))
                await self.signed_in(conn, "pin")
            elif kind == "auth.pin.first":
                await self.auth.first_pin(msg.get("pin"))
                await self.signed_in(conn, "pin")
            elif kind == "auth.resume":
                token = msg.get("token")
                method = await self.auth.resume(token)
                await self.signed_in(conn, method, token=token)
            elif kind == "auth.signout":
                if conn.token:
                    await self.auth.end_session(conn.token)
                self.voice.drop_token(conn.token)
                conn.token = None
                conn.signed_in = None
                self.clients.discard(ws)
                await ws.send_json({"type": "auth.signed_out"})
            elif kind == "auth.passkey.start":
                options, challenge = await self.auth.sign_in_options()
                conn.challenge = Challenge("sign_in", challenge)
                await ws.send_json({"type": "auth.passkey.options", "options": options})
            elif kind == "auth.passkey.finish":
                challenge = conn.challenge.take("sign_in") if conn.challenge else None
                conn.challenge = None
                if challenge is None:
                    raise Fail("passkey_failed", text="Start the passkey sign-in again.")
                await self.auth.sign_in_finish(msg.get("credential"), challenge)
                await self.signed_in(conn, "passkey")
            else:
                raise BadRequest(f"unknown message type {kind!r}")
        except Fail as e:
            await ws.send_json({"type": "auth.fail", "for": kind, "reason": e.reason, **e.fields})

    async def signed_in(self, conn, method, token=None):
        """Marks the connection signed in and gives it a resume token. A
        resumed connection keeps the token it came back with."""
        resumed = token is not None
        if not resumed:
            token = await self.auth.new_session(method)
        conn.signed_in = method
        conn.token = token
        self.clients.add(conn.ws)
        await conn.ws.send_json({"type": "auth.ok", "method": method, "resumed": resumed,
                                 "resume_token": token})
        if self.s.warm_on_sign_in and self.s.mode_models.get("auto"):
            self._spawn(self.flint.warm(self.s.mode_models["auto"]))
        await self.dreamer.deliver_pending_summary()

    async def passkey_add(self, conn, msg):
        kind = msg.get("type")
        try:
            if kind == "passkey.add.start":
                options, challenge = await self.auth.add_options()
                conn.challenge = Challenge("add", challenge)
                await conn.ws.send_json({"type": "passkey.add.options", "options": options})
            else:
                challenge = conn.challenge.take("add") if conn.challenge else None
                conn.challenge = None
                if challenge is None:
                    raise Fail("passkey_failed", text="Start adding the passkey again.")
                added = await self.auth.add_finish(msg.get("credential"), challenge,
                                                   msg.get("name"))
                await conn.ws.send_json({"type": "passkey.added", **added})
        except Fail as e:
            await conn.ws.send_json({"type": "auth.fail", "for": kind, "reason": e.reason,
                                     **e.fields})

    # ------------------------------------------------------------ handlers

    async def handle(self, conn, msg):
        kind = msg.get("type")
        ws = conn.ws
        if kind == "ping":
            await ws.send_json({"type": "pong", "t": msg.get("t")})
        elif isinstance(kind, str) and kind.startswith("auth."):
            await self.handle_auth(conn, msg)
        elif not conn.signed_in:
            await ws.send_json({"type": "error", "for": kind, "reason": "sign_in_first",
                                "client_id": msg.get("client_id"), "text": "Sign in first."})
        elif kind in ("passkey.add.start", "passkey.add.finish"):
            await self.passkey_add(conn, msg)
        elif kind == "chat.send":
            await self.chat_send(ws, msg)
        elif kind == "voice.start":
            await self.voice.start(conn, msg)
        elif kind == "voice.stop":
            await self.voice.stop(conn, msg)
        elif kind == "voice.clip":
            await self.voice.clip(conn, msg)
        elif kind == "voice.text":
            await self.voice.text(conn, msg)
        elif kind == "voice.hush":
            await self.voice.hush(conn)
        elif kind == "chat.history":
            await self.chat_history(ws, msg)
        elif kind == "chat.mode":
            mode = msg.get("mode")
            if mode not in db.MODES:
                raise BadRequest(f"mode must be one of {', '.join(db.MODES)}")
            cid = await self.store.set_mode(msg.get("chat_id"), mode)
            await self.broadcast({"type": "chat.mode", "chat_id": str(cid), "mode": mode})
        elif kind == "phone.reply":
            await self.phone_reply(msg)
        elif kind == "tasks.list":
            rows = await self.store.tasks()
            await ws.send_json({"type": "tasks", "items": [task_json(r) for r in rows]})
        elif kind == "task.add":
            await self.task_add(ws, msg)
        elif kind == "task.done":
            await self.task_done(msg)
        elif kind == "task.delete":
            await self.task_delete(msg)
        elif kind == "schedule.list":
            await self.schedule_list(ws, msg)
        elif kind == "schedule.add":
            await self.schedule_add(ws, msg)
        elif kind == "schedule.delete":
            await self.schedule_delete(msg)
        elif kind == "tool.undo":
            await self.tool_undo(msg)
        elif kind == "health.sync":
            await self.health_sync(ws, msg)
        elif kind == "health.get":
            await self.health_get(ws, msg)
        elif kind == "health.log.add":
            await self.health_log_add(ws, msg)
        elif kind == "health.meds.get":
            await self.health_meds_get(ws, msg)
        elif kind == "cards.list":
            await self.cards_list(ws)
        elif kind == "cards.archive":
            await self.cards_archive(msg)
        elif kind == "cards.archived":
            await self.cards_archived(ws, msg)
        elif kind == "cards.deep":
            await self.cards_deep(ws, msg)
        else:
            raise BadRequest(f"unknown message type {kind!r}")

    # ------------------------------------------------------------ history

    async def chat_history(self, ws, msg):
        """A page of older messages, for the app's scroll-up. `before` is where the app's own
        list starts: a time ("2026-12-17T01:02:03Z"), or the `next` of the last page. Without
        it, the newest messages come back."""
        limit = msg.get("limit", HISTORY_PAGE)
        if isinstance(limit, bool) or not isinstance(limit, int) or not 1 <= limit <= HISTORY_MAX:
            raise BadRequest(f"limit must be a whole number from 1 to {HISTORY_MAX}")
        before = _history_cursor(msg.get("before"))
        channel = _channel(msg)
        rows = await self.store.messages_before(before, limit, channel=channel)
        more = len(rows) > limit
        rows = rows[:limit]
        out = []
        for r in reversed(rows):
            entry = {
                "id": str(r["id"]), "chat_id": str(r["chat_id"]), "author": r["author"],
                "text": r["text"], "at": r["created_at"].isoformat(),
            }
            if r["card_id"] is not None:
                entry["card_id"] = str(r["card_id"])
            out.append(entry)
        nxt = f"{rows[-1]['created_at'].isoformat()}|{rows[-1]['id']}" if more else None
        reply = {"type": "chat.history", "channel": channel, "messages": out, "next": nxt}
        if isinstance(msg.get("id"), str):
            reply["id"] = msg["id"]
        await ws.send_json(reply)

    # ------------------------------------------------------------ tasks

    async def task_add(self, ws, msg):
        """One of Riley's own to-dos, added in the app. Agents' tasks are
        added by the hub's own code (Store.add_task), not over the socket."""
        client_id = _client_id(msg)
        title = _text(msg, "title", MAX_TITLE)
        note = _text(msg, "note", MAX_NOTE, required=False)
        old = await self.store.find_client_task(client_id)
        if old:
            await ws.send_json({"type": "task.ack", "client_id": client_id,
                                "task": task_json(old), "duplicate": True})
            return
        row = await self.store.add_task(title, note=note, client_id=client_id)
        task = task_json(row)
        await ws.send_json({"type": "task.ack", "client_id": client_id, "task": task})
        await self.broadcast_except(ws, {"type": "task.changed", "task": task})

    async def task_done(self, msg):
        """Ticks a task done, or (done: false) puts it back as it was."""
        done = msg.get("done", True)
        if not isinstance(done, bool):
            raise BadRequest("done must be true or false")
        task = await self._task(msg)
        if done:
            status = "done"
        elif task["status"] != "done":
            status = task["status"]
        else:
            status = await self.store.status_before_done(task["id"])
        row = await self.store.set_task_status(task["id"], status)
        if row is None:
            raise BadRequest("That task is gone.")
        await self.broadcast({"type": "task.changed", "task": task_json(row)})

    async def task_delete(self, msg):
        task = await self._task(msg)
        if task["owner"] != "riley":
            raise BadRequest("Only your own to-dos can be deleted. This one is an agent's work.")
        if await self.store.delete_task(task["id"]) is None:
            raise BadRequest("That task is gone.")
        await self.broadcast({"type": "task.deleted", "id": str(task["id"])})

    async def _task(self, msg):
        try:
            task = await self.store.get_task(msg.get("id"))
        except ValueError:
            raise BadRequest("id is not a task id") from None
        if task is None:
            raise BadRequest("That task is gone.")
        return task

    # ------------------------------------------------------------ schedule

    async def schedule_list(self, ws, msg):
        days = msg.get("days", SCHEDULE_DAYS)
        if not isinstance(days, int) or isinstance(days, bool) or not 1 <= days <= MAX_SCHEDULE_DAYS:
            raise BadRequest(f"days must be a whole number from 1 to {MAX_SCHEDULE_DAYS}")
        start = date.today()
        end = start + timedelta(days=days - 1)
        rows = await self.store.schedule_items(start, end)
        items = [item_json(r) for r in rows]
        if self.timers.timers:
            runs, ok = await self.timers.upcoming(start, end)
            automatic = "ok" if ok else "unavailable"
            items.extend(runs)
            items.sort(key=lambda i: (i["date"], i["time"] or "", i["title"]))
        else:
            automatic = "off"
        await ws.send_json({"type": "schedule", "from": start.isoformat(),
                            "to": end.isoformat(), "automatic": automatic, "items": items})

    async def schedule_add(self, ws, msg):
        client_id = _client_id(msg)
        kind = msg.get("kind")
        if kind not in db.SCHEDULE_KINDS:
            raise BadRequest(f"kind must be one of {', '.join(db.SCHEDULE_KINDS)}")
        title = _text(msg, "title", MAX_TITLE)
        detail = _text(msg, "detail", MAX_NOTE, required=False)
        try:
            on_date = date.fromisoformat(msg.get("date"))
        except (TypeError, ValueError):
            raise BadRequest("date must be YYYY-MM-DD") from None
        at_time = None
        if msg.get("time") is not None:
            try:
                at_time = datetime.strptime(msg["time"], "%H:%M").time()
            except (TypeError, ValueError):
                raise BadRequest("time must be HH:MM, 24-hour") from None
        old = await self.store.find_client_item(client_id)
        if old:
            await ws.send_json({"type": "schedule.ack", "client_id": client_id,
                                "item": item_json(old), "duplicate": True})
            return
        row = await self.store.add_schedule_item(kind, title, on_date, at_time, detail=detail,
                                                 client_id=client_id)
        item = item_json(row)
        await ws.send_json({"type": "schedule.ack", "client_id": client_id, "item": item})
        await self.broadcast_except(ws, {"type": "schedule.changed", "item": item})
        if kind != "health":
            await health_plan.trigger_day_replan(self, on_date)

    async def schedule_delete(self, msg):
        item_id = msg.get("id")
        if isinstance(item_id, str) and item_id.startswith("run:"):
            raise BadRequest("Automatic runs come from the desktop's timers and can't be "
                             "deleted here.")
        try:
            existing = await self.store.get_schedule_item(item_id)
            deleted = await self.store.delete_schedule_item(item_id)
        except ValueError:
            raise BadRequest("id is not a schedule item id") from None
        if not deleted:
            raise BadRequest("That item is gone.")
        await self.broadcast({"type": "schedule.deleted", "id": str(item_id)})
        if existing is not None and existing["kind"] != "health":
            await health_plan.trigger_day_replan(self, existing["on_date"])

    async def tool_undo(self, msg):
        change_id = msg.get("id")
        try:
            uuid.UUID(str(change_id))
        except ValueError:
            raise BadRequest("id is not a change id") from None
        async with self._undo_lock:
            try:
                undone = await tools.undo(change_id, self, self.store, actor="riley")
            except tools.ToolError as e:
                raise BadRequest(str(e)) from None
        await self.broadcast({"type": "tool.undone", **undone})

    async def health_sync(self, ws, msg):
        """Idempotently imports Health Connect readings (steps, sleep, heart_rate)."""
        raw = msg.get("records")
        if not isinstance(raw, list):
            raise BadRequest("records must be a list")
        if len(raw) > 200:
            raise BadRequest("records cannot have more than 200 items")
        saved = []
        for idx, rec in enumerate(raw):
            if not isinstance(rec, dict):
                raise BadRequest(f"records[{idx}] must be an object")
            rkind = rec.get("kind")
            if rkind not in ("steps", "sleep", "heart_rate"):
                raise BadRequest("kind must be steps, sleep, or heart_rate")
            ext_id = rec.get("external_id")
            if not isinstance(ext_id, str) or not ext_id.strip() or len(ext_id) > 200:
                raise BadRequest("external_id is required (1 to 200 chars)")
            ext_id = ext_id.strip()
            title = rec.get("title")
            if not isinstance(title, str) or not title.strip() or len(title.strip()) > MAX_TITLE:
                raise BadRequest(f"title is required (1 to {MAX_TITLE} chars)")
            title = title.strip()
            detail = rec.get("detail")
            if detail is not None:
                if not isinstance(detail, str) or len(detail.strip()) > MAX_NOTE:
                    raise BadRequest("detail is invalid")
                detail = detail.strip() or None
            val = rec.get("value")
            if val is not None and (isinstance(val, bool) or not isinstance(val, (int, float))):
                raise BadRequest("value must be a number")
            unit = rec.get("unit")
            if unit is not None:
                if not isinstance(unit, str) or len(unit.strip()) > 40:
                    raise BadRequest("unit is invalid")
                unit = unit.strip() or None
            on_date = None
            if rec.get("date") is not None:
                try:
                    on_date = date.fromisoformat(rec["date"])
                except (TypeError, ValueError):
                    raise BadRequest("date must be YYYY-MM-DD") from None
            at_time = None
            if "time" in rec:
                if rec["time"] is not None:
                    try:
                        at_time = datetime.strptime(rec["time"], "%H:%M").time()
                    except (TypeError, ValueError):
                        raise BadRequest("time must be HH:MM, 24-hour") from None
            logged_at = None
            if rec.get("logged_at") is not None:
                try:
                    logged_at = datetime.fromisoformat(str(rec["logged_at"]).replace("Z", "+00:00"))
                    if logged_at.tzinfo is None:
                        raise ValueError("missing tz")
                except (TypeError, ValueError):
                    raise BadRequest("logged_at must be an ISO timestamp with timezone") from None
            kwargs = {
                "detail": detail,
                "value_num": val,
                "unit": unit,
                "logged_at": logged_at,
                "on_date": on_date,
                "created_by": "riley",
                "source": "health_connect",
                "external_id": ext_id,
            }
            if "time" in rec:
                kwargs["at_time"] = at_time
            row = await self.store.add_health_log(rkind, title, **kwargs)
            saved.append(db.health_log_json(row))
        await ws.send_json({"type": "health.synced", "count": len(saved), "entries": saved})

    async def _health_day_payload(self, day):
        plan_rows = await self.store.list_health_plan_items(day)
        log_rows = await self.store.list_health_log(on_date=day)
        ci_rows = await self.store.list_health_checkins(day)
        return {
            "type": "health.day",
            "date": day.isoformat(),
            "plan": [db.health_plan_json(r) for r in plan_rows],
            "logs": [db.health_log_json(r) for r in log_rows],
            "checkins": [
                {
                    "id": str(c["id"]),
                    "kind": c["kind"],
                    "title": c["title"],
                    "body": c["body"],
                    "sent_at": c["sent_at"].isoformat(),
                    "acked": c["acked_at"] is not None,
                }
                for c in ci_rows
            ],
        }

    async def health_get(self, ws, msg):
        if msg.get("date") is not None:
            try:
                day = date.fromisoformat(msg["date"])
            except (TypeError, ValueError):
                raise BadRequest("date must be YYYY-MM-DD") from None
        else:
            day = self.now().astimezone(db.HEALTH_TZ).date()
        await ws.send_json(await self._health_day_payload(day))

    async def health_meds_get(self, ws, msg):
        """The meds Riley has logged, newest first, one per name, for the app's Med sheet."""
        limit = msg.get("limit", HEALTH_MEDS_DEFAULT)
        if isinstance(limit, bool) or not isinstance(limit, int) or not 1 <= limit <= HEALTH_MEDS_MAX:
            raise BadRequest(f"limit must be a whole number from 1 to {HEALTH_MEDS_MAX}")
        rows = await self.store.recent_health_meds(limit)
        await ws.send_json({
            "type": "health.meds",
            "meds": [{"title": r["title"], "last_at": db._iso(r["logged_at"])} for r in rows],
        })

    async def health_log_add(self, ws, msg):
        """Logs a quick-tap button entry from the Health tab safely by client_id."""
        client_id = _client_id(msg)
        kind = msg.get("kind")
        if kind not in tools_health.LOG_TOOL_KINDS:
            raise BadRequest(f"kind must be one of {', '.join(tools_health.LOG_TOOL_KINDS)}")
        title = _text(msg, "title", MAX_TITLE)
        detail = _text(msg, "detail", MAX_NOTE, required=False)
        val = msg.get("value")
        if val is not None and (isinstance(val, bool) or not isinstance(val, (int, float))):
            raise BadRequest("value must be a number")
        unit = _text(msg, "unit", 40, required=False)

        now_utc = self.now()
        now_local = now_utc.astimezone(db.HEALTH_TZ)
        if msg.get("date") is not None:
            try:
                on_date = date.fromisoformat(msg["date"])
            except (TypeError, ValueError):
                raise BadRequest("date must be YYYY-MM-DD") from None
        else:
            on_date = now_local.date()

        if msg.get("time") is not None:
            try:
                at_time = datetime.strptime(msg["time"], "%H:%M").time()
            except (TypeError, ValueError):
                raise BadRequest("time must be HH:MM, 24-hour") from None
        elif on_date == now_local.date():
            at_time = now_local.time().replace(tzinfo=None, microsecond=0)
        else:
            at_time = datetime.strptime("12:00", "%H:%M").time()

        logged_at = now_utc if (msg.get("date") is None and msg.get("time") is None) else datetime.combine(
            on_date, at_time, tzinfo=db.HEALTH_TZ
        ).astimezone(timezone.utc)

        row = await self.store.add_health_log(
            kind,
            title,
            detail=detail,
            value_num=val,
            unit=unit,
            logged_at=logged_at,
            on_date=on_date,
            at_time=at_time,
            created_by="riley",
            source="button",
            external_id=f"client:{client_id}",
        )
        await ws.send_json({
            "type": "health.log.ack",
            "client_id": client_id,
            "entry": db.health_log_json(row),
        })
        if kind == "meal":
            await health_plan.trigger_day_replan(self, on_date)
        await self.broadcast(await self._health_day_payload(on_date))

    def _freshrss_state(self):
        if self.freshrss is None or not self.freshrss.configured():
            return "not_set_up"
        return "ok"

    async def cards_list(self, ws):
        rows = await self.store.list_active_cards()
        await ws.send_json({
            "type": "cards",
            "items": [db.card_json(r) for r in rows],
            "freshrss": self._freshrss_state(),
        })

    async def cards_archive(self, msg):
        try:
            row = await self.store.archive_card(msg.get("id"))
        except ValueError:
            raise BadRequest("id is not a card id") from None
        if row is None:
            raise BadRequest("That card is gone.")
        await self.broadcast({"type": "cards.changed", "card": db.card_json(row)})

    async def cards_archived(self, ws, msg):
        limit = msg.get("limit", 20)
        if isinstance(limit, bool) or not isinstance(limit, int) or not 1 <= limit <= 50:
            raise BadRequest("limit must be a whole number from 1 to 50")
        before = None
        if msg.get("before") is not None:
            before = _history_cursor(msg.get("before"))
            if before is None:
                raise BadRequest("before must be a time, or the next of an earlier page")
        rows = await self.store.list_archived_cards(before=before, limit=limit)
        more = len(rows) > limit
        rows = rows[:limit]
        nxt = None
        if more and rows:
            last = rows[-1]
            nxt = f"{last['archived_at'].isoformat()}|{last['id']}"
        await ws.send_json({
            "type": "cards.archive",
            "items": [db.card_json(r) for r in rows],
            "next": nxt,
        })

    async def cards_deep(self, ws, msg):
        card_id = msg.get("id")
        try:
            row = await self.store.get_card(card_id)
        except ValueError:
            raise BadRequest("id is not a card id") from None
        if row is None:
            raise BadRequest("That card is gone.")
        await ws.send_json({"type": "cards.deep.progress", "id": str(row["id"]), "stage": "writing"})
        try:
            result = await cards.deep_page(self, row["id"])
        except cards._DeepError as e:
            await ws.send_json({
                "type": "cards.deep",
                "id": str(row["id"]),
                "markdown": None,
                "error": str(e),
            })
            return
        except Exception as e:  # noqa: BLE001
            await ws.send_json({
                "type": "cards.deep",
                "id": str(row["id"]),
                "markdown": None,
                "error": str(e),
            })
            return
        markdown = result["deep_page"]
        ephemeral = isinstance(result, dict) and bool(result.get("_ephemeral"))
        payload = {
            "type": "cards.deep",
            "id": str(row["id"]),
            "markdown": markdown,
            "cached": bool(row["deep_page"]) and not ephemeral,
        }
        if ephemeral:
            payload["gaming"] = True
        await ws.send_json(payload)

    async def chat_send(self, ws, msg, from_voice=False):
        text = msg.get("text")
        client_id = msg.get("client_id")
        if not isinstance(text, str) or not text.strip():
            raise BadRequest("text is empty")
        if len(text) > MAX_TEXT:
            raise BadRequest(f"text is longer than {MAX_TEXT} characters")
        if not isinstance(client_id, str) or not client_id:
            raise BadRequest("client_id is missing")

        # A resend after a dropped connection: same answer, nothing redone.
        old = await self.store.find_client_message(client_id)
        if old:
            await ws.send_json(_ack(client_id, old["chat_id"], old["id"], old["route"],
                                    old["route_model"], old["route_by"], duplicate=True,
                                    channel=old["channel_id"]))
            return

        req_channel = _channel(msg) if msg.get("channel") is not None else None
        existing_channel = None
        if msg.get("chat_id") is not None:
            try:
                existing_channel = await self.store.get_chat_channel(msg.get("chat_id"))
            except ValueError:
                raise BadRequest("chat_id is not a chat id") from None
        if existing_channel is not None:
            if req_channel is not None and req_channel != existing_channel:
                raise BadRequest("chat_id belongs to another channel")
            channel = existing_channel
        else:
            channel = req_channel or "everything"

        mode = msg.get("mode")
        if mode is not None and mode not in db.MODES:
            raise BadRequest(f"mode must be one of {', '.join(db.MODES)}")
        chat_id, stored_mode = await self.store.ensure_chat(msg.get("chat_id"), mode or "auto",
                                                            channel=channel)
        if mode and mode != stored_mode:
            await self.store.set_mode(chat_id, mode)
        mode = mode or stored_mode

        try:
            route, model, route_by, result = await self.route(text, mode)
        except RouteError as e:
            await ws.send_json({"type": "chat.error", "client_id": client_id,
                                "chat_id": str(chat_id), "channel": channel, "text": str(e)})
            return
        mid = await self.store.add_message(chat_id, "riley", text, client_id=client_id,
                                           route=route, route_model=model, route_by=route_by,
                                           router=result)
        if from_voice:
            # The reply to this message is spoken, sentence by sentence.
            self.voice.arm(mid, client_id)
        on_minty = self.s.mode_models.get(mode) if route == "flint" else None
        ack = _ack(client_id, chat_id, mid, route, model or on_minty, route_by, channel=channel)
        await ws.send_json(ack)
        await self.broadcast_except(ws, {**ack, "type": "chat.message", "text": text})
        if route == "flint":
            self._spawn(self.ask_flint(chat_id, mid, on_minty, channel=channel))

    async def broadcast_except(self, ws, event):
        for other in list(self.clients):
            if other is not ws:
                try:
                    await other.send_json(event)
                except Exception:  # noqa: BLE001
                    self.clients.discard(other)

    async def ask_flint(self, chat_id, mid, model=None, channel=None):
        if channel is None:
            channel = await self.store.get_chat_channel(chat_id) or "everything"
        history = await self.store.history(chat_id, before=mid, limit=CONTEXT_MESSAGES)
        extra_sections = None
        if channel == "health":
            health_text = await self.store.get_cassini_file("health.md")
            extra_sections = [("health.md", health_text)]
        messages = await prompts.build_chat_messages(
            self.store, self.system_prompt, history, extra_sections=extra_sections
        )
        # The reply's id is chosen now so voice.say can name it while the
        # text is still arriving. The row is written when the answer is done.
        voice_client = self.voice.pop_armed(mid)
        reply_id = uuid.uuid4() if voice_client else None
        speech = self.voice.open_speech(reply_id, voice_client) if voice_client else None

        async def emit(stage, **fields):
            if stage == "delta":
                event = {"type": "chat.delta", "message_id": str(mid), "channel": channel, **fields}
                if speech:
                    speech.push(fields.get("text") or "")
            else:
                event = {"type": "flint.stage", "message_id": str(mid), "channel": channel,
                         "stage": stage, **fields}
                if model:
                    event["model"] = model
            await self.broadcast(event)

        ctx = tools.ToolContext(
            hub=self,
            store=self.store,
            chat_id=chat_id,
            message_id=mid,
            emit=emit,
        )

        async def run_tool(name, args):
            return await tools.run(name, args, ctx)

        try:
            answer = await self.flint.ask(
                messages, emit, priority=CHAT, model=model,
                tools=tools.schemas(), run_tool=run_tool,
            )
        except FlintError as e:
            if speech:
                speech.hush()
            await self.broadcast({"type": "chat.error", "message_id": str(mid),
                                  "chat_id": str(chat_id), "channel": channel, "text": str(e)})
            return
        for prompt in ctx.prompts:
            if prompt.lower() not in answer.lower():
                extra = f"\n\n{prompt}"
                await emit("delta", text=extra)
                answer = f"{answer}{extra}"
        rid = await self.store.add_message(chat_id, "flint", answer, reply_to=mid, message_id=reply_id)
        if speech:
            speech.close()
        reply = {"type": "chat.reply", "chat_id": str(chat_id), "channel": channel,
                 "reply_to": str(mid), "message_id": str(rid), "author": "flint", "text": answer}
        if model:
            reply["model"] = model
        if ctx.used_dates:
            reply["dates"] = sorted(ctx.used_dates)
        if ctx.changes:
            reply["changes"] = ctx.changes
        await self.broadcast(reply)

    async def phone_reply(self, msg):
        model = msg.get("model")
        text = msg.get("text")
        if model not in ("fast", "smart"):
            raise BadRequest("model must be fast or smart")
        if not isinstance(text, str) or not text.strip():
            raise BadRequest("text is empty")
        try:
            asked = await self.store.get_message(msg.get("reply_to"))
        except (ValueError, TypeError):
            asked = None
        if not asked or asked["author"] != "riley":
            raise BadRequest("reply_to is not one of Riley's messages")
        rid = await self.store.add_message(asked["chat_id"], f"phone-{model}", text,
                                           reply_to=asked["id"])
        await self.broadcast({"type": "chat.reply", "chat_id": str(asked["chat_id"]),
                              "channel": asked["channel_id"],
                              "reply_to": str(asked["id"]), "message_id": str(rid),
                              "author": f"phone-{model}", "text": text})
        # The phone's answer arrives whole. Speak it one sentence at a time
        # when the question was a voice turn.
        voice_client = self.voice.pop_armed(asked["id"])
        if voice_client:
            self.voice.speak_whole(rid, text, voice_client)


class BadRequest(Exception):
    pass


def _read_token_file(path):
    text = Path(path).read_text().strip()
    for line in text.splitlines():
        if line.startswith("CRAWL4AI_API_TOKEN="):
            return line.split("=", 1)[1].strip()
    return text


def parse_mode_models(value):
    """"auto=qwen3.6-x,smart=qwen4-y" -> {"auto": "qwen3.6-x", "smart": "qwen4-y"}."""
    out = {}
    for part in value.replace(";", ",").split(","):
        mode, sep, model = part.partition("=")
        mode, model = mode.strip(), model.strip()
        if not part.strip():
            continue
        if not sep or mode not in db.MODES or not model:
            raise ValueError(f"JARVIS_MODE_MODELS: '{part.strip()}' is not mode=model "
                             f"(modes: {', '.join(db.MODES)})")
        out[mode] = model
    return out


class RouteError(Exception):
    pass


def _history_cursor(value):
    """None, or (datetime, uuid) from "<iso time>" or "<iso time>|<message id>"."""
    if value is None:
        return None
    if not isinstance(value, str) or not value:
        raise BadRequest("before must be a time, or the next of an earlier page")
    stamp, _, mid = value.partition("|")
    try:
        at = datetime.fromisoformat(stamp.replace("Z", "+00:00"))
        if at.tzinfo is None:
            raise ValueError("no time zone")
        # A bare time counts everything at that instant as newer, so the app's own first message stays out.
        return at, (uuid.UUID(mid) if mid else uuid.UUID(int=0))
    except ValueError:
        raise BadRequest("before must be a time, or the next of an earlier page") from None


def _client_id(msg):
    client_id = msg.get("client_id")
    if not isinstance(client_id, str) or not client_id or len(client_id) > 100:
        raise BadRequest("client_id is missing")
    return client_id


def _text(msg, field, limit, required=True):
    value = msg.get(field)
    if value is None and not required:
        return None
    if not isinstance(value, str) or (required and not value.strip()):
        raise BadRequest(f"{field} is empty")
    value = value.strip()
    if len(value) > limit:
        raise BadRequest(f"{field} is longer than {limit} characters")
    return value or None


task_json = db.task_json
item_json = db.item_json


def _channel(msg, default="everything"):
    ch = msg.get("channel")
    if ch is None:
        return default
    if ch not in db.CHANNELS:
        raise BadRequest(f"channel must be one of {', '.join(db.CHANNELS)}")
    return ch


def _ack(client_id, chat_id, mid, route, model, route_by, duplicate=False, channel="everything"):
    ack = {"type": "chat.ack", "client_id": client_id, "chat_id": str(chat_id),
           "channel": channel, "message_id": str(mid), "route": route,
           "model": model, "route_by": route_by}
    if duplicate:
        ack["duplicate"] = True
    return ack


def create_app(settings=None):
    hub = Hub(settings or Settings())

    @contextlib.asynccontextmanager
    async def lifespan(_app):
        await hub.startup()
        try:
            yield
        finally:
            await hub.shutdown()

    app = FastAPI(title="Cassini hub", lifespan=lifespan, docs_url=None, redoc_url=None)
    app.state.hub = hub

    @app.get("/v1/health")
    async def health():
        return {"status": "ok", "flint": hub.flint.state, "up_since": hub.started}

    @app.websocket("/v1/ws")
    async def ws_endpoint(ws: WebSocket):
        t0 = time.perf_counter()
        await ws.accept()
        conn = Conn(ws)
        auth = await hub.auth.state()
        await ws.send_json({
            "type": "ready",
            "hub": "ok",
            "flint": hub.flint.state,
            "auto_phone_model": hub.s.auto_phone_model,
            "auth": {"signed_in": False, **auth},
            "server_ms": round((time.perf_counter() - t0) * 1000, 2),
        })
        try:
            while True:
                incoming = await ws.receive()
                if incoming["type"] == "websocket.disconnect":
                    break
                if incoming.get("bytes") is not None:
                    # Opus packets for the open voice turn. Anything else is ignored.
                    await hub.voice.on_audio(conn, incoming["bytes"])
                    continue
                if incoming.get("text") is None:
                    continue
                try:
                    msg = json.loads(incoming["text"])
                except ValueError:
                    with contextlib.suppress(Exception):
                        await ws.close(code=1003)
                    break
                if not isinstance(msg, dict):
                    await ws.send_json({"type": "error", "text": "send a JSON object"})
                    continue
                try:
                    await hub.handle(conn, msg)
                except BadRequest as e:
                    error = {"type": "error", "for": msg.get("type"),
                             "client_id": msg.get("client_id"), "text": str(e)}
                    if isinstance(msg.get("id"), str):
                        error["id"] = msg["id"]
                    await ws.send_json(error)
        except WebSocketDisconnect:
            pass
        finally:
            hub.voice.drop_conn(conn)
            hub.clients.discard(ws)
            if conn.token:
                with contextlib.suppress(Exception):
                    await hub.auth.touch(conn.token)

    return app

