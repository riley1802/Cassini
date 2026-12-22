"""The desktop's timed jobs, for the app's Schedule (Riley's pick, Dec 3 2026).

The hub doesn't store them. Its service config names the systemd timers to
show and their OnCalendar specs (CASSINI_SCHEDULE_TIMERS, set by Nix-forge
from the timers themselves), and this module asks `systemd-analyze calendar`
when each fires next. That is systemd's own calendar logic, so "weekly" or
"Mon..Fri 09:00" come out exactly as the timer will run them, and it needs
no D-Bus, so it works inside the hub's sandbox.

Times come back in the hub's local time zone, which is Riley's, and are
passed to the app as local date and time, like every Schedule item.
"""

import asyncio
import json
import logging
import re
import time
from datetime import date, datetime

log = logging.getLogger(__name__)

# "    Next elapse: Fri 2026-12-04 04:30:00 CST" and "   Iteration #2: Sat ..."
_LINE = re.compile(
    r"^\s*(?:Next elapse|Iteration #\d+):\s+\w+\s+(\d{4}-\d{2}-\d{2})\s+(\d{2}:\d{2}:\d{2})\b"
)

ITERATIONS = 64  # enough for a daily job over two months; the window cuts it


class TimerConfigError(ValueError):
    pass


def parse_config(text):
    """The CASSINI_SCHEDULE_TIMERS JSON: a list of
    {"unit": "restic-backups-desktop", "label": "Backup", "on_calendar": "*-*-* 05:00:00"},
    where on_calendar may also be a list, as a timer can have several."""
    if not text or not text.strip():
        return []
    try:
        raw = json.loads(text)
    except ValueError as e:
        raise TimerConfigError(f"CASSINI_SCHEDULE_TIMERS is not JSON: {e}") from e
    if not isinstance(raw, list):
        raise TimerConfigError("CASSINI_SCHEDULE_TIMERS must be a JSON list")
    out = []
    for t in raw:
        if not isinstance(t, dict) or not isinstance(t.get("unit"), str) or not t["unit"]:
            raise TimerConfigError(f"each timer needs a unit: {t!r}")
        specs = t.get("on_calendar")
        if isinstance(specs, str):
            specs = [specs]
        if not specs or not all(isinstance(s, str) and s.strip() for s in specs):
            raise TimerConfigError(f"timer {t['unit']} needs on_calendar")
        out.append({"unit": t["unit"], "label": str(t.get("label") or t["unit"]),
                    "on_calendar": specs})
    return out


def parse_elapses(output):
    """Every (date, time) systemd-analyze printed, in order."""
    out = []
    for line in output.splitlines():
        m = _LINE.match(line)
        if m:
            out.append(datetime.strptime(f"{m[1]} {m[2]}", "%Y-%m-%d %H:%M:%S"))
    return out


async def run_systemd_analyze(binary, spec):
    proc = await asyncio.create_subprocess_exec(
        binary, "calendar", f"--iterations={ITERATIONS}", spec,
        stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE,
    )
    try:
        out, err = await asyncio.wait_for(proc.communicate(), 5)
    except asyncio.TimeoutError:
        proc.kill()
        raise
    if proc.returncode != 0:
        raise RuntimeError(err.decode(errors="replace").strip() or f"exit {proc.returncode}")
    return out.decode(errors="replace")


class Timers:
    """When each configured timer runs next. `run(spec)` returns
    systemd-analyze's output; tests pass their own."""

    def __init__(self, timers, binary="systemd-analyze", run=None, cache_seconds=60):
        self.timers = timers
        self._run = run or (lambda spec: run_systemd_analyze(binary, spec))
        self._cache = {}
        self.cache_seconds = cache_seconds

    async def _elapses(self, spec):
        hit = self._cache.get(spec)
        if hit and time.monotonic() - hit[0] < self.cache_seconds:
            return hit[1]
        found = parse_elapses(await self._run(spec))
        self._cache[spec] = (time.monotonic(), found)
        return found

    async def upcoming(self, start: date, end: date):
        """(runs, ok): each run from now on, dated `start` to `end`, as a dict
        the app can show. ok is False when any timer couldn't be read, in
        which case the runs of the others are still returned."""
        runs, ok = [], True
        for t in self.timers:
            seen = set()
            for spec in t["on_calendar"]:
                try:
                    found = await self._elapses(spec)
                except (OSError, RuntimeError, asyncio.TimeoutError) as e:
                    log.warning("timer %s (%s): %s", t["unit"], spec, e)
                    ok = False
                    continue
                for at in found:
                    if start <= at.date() <= end and at not in seen:
                        seen.add(at)
                        runs.append(run_item(t, at))
        runs.sort(key=lambda r: (r["date"], r["time"], r["title"]))
        return runs, ok


def run_item(timer, at):
    return {
        "id": f"run:{timer['unit']}:{at.strftime('%Y-%m-%dT%H:%M')}",
        "kind": "automatic",
        "title": timer["label"],
        "date": at.date().isoformat(),
        "time": at.strftime("%H:%M"),
        "detail": None,
        "unit": timer["unit"],
        "by": "desktop",
    }
