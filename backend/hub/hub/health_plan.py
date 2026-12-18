"""Nightly health day planning and deterministic + Qwen3.6 re-planning (job 8 steps 6 & 7)."""

from datetime import date, datetime, time, timedelta
import json
import logging

from . import db
from .flint import BACKGROUND, FlintError

logger = logging.getLogger("hub.health_plan")

PLAN_SYSTEM_PROMPT = (
    "You plan Riley's daily health rhythm (meals, snacks, water, rest/sleep cues) around his real schedule "
    "and open work. Reply ONLY with JSON matching: "
    '{"items": [{"time": "HH:MM", "kind": "meal|snack|water|med|sleep|note", "title": "...", "detail": "..."}]}. '
    "Use 24-hour HH:MM local times (America/Chicago) that do not collide with his fixed schedule commitments."
)


async def has_health_context(hub, day):
    store = hub.store
    profile = await store.get_cassini_file("health.md")
    if profile and profile.strip():
        return True
    recent = await store.list_health_log(start_date=day - timedelta(days=7), end_date=day, limit=1)
    if recent:
        return True
    planned = await store.list_health_plan_items(day)
    return bool(planned)


def extract_plan_items(raw_text):
    """Parses JSON plan output from Qwen3.6 into validated store-ready item dicts."""
    if not isinstance(raw_text, str):
        return []
    text = raw_text.strip()
    if text.startswith("```"):
        lines = text.splitlines()
        if len(lines) >= 3:
            text = "\n".join(lines[1:-1] if lines[-1].strip() == "```" else lines[1:]).strip()
    try:
        data = json.loads(text)
    except ValueError:
        start_obj = text.find("{")
        end_obj = text.rfind("}")
        start_arr = text.find("[")
        end_arr = text.rfind("]")
        snippet = None
        if start_obj != -1 and end_obj > start_obj and (start_arr == -1 or start_obj < start_arr):
            snippet = text[start_obj : end_obj + 1]
        elif start_arr != -1 and end_arr > start_arr:
            snippet = text[start_arr : end_arr + 1]
        if not snippet:
            return []
        try:
            data = json.loads(snippet)
        except ValueError:
            return []

    raw_items = data.get("items") if isinstance(data, dict) else data
    if not isinstance(raw_items, list):
        return []

    parsed = []
    for entry in raw_items:
        if not isinstance(entry, dict):
            continue
        kind = entry.get("kind")
        if kind not in db.HEALTH_PLAN_KINDS:
            continue
        title = entry.get("title")
        if not isinstance(title, str) or not title.strip():
            continue
        title = title.strip()[:500]
        detail = entry.get("detail")
        if isinstance(detail, str):
            detail = detail.strip()[:2000] or None
        else:
            detail = None
        at_time = None
        t_raw = entry.get("time")
        if isinstance(t_raw, str) and t_raw.strip():
            try:
                at_time = datetime.strptime(t_raw.strip(), "%H:%M").time()
            except ValueError:
                continue
        parsed.append({"kind": kind, "title": title, "detail": detail, "at_time": at_time})
    return parsed


def _dream_model(hub):
    return (
        hub.s.dream_model
        or hub.s.mode_models.get("auto")
        or hub.s.mode_models.get("fast")
    )


async def _schedule_summary(hub, day):
    rows = await hub.store.schedule_items(day, day)
    items = [db.item_json(r) for r in rows if r["kind"] != "health"]
    if getattr(hub, "timers", None) and hub.timers.timers:
        runs, _ = await hub.timers.upcoming(day, day)
        items.extend(runs)
    items.sort(key=lambda i: (i["time"] or "", i["title"]))
    return items


async def generate_daily_health_plan(hub, day=None, *, made_by="dreaming", force=False):
    """Calls Qwen3.6 at BACKGROUND priority to generate `day`'s health plan mirrored to Schedule."""
    if day is None:
        day = hub.now().astimezone(db.HEALTH_TZ).date()
    if not force:
        existing = await hub.store.list_health_plan_items(day)
        if existing:
            return existing

    sched_items = await _schedule_summary(hub, day)
    task_rows = await hub.store.tasks()
    open_tasks = [
        {"title": t["title"], "status": t["status"], "owner": t["owner"]}
        for t in task_rows
        if t["status"] != "done"
    ][:25]
    health_md = (await hub.store.get_cassini_file("health.md") or "").strip()
    recent_logs = [
        db.health_log_json(r)
        for r in await hub.store.list_health_log(start_date=day - timedelta(days=2), end_date=day)
    ]

    context_payload = {
        "plan_date": day.isoformat(),
        "schedule": sched_items,
        "open_tasks": open_tasks,
        "health_profile": health_md or "(none saved yet)",
        "recent_health_log": recent_logs,
    }
    messages = [
        {"role": "system", "content": PLAN_SYSTEM_PROMPT},
        {"role": "user", "content": json.dumps(context_payload, indent=2)},
    ]

    async def quiet(_stage, **_fields):
        pass

    try:
        answer = await hub.flint.ask(
            messages,
            quiet,
            priority=BACKGROUND,
            model=_dream_model(hub),
        )
    except FlintError as e:
        logger.warning("Health plan model call failed for %s: %s", day.isoformat(), e)
        return []

    specs = extract_plan_items(answer)
    if not specs:
        return []

    created, removed_sched_ids = await hub.store.replace_unstarted_health_plan(
        day, specs, made_by=made_by
    )
    if hasattr(hub, "broadcast"):
        for sid in removed_sched_ids:
            await hub.broadcast({"type": "schedule.deleted", "id": sid})
        for plan_row in created:
            if plan_row["schedule_item_id"] is not None:
                srow = await hub.store.get_schedule_item(plan_row["schedule_item_id"])
                if srow is not None:
                    await hub.broadcast({"type": "schedule.changed", "item": db.item_json(srow)})
    return created
