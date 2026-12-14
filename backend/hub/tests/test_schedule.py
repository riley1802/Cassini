"""Schedule over the socket: items added in the app, and the desktop's
timers shown as automatic runs (hub/schedule.py)."""

import json
import shutil
import uuid
from datetime import date, datetime, timedelta

import pytest

from hub.schedule import Timers, TimerConfigError, parse_config, parse_elapses
from test_hub import recv, signed_in

SAMPLE = """\
  Original form: weekly
Normalized form: Mon *-*-* 00:00:00
    Next elapse: Mon 2026-12-07 00:00:00 CST
       (in UTC): Mon 2026-12-07 06:00:00 UTC
       From now: 3 days left
   Iteration #2: Mon 2026-12-14 00:00:00 CST
       (in UTC): Mon 2026-12-14 06:00:00 UTC
       From now: 1 week 3 days left
"""


async def ask(ws, **msg):
    await ws.send(json.dumps(msg))
    return await recv(ws)


def item(kind="reminder", title="Voice samples", when=None, time=None, **extra):
    when = when or date.today()
    msg = {"type": "schedule.add", "client_id": str(uuid.uuid4()), "kind": kind,
           "title": title, "date": when.isoformat(), **extra}
    if time:
        msg["time"] = time
    return msg


# ------------------------------------------------------------ parsing


def test_parse_elapses_reads_local_times_only():
    assert parse_elapses(SAMPLE) == [datetime(2026, 12, 7, 0, 0), datetime(2026, 12, 14, 0, 0)]


def test_parse_config():
    assert parse_config("") == []
    got = parse_config(json.dumps([
        {"unit": "nix-gc", "label": "Nix cleanup", "on_calendar": "weekly"},
        {"unit": "x", "on_calendar": ["Mon 09:00", "Fri 09:00"]},
    ]))
    assert got == [
        {"unit": "nix-gc", "label": "Nix cleanup", "on_calendar": ["weekly"]},
        {"unit": "x", "label": "x", "on_calendar": ["Mon 09:00", "Fri 09:00"]},
    ]
    for bad in ["{", "{}", '[{"unit": "x"}]', '[{"on_calendar": "daily"}]']:
        with pytest.raises(TimerConfigError):
            parse_config(bad)


def test_parse_config_rejects_a_blank_on_calendar_spec():
    # A blank spec would silently make a timer never fire; say so at startup.
    for bad in ['[{"unit": "x", "on_calendar": ""}]', '[{"unit": "x", "on_calendar": "  "}]']:
        with pytest.raises(TimerConfigError):
            parse_config(bad)
    # A list with a blank entry is as bad as a blank string.
    with pytest.raises(TimerConfigError):
        parse_config('[{"unit": "x", "on_calendar": ["Mon 09:00", ""]}]')


async def test_timers_window_and_failures():
    calls = []

    async def run(spec):
        calls.append(spec)
        if spec == "broken":
            raise RuntimeError("Failed to parse calendar specification")
        return SAMPLE

    timers = Timers([{"unit": "nix-gc", "label": "Nix cleanup", "on_calendar": ["weekly"]},
                     {"unit": "bad", "label": "Bad", "on_calendar": ["broken"]}], run=run)
    runs, ok = await timers.upcoming(date(2026, 12, 3), date(2026, 12, 9))
    assert ok is False  # the broken one is reported, the good one still shown
    assert runs == [{"id": "run:nix-gc:2026-12-07T00:00", "kind": "automatic",
                     "title": "Nix cleanup", "date": "2026-12-07", "time": "00:00",
                     "detail": None, "unit": "nix-gc", "by": "desktop"}]
    await timers.upcoming(date(2026, 12, 3), date(2026, 12, 9))
    assert calls.count("weekly") == 1  # cached


@pytest.mark.skipif(shutil.which("systemd-analyze") is None, reason="no systemd-analyze")
async def test_real_systemd_analyze_gives_a_run_each_day():
    timers = Timers([{"unit": "backup", "label": "Backup", "on_calendar": ["*-*-* 05:00:00"]}])
    tomorrow = date.today() + timedelta(days=1)
    runs, ok = await timers.upcoming(tomorrow, tomorrow + timedelta(days=2))
    assert ok
    assert [(r["date"], r["time"]) for r in runs] == [
        ((tomorrow + timedelta(days=n)).isoformat(), "05:00") for n in range(3)]


# ------------------------------------------------------------ the socket


async def test_add_list_resend_delete(stack):
    async with signed_in(stack) as a, signed_in(stack) as b:
        msg = item(title="Study session", kind="session", time="19:30", detail="HIST 1302")
        ack = await ask(a, **msg)
        assert ack["type"] == "schedule.ack" and ack["client_id"] == msg["client_id"]
        it = ack["item"]
        assert (it["kind"], it["title"], it["time"], it["detail"], it["by"]) == (
            "session", "Study session", "19:30", "HIST 1302", "riley")
        assert await recv(b) == {"type": "schedule.changed", "item": it}

        again = await ask(a, **msg)
        assert again["duplicate"] is True and again["item"]["id"] == it["id"]

        listed = await ask(a, type="schedule.list")
        assert listed["type"] == "schedule" and listed["automatic"] == "off"
        assert listed["from"] == date.today().isoformat()
        assert [i["id"] for i in listed["items"]] == [it["id"]]

        await a.send(json.dumps({"type": "schedule.delete", "id": it["id"]}))
        for ws in (a, b):
            assert await recv(ws) == {"type": "schedule.deleted", "id": it["id"]}
        assert (await ask(a, type="schedule.list"))["items"] == []


async def test_window_and_order(stack):
    today = date.today()
    async with signed_in(stack) as ws:
        for msg in [
            item(title="Later today", time="23:00"),
            item(title="Due today", kind="due"),
            item(title="Tomorrow", when=today + timedelta(days=1), time="08:00"),
            item(title="Yesterday", when=today - timedelta(days=1)),
            item(title="Too far", when=today + timedelta(days=7)),
        ]:
            assert (await ask(ws, **msg))["type"] == "schedule.ack"
        titles = [i["title"] for i in (await ask(ws, type="schedule.list"))["items"]]
        assert titles == ["Due today", "Later today", "Tomorrow"]
        wide = await ask(ws, type="schedule.list", days=8)
        assert [i["title"] for i in wide["items"]][-1] == "Too far"


async def test_automatic_runs_are_merged_in(stack):
    today = date.today()
    when = today + timedelta(days=1)

    async def run(spec):
        return (f"    Next elapse: Fri {when.isoformat()} 03:00:00 CST\n"
                f"   Iteration #2: Sat {(when + timedelta(days=30)).isoformat()} 03:00:00 CST\n")

    stack.hub.timers = Timers([{"unit": "lidarr-drive", "label": "Music to Drive",
                                "on_calendar": ["*-*-* 03:00:00"]}], run=run)
    async with signed_in(stack) as ws:
        await ask(ws, **item(title="Morning class", when=when, time="09:00"))
        await ask(ws, **item(title="Paper due", kind="due", when=when))
        listed = await ask(ws, type="schedule.list")
        assert listed["automatic"] == "ok"
        assert [(i["title"], i["kind"], i["time"]) for i in listed["items"]] == [
            ("Paper due", "due", None),
            ("Music to Drive", "automatic", "03:00"),
            ("Morning class", "reminder", "09:00"),
        ]
        run_id = listed["items"][1]["id"]
        err = await ask(ws, type="schedule.delete", id=run_id)
        assert err["type"] == "error" and "timers" in err["text"]


async def test_bad_requests(stack):
    async with signed_in(stack) as ws:
        for msg, words in [
            ({**item(), "kind": "automatic"}, "kind must be"),
            ({**item(), "date": "12/04/2026"}, "YYYY-MM-DD"),
            ({**item(), "time": "7pm"}, "HH:MM"),
            ({**item(), "title": ""}, "title is empty"),
            ({"type": "schedule.list", "days": 0}, "days"),
            ({"type": "schedule.list", "days": "7"}, "days"),
            ({"type": "schedule.delete", "id": "nope"}, "not a schedule item id"),
            ({"type": "schedule.delete", "id": str(uuid.uuid4())}, "gone"),
        ]:
            err = await ask(ws, **msg)
            assert err["type"] == "error" and words in err["text"], (msg, err)
