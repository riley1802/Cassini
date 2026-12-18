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


def _to_mins(t):
    return t.hour * 60 + t.minute


def _from_mins(mins):
    mins = max(0, min(mins, 23 * 60 + 45))
    return time(mins // 60, mins % 60)


def _ceil_slot(mins, step=15):
    rem = mins % step
    return mins if rem == 0 else mins + (step - rem)


def _free_slot(start_mins, busy_windows, *, step=30, max_mins=22 * 60 + 30):
    candidate = start_mins
    while candidate <= max_mins:
        conflict = False
        for b_start, b_end in busy_windows:
            if (b_start - 15) <= candidate < b_end:
                conflict = True
                candidate = max(candidate + step, _ceil_slot(b_end, 15))
                break
        if not conflict:
            return candidate
    return min(start_mins, max_mins)


async def _busy_windows(hub, day):
    rows = await hub.store.schedule_items(day, day)
    times = [r["at_time"] for r in rows if r["kind"] != "health" and r["at_time"] is not None]
    if getattr(hub, "timers", None) and hub.timers.timers:
        runs, _ = await hub.timers.upcoming(day, day)
        for run in runs:
            if run.get("time"):
                times.append(datetime.strptime(run["time"], "%H:%M").time())
    windows = []
    for t in times:
        m = _to_mins(t)
        windows.append((m, m + 45))
    windows.sort()
    return windows


async def replan_rules(hub, day=None, *, now_local=None):
    """Deterministic instant shifts for remaining planned health items around Schedule changes & meals."""
    local_now = now_local or hub.now().astimezone(db.HEALTH_TZ)
    target_day = day or local_now.date()
    plans = await hub.store.list_health_plan_items(target_day)
    remaining = [p for p in plans if p["status"] == "planned" and p["at_time"] is not None]
    if not remaining:
        return []

    busy = await _busy_windows(hub, target_day)
    meal_logs = await hub.store.list_health_log(on_date=target_day, kind="meal")
    meal_times = [m["at_time"] for m in meal_logs if m["at_time"] is not None]
    last_meal_mins = max((_to_mins(t) for t in meal_times), default=None)
    now_mins = _to_mins(local_now.time()) if target_day == local_now.date() else 0

    satisfied_meal_id = None
    if last_meal_mins is not None:
        earlier_meals = [
            p for p in remaining if p["kind"] == "meal" and _to_mins(p["at_time"]) <= last_meal_mins + 30
        ]
        if earlier_meals:
            closest = max(earlier_meals, key=lambda p: _to_mins(p["at_time"]))
            if last_meal_mins - _to_mins(closest["at_time"]) <= 180:
                satisfied_meal_id = closest["id"]

    changed = []
    min_next_meal = (last_meal_mins + 210) if last_meal_mins is not None else 0

    for p in remaining:
        old_time = p["at_time"]
        old_mins = _to_mins(old_time)
        if p["id"] == satisfied_meal_id:
            updated = await hub.store.update_health_plan_item(
                p["id"], status="done", made_by="rules"
            )
            if updated is not None:
                changed.append(updated)
            continue

        if last_meal_mins is not None and p["kind"] == "meal" and old_mins < last_meal_mins:
            # Older unlogged meal superseded by a much later meal today.
            updated = await hub.store.update_health_plan_item(
                p["id"], status="skipped", made_by="rules"
            )
            if updated is not None:
                changed.append(updated)
            continue

        target_mins = old_mins
        if p["kind"] == "meal" and min_next_meal > target_mins:
            target_mins = _ceil_slot(min_next_meal, 15)
        if target_day == local_now.date() and target_mins < now_mins - 15:
            target_mins = _ceil_slot(now_mins + 15, 15)

        resolved_mins = _free_slot(target_mins, busy)
        new_time = _from_mins(resolved_mins)
        if p["kind"] == "meal":
            min_next_meal = max(min_next_meal, resolved_mins + 210)

        if new_time != old_time:
            updated = await hub.store.update_health_plan_item(
                p["id"], at_time=new_time, made_by="rules"
            )
            if updated is not None:
                changed.append(updated)

    if changed and hasattr(hub, "broadcast"):
        for row in changed:
            if row["status"] == "skipped":
                continue
            sid = row["schedule_item_id"]
            if sid is not None:
                srow = await hub.store.get_schedule_item(sid)
                if srow is not None:
                    await hub.broadcast({"type": "schedule.changed", "item": db.item_json(srow)})
    return changed


async def refine_health_plan(hub, day=None, *, now_local=None):
    """Background Qwen3.6 refinement after rule shifts; skips when Minty is busy or unreachable."""
    from .dreaming import check_minty_ready

    local_now = now_local or hub.now().astimezone(db.HEALTH_TZ)
    target_day = day or local_now.date()
    plans = await hub.store.list_health_plan_items(target_day)
    if not any(p["status"] == "planned" for p in plans):
        return None

    ok, reason = await check_minty_ready(hub)
    if not ok:
        logger.info("Health plan refinement skipped for %s: %s", target_day.isoformat(), reason)
        return None

    sched_items = await _schedule_summary(hub, target_day)
    health_md = (await hub.store.get_cassini_file("health.md") or "").strip()
    today_logs = [db.health_log_json(r) for r in await hub.store.list_health_log(on_date=target_day)]
    current_plan = [db.health_plan_json(p) for p in plans]
    payload = {
        "plan_date": target_day.isoformat(),
        "current_time": local_now.strftime("%H:%M"),
        "schedule": sched_items,
        "health_profile": health_md or "(none saved yet)",
        "today_health_log": today_logs,
        "current_plan": current_plan,
        "note": "Refine only remaining planned items cleanly around updated schedule and today's meals.",
    }
    messages = [
        {"role": "system", "content": PLAN_SYSTEM_PROMPT},
        {"role": "user", "content": json.dumps(payload, indent=2)},
    ]

    async def quiet(_stage, **_fields):
        pass

    try:
        answer = await hub.flint.ask(
            messages, quiet, priority=BACKGROUND, model=_dream_model(hub)
        )
    except FlintError as e:
        logger.warning("Health plan refinement failed for %s: %s", target_day.isoformat(), e)
        return None

    specs = extract_plan_items(answer)
    if not specs:
        return None

    created, removed_sched_ids = await hub.store.replace_unstarted_health_plan(
        target_day, specs, made_by="cassini"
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


async def trigger_day_replan(hub, on_date):
    """Applies instant rules for today and queues Minty Qwen3.6 refinement in the background."""
    if hub is None:
        return []
    local_now = hub.now().astimezone(db.HEALTH_TZ)
    if on_date != local_now.date():
        return []
    plans = await hub.store.list_health_plan_items(on_date)
    if not any(p["status"] == "planned" for p in plans):
        return []
    changed = await replan_rules(hub, on_date, now_local=local_now)
    if hasattr(hub, "_spawn") and getattr(hub, "flint", None) is not None:
        hub._spawn(refine_health_plan(hub, on_date, now_local=local_now))
    return changed
