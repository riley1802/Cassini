"""Settings read the new CASSINI_ names first and the old JARVIS_ names as a
fallback, while the desktop moves over (Nix-forge restructure, Dec 2026)."""
import inspect
import re

from hub import app
from hub.app import Settings


def test_new_name_is_read():
    s = Settings({"CASSINI_DB_DSN": "postgresql:///cassini", "CASSINI_TTS_URL": "http://127.0.0.1:1"})
    assert s.db_dsn == "postgresql:///cassini"
    assert s.tts_url == "http://127.0.0.1:1"


def test_old_name_still_works():
    s = Settings({"JARVIS_DB_DSN": "postgresql:///jarvis", "JARVIS_ROUTER_URL": "http://127.0.0.1:2/"})
    assert s.db_dsn == "postgresql:///jarvis"
    assert s.router_url == "http://127.0.0.1:2"


def test_new_name_wins_over_old():
    s = Settings({"CASSINI_DB_DSN": "postgresql:///cassini", "JARVIS_DB_DSN": "postgresql:///jarvis"})
    assert s.db_dsn == "postgresql:///cassini"


def test_defaults_when_neither_is_set():
    s = Settings({})
    assert s.db_dsn == "postgresql:///jarvis?host=/run/postgresql"
    assert s.auto_phone_model == "fast"


def test_every_setting_reads_the_new_name():
    # Every JARVIS_ setting the hub reads, given only under its CASSINI_ name,
    # is either picked up (the settings change) or refused as a bad value
    # (which also means it was read).
    names = sorted(set(re.findall(r'env\.get\("JARVIS_([A-Z0-9_]+)"', inspect.getsource(app.Settings.__init__))))
    assert len(names) > 20, names
    base = vars(Settings({}))
    for name in names:
        read = False
        # "0" for on/off settings that are on by default.
        for value in ("7", "0"):
            try:
                read = vars(Settings({"CASSINI_" + name: value})) != base
            except Exception:
                read = True
            if read:
                break
        assert read, name
