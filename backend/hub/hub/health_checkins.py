"""Spaced food and water check-in alerts without landing on Schedule events (job 8 step 8)."""

import asyncio
from datetime import datetime, time, timezone
import logging

from . import db, health_plan

logger = logging.getLogger("hub.health_checkins")

ACTIVE_START_HOUR = 8
ACTIVE_END_HOUR = 22
MIN_ANY_GAP_SECONDS = 60 * 60


def _in_busy_window(now_mins, busy_windows):
    return any(b_start <= now_mins < b_end for b_start, b_end in busy_windows)


class CheckinWatcher:
    def __init__(self, hub):
        self.hub = hub

    async def watch(self):
        every = self.hub.s.health_checkin_watch_every
        while True:
            try:
                await self.tick()
            except asyncio.CancelledError:
                raise
            except Exception as e:  # noqa: BLE001
                logger.exception("Health check-in watcher error: %s", e)
            await asyncio.sleep(every)

    async def tick(self, *, now=None):
        hub = self.hub
        store = hub.store
        meal_gap = hub.s.health_meal_gap_hours
        water_gap = hub.s.health_water_gap_hours
        if meal_gap is None and water_gap is None:
            return None

        now_utc = now or hub.now()
        if now_utc.tzinfo is None:
            now_utc = now_utc.replace(tzinfo=timezone.utc)
        local_now = now_utc.astimezone(db.HEALTH_TZ)
        if local_now.hour < ACTIVE_START_HOUR or local_now.hour >= ACTIVE_END_HOUR:
            return None

        day = local_now.date()
        busy = await health_plan._busy_windows(hub, day)
        now_mins = health_plan._to_mins(local_now.time())
        if _in_busy_window(now_mins, busy):
            return None

        last_any = await store.last_health_checkin(day)
        if last_any is not None and (now_utc - last_any["sent_at"]).total_seconds() < MIN_ANY_GAP_SECONDS:
            return None

        morning_utc = datetime.combine(
            day, time(ACTIVE_START_HOUR, 0), tzinfo=db.HEALTH_TZ
        ).astimezone(timezone.utc)

        candidate = await self._due_kind(
            store,
            kind="meal",
            log_kinds=("meal", "snack"),
            gap_hours=meal_gap,
            day=day,
            now_utc=now_utc,
            baseline_utc=morning_utc,
            title="Meal check-in",
            body="It's been a bit since your last meal or snack.",
        )
        if candidate is None:
            candidate = await self._due_kind(
                store,
                kind="water",
                log_kinds=("water",),
                gap_hours=water_gap,
                day=day,
                now_utc=now_utc,
                baseline_utc=morning_utc,
                title="Water check-in",
                body="Had any water recently?",
            )
        if candidate is None:
            return None

        ci_kind, title, body = candidate
        row = await store.add_health_checkin(
            ci_kind, day, title, body, scheduled_for=now_utc, sent_at=now_utc
        )
        event = {
            "type": "health.checkin",
            "id": str(row["id"]),
            "kind": ci_kind,
            "title": title,
            "body": body,
            "date": day.isoformat(),
            "sent_at": row["sent_at"].isoformat(),
        }
        if hasattr(hub, "broadcast"):
            await hub.broadcast(event)
        return event

    async def _due_kind(self, store, *, kind, log_kinds, gap_hours, day, now_utc, baseline_utc, title, body):
        if gap_hours is None or gap_hours <= 0:
            return None
        gap_seconds = gap_hours * 3600.0
        last_ci = await store.last_health_checkin(day, kind=kind)
        if last_ci is not None and (now_utc - last_ci["sent_at"]).total_seconds() < gap_seconds:
            return None
        last_log = await store.latest_health_log(log_kinds, on_date=day, before=now_utc)
        ref_utc = last_log["logged_at"] if last_log is not None else baseline_utc
        if (now_utc - ref_utc).total_seconds() < gap_seconds:
            return None
        return (kind, title, body)
