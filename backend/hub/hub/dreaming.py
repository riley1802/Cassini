"""Nightly dreaming job around 4 AM America/Chicago (job 4)."""

import asyncio
from datetime import datetime, time, timedelta, timezone
import logging
from urllib.parse import urlsplit
from zoneinfo import ZoneInfo

import httpx

from . import health_plan, prompts, tools
from .flint import BACKGROUND, FlintError

logger = logging.getLogger("hub.dreaming")
CHICAGO = ZoneInfo("America/Chicago")
DREAM_TOOLS = ("edit_user", "edit_soul", "edit_opinion")


def default_minty_status_url(flint_url):
    """Best-effort Minty whats-running URL derived from PolyStrata's URL."""
    if not flint_url:
        return ""
    u = urlsplit(flint_url)
    if not u.hostname or u.hostname in ("127.0.0.1", "localhost"):
        return ""
    scheme = u.scheme or "https"
    return f"{scheme}://{u.hostname}:8098/state.json"


def _has_mxbikes_in_status(data):
    """True when PolyStrata /v1/status or whats-running /state.json reports MX Bikes or a Steam game."""
    if not isinstance(data, dict):
        return False
    if data.get("mxbikes") or data.get("gaming"):
        return True
    for group in ("you", "system", "program", "rest"):
        items = data.get(group)
        if not isinstance(items, list):
            continue
        for item in items:
            if not isinstance(item, dict):
                continue
            blob = " ".join(
                str(item.get(k) or "") for k in ("name", "detail", "from", "status")
            ).lower()
            if "mxbikes" in blob or "mx bikes" in blob or "/steamapps/common/" in blob:
                return True
    return False


async def check_minty_ready(hub):
    """Returns (ok: bool, skip_reason: str | None) for Minty reachability and MX Bikes."""
    state = await hub.flint.probe()
    if state in ("not_configured", "unreachable"):
        return False, f"Minty is unreachable ({state})"

    if hub.is_gaming is not None:
        gaming = await hub.is_gaming() if asyncio.iscoroutinefunction(hub.is_gaming) else hub.is_gaming()
        if gaming:
            return False, "MX Bikes is running on Minty"

    st = await hub.flint._status()
    if _has_mxbikes_in_status(st):
        return False, "MX Bikes is running on Minty"

    status_url = hub.s.minty_status_url
    if status_url and hub.http is not None:
        try:
            r = await hub.http.get(status_url, timeout=3.0)
            if r.status_code == 200 and _has_mxbikes_in_status(r.json()):
                return False, "MX Bikes is running on Minty"
        except (httpx.HTTPError, ValueError):
            pass

    return True, None


class Dreamer:
    def __init__(self, hub):
        self.hub = hub
        self._summary_lock = asyncio.Lock()

    def model(self):
        return (
            self.hub.s.dream_model
            or self.hub.s.mode_models.get("auto")
            or self.hub.s.mode_models.get("fast")
        )

    async def watch(self):
        """Checks periodically whether it is around 4 AM Central and today's dream hasn't run."""
        every = self.hub.s.dream_watch_every
        while True:
            try:
                await self.tick()
            except asyncio.CancelledError:
                raise
            except Exception as e:  # noqa: BLE001
                logger.exception("Dreaming watcher error: %s", e)
            await asyncio.sleep(every)

    async def tick(self):
        local_now = self.hub.now().astimezone(CHICAGO)
        if local_now.hour != self.hub.s.dream_hour:
            return None
        return await self.run_once(local_now=local_now)

    async def run_once(self, *, local_now=None):
        hub = self.hub
        store = hub.store
        if local_now is None:
            local_now = hub.now().astimezone(CHICAGO)
        dream_date = local_now.date()

        run = await store.start_dream_run(dream_date)
        if run is None:
            return None  # already attempted tonight

        run_id = run["id"]
        ok, reason = await check_minty_ready(hub)
        if not ok:
            logger.info("Nightly dreaming skipped for %s: %s", dream_date.isoformat(), reason)
            return await store.finish_dream_run(run_id, status="skipped", reason=reason)

        model = self.model()
        messages = await self._build_messages(local_now)
        ctx = tools.ToolContext(
            hub=hub,
            store=store,
            message_id=None,
            dream_run_id=run_id,
            actor="dreaming",
        )

        async def quiet(_stage, **_fields):
            pass

        async def run_tool(name, args):
            return await tools.run(name, args, ctx)

        try:
            coro = hub.flint.ask(
                messages,
                quiet,
                priority=BACKGROUND,
                model=model,
                tools=tools.schemas(DREAM_TOOLS),
                run_tool=run_tool,
            )
            if hub.s.dream_timeout is not None:
                answer = await asyncio.wait_for(coro, timeout=hub.s.dream_timeout)
            else:
                answer = await coro
        except (FlintError, asyncio.TimeoutError) as e:
            logger.warning("Nightly dreaming failed for %s: %s", dream_date.isoformat(), e)
            return await store.finish_dream_run(run_id, status="failed", reason=str(e))

        logger.info("Nightly dreaming completed for %s (%d edits)", dream_date.isoformat(), len(ctx.changes))
        finished = await store.finish_dream_run(run_id, status="ran", reason="completed", summary=answer)
        try:
            if await health_plan.has_health_context(hub, dream_date):
                await health_plan.generate_daily_health_plan(hub, dream_date, made_by="dreaming")
        except Exception as e:  # noqa: BLE001
            logger.warning("Nightly health plan failed for %s: %s", dream_date.isoformat(), e)
        return finished

    async def deliver_pending_summary(self):
        """Sends any unsent morning dreaming summary once the user opens the app."""
        async with self._summary_lock:
            store = self.hub.store
            run = await store.pending_morning_summary()
            if run is None:
                return None
            change_rows = await store.list_tool_changes(dream_run_id=run["id"])
            if not change_rows:
                await store.mark_morning_summary_sent(run["id"], message_id=None)
                return None
            lines = ["Good morning, Sir. Here's what I updated while dreaming:"]
            lines.extend(f"- {r['summary']}" for r in change_rows)
            text = "\n".join(lines)
            changes = [
                {
                    "id": str(r["id"]),
                    "kind": r["kind"],
                    "summary": r["summary"],
                    "undone": r["undone_at"] is not None,
                }
                for r in change_rows
            ]
            chat_id = await store.latest_chat_id()
            if chat_id is None:
                chat_id, _ = await store.ensure_chat(mode="auto")
            mid = await store.add_message(chat_id, "dreaming", text, reply_to=None)
            await store.mark_morning_summary_sent(run["id"], message_id=mid)
            event = {
                "type": "chat.reply",
                "chat_id": str(chat_id),
                "channel": "everything",
                "reply_to": None,
                "message_id": str(mid),
                "author": "dreaming",
                "text": text,
                "changes": changes,
            }
            await self.hub.broadcast(event)
            return event

    async def _build_messages(self, local_now):
        hub = self.hub
        store = hub.store
        end_local = local_now
        start_local = datetime.combine(local_now.date() - timedelta(days=1), time.min, tzinfo=CHICAGO)
        rows = await store.messages_between(start_local.astimezone(timezone.utc), end_local.astimezone(timezone.utc))

        if rows:
            transcript_lines = []
            for r in rows:
                stamp = r["created_at"].astimezone(CHICAGO).strftime("%Y-%m-%d %H:%M")
                transcript_lines.append(f"[{stamp}] {r['author']}: {r['text']}")
            day_text = "\n".join(transcript_lines)
        else:
            day_text = "(No chat messages in the last day.)"

        soul = await store.get_cassini_file("soul.md")
        opinions = await store.get_cassini_file("opinions.md")
        user = await store.get_cassini_file("user.md")
        dream_note = (
            "Nightly dreaming mode (4 AM America/Chicago). Review the day's messages and your "
            "current files (`user.md`, `soul.md`, and `opinions.md`). Use `edit_user`, `edit_soul`, "
            "or `edit_opinion` only when something genuinely earned an update, always giving a "
            "concise one-line `why`. Reply with a brief summary of what you updated or nothing changed."
        )
        return prompts.assemble_messages(
            hub.system_prompt,
            soul,
            opinions,
            user,
            [("riley", f"Here are the recent messages up to {local_now.strftime('%Y-%m-%d %H:%M %Z')}:\n\n{day_text}")],
            extra_sections=[("Dreaming instructions", dream_note)],
            opinions_label="opinions.md",
        )
