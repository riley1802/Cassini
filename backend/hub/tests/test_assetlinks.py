"""The public file: exactly one path, exactly the JSON Google expects."""

import json
import sys
import threading
from http.server import ThreadingHTTPServer
from pathlib import Path

import httpx
import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import assetlinks  # noqa: E402
from conftest import TEST_CERT, free_port  # noqa: E402


@pytest.fixture
def site():
    port = free_port()
    body = assetlinks.statement("dev.riley.cassini", [TEST_CERT])
    server = ThreadingHTTPServer(("127.0.0.1", port), assetlinks.handler(body))
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        yield f"http://127.0.0.1:{port}"
    finally:
        server.shutdown()
        server.server_close()


def test_serves_the_statement_as_json(site):
    r = httpx.get(site + "/.well-known/assetlinks.json", trust_env=False)
    assert r.status_code == 200
    assert r.headers["content-type"] == "application/json"
    [st] = r.json()
    assert st["relation"] == ["delegate_permission/common.handle_all_urls",
                              "delegate_permission/common.get_login_creds"]
    assert st["target"]["namespace"] == "android_app"
    assert st["target"]["package_name"] == "dev.riley.cassini"
    [fp] = st["target"]["sha256_cert_fingerprints"]
    assert fp.replace(":", "").lower() == TEST_CERT and fp == fp.upper() and fp.count(":") == 31
    assert httpx.head(site + "/.well-known/assetlinks.json", trust_env=False).status_code == 200


@pytest.mark.parametrize("path", ["/", "/v1/ws", "/v1/health", "/.well-known/",
                                  "/.well-known/assetlinks.json?x=1",
                                  "/.well-known/assetlinks.json/", "/../etc/passwd"])
def test_nothing_else_is_served(site, path):
    r = httpx.get(site + path, trust_env=False, follow_redirects=False)
    assert r.status_code == 404


def test_only_get_and_head(site):
    r = httpx.post(site + "/.well-known/assetlinks.json", trust_env=False)
    assert r.status_code == 501


def test_a_bad_fingerprint_is_refused():
    with pytest.raises(ValueError):
        assetlinks.statement("dev.riley.cassini", ["AB:CD"])
    json.loads(assetlinks.statement("p", ["ab" * 32]))
