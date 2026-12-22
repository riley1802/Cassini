"""Settings are read under their CASSINI_ names only. The JARVIS_ names went
away once the desktop had moved over (Nix-forge restructure, Dec 2026)."""
import inspect
import re

from hub import app
from hub.app import Settings


def test_new_name_is_read():
    s = Settings({"CASSINI_DB_DSN": "postgresql:///other", "CASSINI_TTS_URL": "http://127.0.0.1:1"})
    assert s.db_dsn == "postgresql:///other"
    assert s.tts_url == "http://127.0.0.1:1"


def test_old_name_is_ignored():
    old = {"JARVIS_DB_DSN": "postgresql:///other", "JARVIS_ROUTER_URL": "http://127.0.0.1:2"}
    assert vars(Settings(old)) == vars(Settings({}))


def test_defaults():
    s = Settings({})
    assert s.db_dsn == "postgresql:///cassini?host=/run/postgresql"
    assert s.auto_phone_model == "fast"


def test_every_setting_reads_its_name():
    # Every setting the hub reads is either picked up (the settings change) or
    # refused as a bad value (which also means it was read).
    names = sorted(set(re.findall(r'env\.get\("CASSINI_([A-Z0-9_]+)"', inspect.getsource(app.Settings.__init__))))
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
