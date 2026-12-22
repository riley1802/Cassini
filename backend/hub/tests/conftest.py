"""Test harness: a throwaway Postgres, a fake Flint, a fake router, and the
real hub, each a real server on 127.0.0.1, so the WebSocket, the HTTP
streaming and the SQL are all exercised as they run on the desktop."""

import asyncio
import contextlib
import hashlib
import json
import os
import shutil
import socket
import subprocess
import sys
import tempfile
import uuid
from pathlib import Path

import pytest
import uvicorn
from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse, StreamingResponse

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from hub.app import Settings, create_app  # noqa: E402
from hub.auth import android_origin  # noqa: E402

# The app's signing certificate and the relying party, as the tests use them.
TEST_CERT = hashlib.sha256(b"test signing certificate").hexdigest()
TEST_RP_ID = "hub.test"
TEST_ORIGIN = android_origin(TEST_CERT)
TEST_PIN = "4711"


def free_port():
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


# ------------------------------------------------------------ Postgres


@pytest.fixture(scope="session")
def pg():
    root = Path(tempfile.mkdtemp(prefix="hub-pg-"))
    data, sock = root / "data", root / "sock"
    sock.mkdir()
    subprocess.run(["initdb", "-D", str(data), "-U", "postgres", "--auth=trust", "-E", "UTF8"],
                   check=True, capture_output=True)
    subprocess.run(["pg_ctl", "-D", str(data), "-w", "-l", str(root / "log"), "start",
                    "-o", f"-k {sock} -c listen_addresses=''"],
                   check=True, capture_output=True)
    try:
        yield sock
    finally:
        subprocess.run(["pg_ctl", "-D", str(data), "-m", "immediate", "stop"], capture_output=True)
        shutil.rmtree(root, ignore_errors=True)


@pytest.fixture
def dsn(pg):
    name = "t_" + uuid.uuid4().hex[:12]
    subprocess.run(["createdb", "-h", str(pg), "-U", "postgres", name], check=True)
    return f"postgresql://postgres@/{name}?host={pg}"


# ------------------------------------------------------------ fake Flint


class FakeFlint:
    """llama-server's endpoints, as far as the hub uses them."""

    def __init__(self):
        self.state = "ready"  # ready | asleep | loading
        self.load_seconds = 0.3
        self.think = ["Let me", " think."]
        self.answer = ["Hello", " from", " Flint."]
        self.chunk_delay = 0.01
        self.hold = None  # an asyncio.Event a chat waits on, to keep Flint busy
        self.stall_after = None  # after this many streamed pieces, go silent without closing
        self.requests = []
        self.turns = []  # optional scripted replies: {"think": [...], "answer": [...], "tool_calls": [...]}
        self.key = "test-key"
        # PolyStrata (Dec 15 2026): /v1/status, one model loaded at a time,
        # and a request naming another model loads it first.
        self.polystrata = False
        self.loaded = None  # the loaded model's name, None: nothing loaded
        app = FastAPI()
        self.app = app

        @app.get("/v1/status")
        async def status():
            if not self.polystrata:
                return JSONResponse({"detail": "Not Found"}, 404)
            return {"model": self.loaded or "", "loaded": self.loaded is not None}

        @app.get("/health")
        async def health():
            if self.state == "loading":
                return JSONResponse({"error": {"code": 503, "message": "Loading model"}}, 503)
            return {"status": "ok"}

        @app.get("/props")
        async def props():
            return {"is_sleeping": self.state == "asleep"}

        @app.get("/v1/models")
        async def models():
            return {"data": [{"id": "flint-test"}]}

        @app.post("/v1/chat/completions")
        async def chat(request: Request):
            if request.headers.get("authorization") != f"Bearer {self.key}":
                return JSONResponse({"error": "bad key"}, 401)
            body = await request.json()
            self.requests.append(body)
            turn = self.turns.pop(0) if body.get("max_tokens") != 1 and self.turns else None
            think = turn.get("think", self.think) if turn else self.think
            answer = turn.get("answer", self.answer) if turn else self.answer
            tool_calls = turn.get("tool_calls") if turn else None

            async def stream():
                if self.polystrata and body.get("model") != self.loaded:
                    await asyncio.sleep(self.load_seconds)
                    self.loaded = body.get("model")
                if self.state in ("asleep", "loading"):
                    self.state = "loading"
                    await asyncio.sleep(self.load_seconds)
                    self.state = "ready"
                if self.hold is not None:
                    await self.hold.wait()
                sent = 0
                for kind, t in [("reasoning_content", t) for t in think] + [("content", t) for t in answer]:
                    yield _sse({"choices": [{"delta": {kind: t}}]})
                    sent += 1
                    if self.stall_after is not None and sent >= self.stall_after:
                        await asyncio.Event().wait()  # the stream goes quiet and never closes
                    await asyncio.sleep(self.chunk_delay)
                if tool_calls:
                    for idx, tc in enumerate(tool_calls):
                        fn = tc.get("function") or {}
                        args = fn.get("arguments", "")
                        mid = len(args) // 2
                        yield _sse({"choices": [{"delta": {"tool_calls": [{
                            "index": idx,
                            "id": tc.get("id", f"call_{idx}"),
                            "type": tc.get("type", "function"),
                            "function": {"name": fn.get("name", ""), "arguments": args[:mid]},
                        }]}}]})
                        if args[mid:]:
                            yield _sse({"choices": [{"delta": {"tool_calls": [{
                                "index": idx,
                                "function": {"arguments": args[mid:]},
                            }]}}]})
                    yield _sse({"choices": [{"delta": {}, "finish_reason": "tool_calls"}]})
                else:
                    yield _sse({"choices": [{"delta": {}, "finish_reason": "stop"}]})
                yield "data: [DONE]\n\n"

            return StreamingResponse(stream(), media_type="text/event-stream")


def _sse(obj):
    return f"data: {json.dumps(obj)}\n\n"


def fake_router_app(calls):
    app = FastAPI()

    @app.post("/route")
    async def route(request: Request):
        text = (await request.json())["text"]
        calls.append(text)
        route = "flint" if "hard" in text.lower() else "phone"
        return {"route": route, "confidence": 0.97, "ms": 50.0, "model": "test"}

    return app


async def serve(app, port):
    server = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=port, log_level="warning",
                                           lifespan="on"))
    task = asyncio.create_task(server.serve())
    while not server.started:
        if task.done():
            task.result()
            raise RuntimeError("server stopped before it started (see its log above)")
        await asyncio.sleep(0.02)
    return server, task


@pytest.fixture
async def stack(dsn):
    """Starts fake Flint, fake router and the hub. Yields a namespace."""
    async with _stack(dsn) as s:
        yield s


# Riley's mapping (Dec 15 2026), with test names.
MODE_MODELS = "auto=qwen3.6-test,fast=qwen3.6-test,smart=qwen4-test,flint=flint-test"


@pytest.fixture
async def poly_stack(dsn):
    """The same with a fake PolyStrata and Riley's mode-to-model map."""
    async with _stack(dsn, {"CASSINI_MODE_MODELS": MODE_MODELS}, polystrata=True) as s:
        yield s


@contextlib.asynccontextmanager
async def _stack(dsn, extra_env=None, polystrata=False):
    flint = FakeFlint()
    flint.polystrata = polystrata
    router_calls = []
    flint_port, router_port, hub_port = free_port(), free_port(), free_port()
    key_dir = Path(tempfile.mkdtemp())
    (key_dir / "key").write_text(flint.key + "\n")
    settings = Settings({
        "CASSINI_DB_DSN": dsn,
        "CASSINI_ROUTER_URL": f"http://127.0.0.1:{router_port}",
        "CASSINI_FLINT_URL": f"http://127.0.0.1:{flint_port}",
        "CASSINI_FLINT_KEY_FILE": str(key_dir / "key"),
        "CASSINI_FLINT_START_TIMEOUT": "2",
        "CASSINI_FLINT_WATCH_EVERY": "0.2",
        "CASSINI_RP_ID": TEST_RP_ID,
        "CASSINI_APP_CERTS": TEST_CERT,
        **(extra_env or {}),
    })
    servers = []
    servers.append(await serve(flint.app, flint_port))
    servers.append(await serve(fake_router_app(router_calls), router_port))
    hub_app = create_app(settings)
    servers.append(await serve(hub_app, hub_port))

    class S:
        pass

    s = S()
    s.flint, s.flint_server = flint, servers[0][0]
    s.router_calls = router_calls
    s.url = f"ws://127.0.0.1:{hub_port}/v1/ws"
    s.http = f"http://127.0.0.1:{hub_port}"
    s.hub = hub_app.state.hub
    s.dsn = dsn
    s.pin = TEST_PIN
    await s.hub.auth.set_pin(TEST_PIN)
    try:
        yield s
    finally:
        for server, task in reversed(servers):
            server.should_exit = True
            await task
        shutil.rmtree(key_dir, ignore_errors=True)


os.environ.setdefault("PGCONNECT_TIMEOUT", "5")
