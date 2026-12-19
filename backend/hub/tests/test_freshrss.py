"""FreshRSS client against a fake Google Reader API."""

import tempfile
from pathlib import Path

import httpx
import pytest

from conftest import free_port, serve
from fake_freshrss import FakeFreshRSS
from hub.freshrss import FreshRSS, FreshRSSError, url_is_feed


async def _client(fake, password="api-pass"):
    port = free_port()
    server, task = await serve(fake.app, port)
    pw = Path(tempfile.mkdtemp()) / "pass"
    pw.write_text(password + "\n")
    http = httpx.AsyncClient(timeout=10.0, trust_env=False)
    client = FreshRSS(f"http://127.0.0.1:{port}", "admin", str(pw), http)
    return client, http, server, task, port


async def _close(http, server, task):
    await http.aclose()
    server.should_exit = True
    await task


async def test_login_list_and_401_relogin():
    fake = FakeFreshRSS()
    client, http, server, task, _port = await _client(fake)
    try:
        feeds = await client.list_feeds()
        assert feeds[0]["title"] == "Self-Host Weekly"
        assert fake.logins == 1
        fake.force_401 = True
        cats = await client.list_categories()
        assert "Self-hosting" in cats
        assert fake.logins == 2
    finally:
        await _close(http, server, task)


async def test_quickadd_edit_unsubscribe():
    fake = FakeFreshRSS()
    client, http, server, task, port = await _client(fake)
    try:
        added = await client.add_feed(f"http://127.0.0.1:{port}/feed.xml", category="Gaming")
        assert added["url"].endswith("/feed.xml")
        assert fake.added
        edited = await client.edit_feed(added["id"], title="Renamed", category="Self-hosting")
        assert edited["title"] == "Renamed"
        await client.remove_feed(added["id"])
        ids = [f["id"] for f in await client.list_feeds()]
        assert added["id"] not in ids
    finally:
        await _close(http, server, task)


async def test_items_and_mark_read():
    fake = FakeFreshRSS()
    client, http, server, task, _port = await _client(fake)
    try:
        items = await client.items(category="Self-hosting", unread_only=True)
        assert items[0]["url"] == "https://example.test/one"
        await client.mark_read([items[0]["id"]])
        left = await client.items(category="Self-hosting", unread_only=True)
        assert left == []
    finally:
        await _close(http, server, task)


async def test_bad_password_is_a_clear_error():
    fake = FakeFreshRSS()
    client, http, server, task, _port = await _client(fake, password="wrong")
    try:
        with pytest.raises(FreshRSSError, match="refused"):
            await client.list_feeds()
    finally:
        await _close(http, server, task)


async def test_url_is_feed_accepts_rss_and_rejects_html():
    fake = FakeFreshRSS()
    port = free_port()
    server, task = await serve(fake.app, port)
    http = httpx.AsyncClient(timeout=10.0, trust_env=False)
    try:
        assert await url_is_feed(http, f"http://127.0.0.1:{port}/feed.xml")
        with pytest.raises(FreshRSSError):
            await url_is_feed(http, f"http://127.0.0.1:{port}/reader/api/0/token")
    finally:
        await http.aclose()
        server.should_exit = True
        await task
