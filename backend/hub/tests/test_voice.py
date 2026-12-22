"""Tap to talk: a fake speech-to-text socket and a fake voice, no GPU and no network."""

import asyncio
import base64
import json
import time
import uuid

import asyncpg
from fastapi import FastAPI, WebSocket
from fastapi import Request
from starlette.responses import JSONResponse, Response

from hub.voice import CODE_NOTE, SentenceBuffer
from test_hub import recv

from conftest import _stack, free_port, serve


def _spoken(text):
    buf = SentenceBuffer()
    return buf.feed(text) + buf.flush()


def test_sentences_keep_decimals_and_abbreviations():
    assert _spoken("It is 3.5 degrees.") == ["It is 3.5 degrees."]
    assert _spoken("Ask Mr. Smith.") == ["Ask Mr. Smith."]
    assert _spoken("Ask Dr. Smith.") == ["Ask Dr. Smith."]
    assert _spoken("See e.g. this. Then stop.") == ["See e.g. this.", "Then stop."]
    assert _spoken("See i.e. that. Yes!") == ["See i.e. that.", "Yes!"]
    assert _spoken("Hi. There.") == ["Hi.", "There."]
    assert _spoken("Wait! Now?") == ["Wait!", "Now?"]


def test_sentences_say_a_code_block_once():
    spoken = _spoken("See this.\n```\nprint(1)\n```\nDone.")
    assert spoken == ["See this.", CODE_NOTE, "Done."]
    twice = _spoken("A.\n```\nx\n```\nB.\n```\ny\n```\nC.")
    assert twice.count(CODE_NOTE) == 1
    assert "x" not in twice and "y" not in twice
    assert _spoken("```\nonly code\n```") == [CODE_NOTE]


def test_sentences_arrive_in_pieces():
    buf = SentenceBuffer()
    assert buf.feed("It is 3.") == []
    assert buf.feed("5 degrees. Next.") == ["It is 3.5 degrees."]
    assert buf.flush() == ["Next."]
    buf = SentenceBuffer()
    assert buf.feed("Ask Mr") == []
    assert buf.feed(". Smith is here. Yes.") == ["Ask Mr. Smith is here."]
    assert buf.flush() == ["Yes."]
    buf = SentenceBuffer()
    assert buf.feed("Look. ``") == ["Look."]
    assert buf.feed("`\ncode\n``` After.") == [CODE_NOTE]
    assert buf.flush() == ["After."]


# ------------------------------------------------------------ fakes


class FakeSTT:
    """The realtime speech socket, as far as the hub uses it."""

    def __init__(self):
        self.mode = "ok"  # ok | busy | empty
        self.strict = False  # one stream at a time, like the real service
        self.open = 0  # streams open right now
        self.partial = "what time"
        self.final = "What time is it?"
        self.packets = []
        self.starts = []
        app = FastAPI()
        self.app = app

        @app.websocket("/v1/audio/transcriptions/realtime")
        async def realtime(ws: WebSocket):
            await ws.accept()
            if self.mode == "busy" or (self.strict and self.open):
                await ws.send_json({"type": "error", "error": "busy"})
                await ws.close()
                return
            self.open += 1
            try:
                await self._serve(ws)
            finally:
                self.open -= 1

    async def _serve(self, ws):
        try:
            start = await ws.receive_json()
        except Exception:  # noqa: BLE001
            return
        self.starts.append(start)
        sent_partial = False
        while True:
            try:
                msg = await ws.receive()
            except Exception:  # noqa: BLE001
                return
            if msg["type"] == "websocket.disconnect":
                return
            if msg.get("bytes") is not None:
                self.packets.append(bytes(msg["bytes"]))
                if not sent_partial:
                    sent_partial = True
                    await ws.send_json({"type": "partial", "text": self.partial})
                    await ws.send_json({"type": "partial", "text": self.partial + " is"})
            elif msg.get("text"):
                ctrl = json.loads(msg["text"])
                if ctrl.get("type") != "stop":
                    await ws.send_json({"type": "error", "error": "bad control"})
                    return
                text = "" if self.mode == "empty" else self.final
                await ws.send_json({"type": "final", "text": text})
                await ws.close()
                return


class FakeTTS:
    def __init__(self):
        self.down = False
        self.calls = []
        self.formats = []
        self.block_from = None
        self.gate = asyncio.Event()
        app = FastAPI()
        self.app = app

        @app.post("/v1/audio/speech")
        async def speech(request: Request):
            body = await request.json()
            self.calls.append(body.get("input"))
            self.formats.append(body.get("response_format"))
            n = len(self.calls)
            if self.down:
                return JSONResponse({"error": "down"}, status_code=503)
            if self.block_from and n >= self.block_from:
                await self.gate.wait()
            return Response(content=b"OggS" + bytes([n]), media_type="audio/ogg")

    def release(self):
        self.gate.set()


import pytest  # noqa: E402


@pytest.fixture
async def voice(dsn):
    stt, tts = FakeSTT(), FakeTTS()
    stt_port, tts_port = free_port(), free_port()
    servers = [await serve(stt.app, stt_port), await serve(tts.app, tts_port)]
    try:
        async with _stack(dsn, {
            "CASSINI_STT_URL": f"http://127.0.0.1:{stt_port}",
            "CASSINI_TTS_URL": f"http://127.0.0.1:{tts_port}",
        }) as s:
            s.stt, s.tts = stt, tts
            s.flint.think = []
            s.flint.chunk_delay = 0
            s.flint.answer = ["Hello. ", "From Flint."]
            yield s
            tts.release()
    finally:
        tts.release()
        for server, task in reversed(servers):
            server.should_exit = True
            await task


async def messages(dsn):
    con = await asyncpg.connect(dsn)
    try:
        return await con.fetchval("select count(*) from messages")
    finally:
        await con.close()


async def gather(ws, pred, timeout=8):
    seen = []
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        try:
            seen.append(await recv(ws, max(0.05, deadline - time.monotonic())))
        except (TimeoutError, asyncio.TimeoutError):
            break
        if pred(seen):
            return seen
    raise AssertionError(seen)


def says(seen):
    return [e for e in seen if e["type"] == "voice.say"]


def says_ok(seen):
    audio = says(seen)
    assert audio, seen
    assert [e["seq"] for e in audio] == list(range(len(audio)))
    assert audio[-1]["last"] is True
    assert all(e["last"] is False for e in audio[:-1])
    assert audio[0]["message_id"]
    return audio


async def stream(ws, packets=(b"\x01\x02", b"\x03\x04"), mode="flint", client_id=None):
    cid = client_id or str(uuid.uuid4())
    await ws.send(json.dumps({"type": "voice.start", "client_id": cid, "mode": mode}))
    for packet in packets:
        await ws.send(packet)
    await ws.send(json.dumps({"type": "voice.stop", "client_id": cid}))
    return cid


def _done(seen):
    audio = says(seen)
    return any(e["type"] == "chat.ack" for e in seen) and bool(audio) and audio[-1]["last"] is True


# ------------------------------------------------------------ turns


async def test_a_streamed_turn_is_spoken_back(voice):
    from websockets.asyncio.client import connect
    async with connect(voice.url) as ws:
        assert (await recv(ws))["type"] == "ready"
        await ws.send(json.dumps({"type": "auth.pin", "pin": voice.pin}))
        assert (await recv(ws))["type"] == "auth.ok"
        cid = await stream(ws)
        seen = await gather(ws, _done)
    types = [e["type"] for e in seen]
    assert "voice.partial" in types
    partials = [e["text"] for e in seen if e["type"] == "voice.partial"]
    assert partials[0] == "what time" and partials[-1] != partials[0]
    final = next(e for e in seen if e["type"] == "voice.final")
    assert final["client_id"] == cid and final["text"] == "What time is it?"
    ack = next(e for e in seen if e["type"] == "chat.ack")
    assert ack["client_id"] == cid and ack["route"] == "flint"
    audio = says_ok(seen)
    reply = next(e for e in seen if e["type"] == "chat.reply")
    assert audio[0]["message_id"] == reply["message_id"]
    assert voice.tts.formats == ["opus"] * len(voice.tts.calls)
    assert voice.tts.calls == ["Hello.", "From Flint."]
    assert voice.stt.starts[0] == {"type": "start", "sample_rate": 16000, "format": "opus"}
    assert voice.stt.packets == [b"\x01\x02", b"\x03\x04"]


async def test_a_clip_turn_replays_the_packets(voice):
    from websockets.asyncio.client import connect
    packets = [b"\x11\x22", b"\x33"]
    async with connect(voice.url) as ws:
        assert (await recv(ws))["type"] == "ready"
        await ws.send(json.dumps({"type": "auth.pin", "pin": voice.pin}))
        assert (await recv(ws))["type"] == "auth.ok"
        cid = str(uuid.uuid4())
        await ws.send(json.dumps({
            "type": "voice.clip", "client_id": cid, "mode": "flint",
            "packets": [base64.b64encode(p).decode() for p in packets],
        }))
        seen = await gather(ws, _done)
    assert next(e for e in seen if e["type"] == "voice.final")["text"] == "What time is it?"
    assert any(e["type"] == "chat.ack" for e in seen)
    says_ok(seen)
    assert voice.stt.packets == packets


async def test_a_dropped_stream_then_a_clip(voice):
    """The stream dies midway; the same packets come back as voice.clip."""
    from websockets.asyncio.client import connect
    packets = [b"\xaa", b"\xbb", b"\xcc"]
    async with connect(voice.url) as ws:
        assert (await recv(ws))["type"] == "ready"
        await ws.send(json.dumps({"type": "auth.pin", "pin": voice.pin}))
        assert (await recv(ws))["type"] == "auth.ok"
        cid = str(uuid.uuid4())
        await ws.send(json.dumps({"type": "voice.start", "client_id": cid, "mode": "flint"}))
        await ws.send(packets[0])
        await gather(ws, lambda seen: any(e["type"] == "voice.partial" for e in seen))
    await asyncio.sleep(0.3)
    voice.stt.packets.clear()
    async with connect(voice.url) as ws:
        assert (await recv(ws))["type"] == "ready"
        await ws.send(json.dumps({"type": "auth.pin", "pin": voice.pin}))
        assert (await recv(ws))["type"] == "auth.ok"
        await ws.send(json.dumps({
            "type": "voice.clip", "client_id": cid, "mode": "flint",
            "packets": [base64.b64encode(p).decode() for p in packets],
        }))
        seen = await gather(ws, _done)
    assert next(e for e in seen if e["type"] == "voice.final")["client_id"] == cid
    says_ok(seen)
    assert voice.stt.packets == packets


async def test_busy_speech_to_text_sends_nothing_to_chat(voice):
    from websockets.asyncio.client import connect
    voice.stt.mode = "busy"
    async with connect(voice.url) as ws:
        assert (await recv(ws))["type"] == "ready"
        await ws.send(json.dumps({"type": "auth.pin", "pin": voice.pin}))
        assert (await recv(ws))["type"] == "auth.ok"
        await ws.send(json.dumps({"type": "voice.start", "client_id": "c-busy", "mode": "flint"}))
        seen = await gather(ws, lambda s: any(e["type"] == "voice.error" for e in s))
    err = next(e for e in seen if e["type"] == "voice.error")
    assert err["reason"] == "busy" and err["client_id"] == "c-busy" and err["text"]
    assert not any(e["type"] in ("chat.ack", "chat.message", "voice.final") for e in seen)
    assert await messages(voice.dsn) == 0


async def test_an_empty_final_is_not_a_chat_message(voice):
    from websockets.asyncio.client import connect
    voice.stt.mode = "empty"
    async with connect(voice.url) as ws:
        assert (await recv(ws))["type"] == "ready"
        await ws.send(json.dumps({"type": "auth.pin", "pin": voice.pin}))
        assert (await recv(ws))["type"] == "auth.ok"
        await stream(ws)
        seen = await gather(ws, lambda s: any(e["type"] == "voice.error" for e in s))
    err = next(e for e in seen if e["type"] == "voice.error")
    assert err["reason"] == "empty" and err["text"]
    assert not any(e["type"] in ("chat.ack", "voice.final") for e in seen)
    assert await messages(voice.dsn) == 0


async def test_tts_down_still_delivers_the_reply(voice):
    from websockets.asyncio.client import connect
    voice.tts.down = True
    async with connect(voice.url) as ws:
        assert (await recv(ws))["type"] == "ready"
        await ws.send(json.dumps({"type": "auth.pin", "pin": voice.pin}))
        assert (await recv(ws))["type"] == "auth.ok"
        await stream(ws)
        seen = await gather(ws, lambda s: any(e["type"] == "chat.reply" for e in s))
        # One error, not one per sentence. Give a late second error a moment to show up.
        await asyncio.sleep(0.3)
        try:
            while True:
                seen.append(await recv(ws, timeout=0.2))
        except (TimeoutError, asyncio.TimeoutError):
            pass
    errors = [e for e in seen if e["type"] == "voice.error"]
    assert len(errors) == 1 and errors[0]["reason"] == "tts_down" and errors[0]["text"]
    assert not says(seen)
    assert any(e["type"] == "chat.reply" for e in seen)


async def test_hush_stops_further_audio(voice):
    from websockets.asyncio.client import connect
    voice.flint.answer = ["One. Two. Three."]
    voice.tts.block_from = 2
    async with connect(voice.url) as ws:
        assert (await recv(ws))["type"] == "ready"
        await ws.send(json.dumps({"type": "auth.pin", "pin": voice.pin}))
        assert (await recv(ws))["type"] == "auth.ok"
        await stream(ws)
        seen = await gather(ws, lambda s: len(says(s)) >= 1)
        await ws.send(json.dumps({"type": "voice.hush"}))
        voice.tts.release()
        if not any(e["type"] == "chat.reply" for e in seen):
            seen += await gather(ws, lambda s: any(e["type"] == "chat.reply" for e in s))
        await asyncio.sleep(0.3)
        try:
            while True:
                seen.append(await recv(ws, timeout=0.2))
        except (TimeoutError, asyncio.TimeoutError):
            pass
    assert len(says(seen)) == 1
    assert any(e["type"] == "chat.reply" for e in seen)


async def test_voice_say_goes_only_to_the_last_device(voice):
    from websockets.asyncio.client import connect

    async def sign(ws):
        assert (await recv(ws))["type"] == "ready"
        await ws.send(json.dumps({"type": "auth.pin", "pin": voice.pin}))
        assert (await recv(ws))["type"] == "auth.ok"

    async with connect(voice.url) as a, connect(voice.url) as b:
        await sign(a)
        await sign(b)
        await stream(a, client_id="device-a")
        seen_a = await gather(a, _done)
        assert says(seen_a)

        async def drain(ws, bag, stop):
            while not stop.is_set():
                try:
                    bag.append(await recv(ws, timeout=0.2))
                except (TimeoutError, asyncio.TimeoutError):
                    pass

        leftover = []
        stop = asyncio.Event()
        draining = asyncio.create_task(drain(a, leftover, stop))
        await stream(b, client_id="device-b")
        seen_b = await gather(b, _done)
        stop.set()
        await draining
    assert says(seen_b)
    assert not says(leftover)


async def test_a_phone_reply_is_spoken_in_sentences(voice):
    from websockets.asyncio.client import connect
    async with connect(voice.url) as ws:
        assert (await recv(ws))["type"] == "ready"
        await ws.send(json.dumps({"type": "auth.pin", "pin": voice.pin}))
        assert (await recv(ws))["type"] == "auth.ok"
        await stream(ws, mode="fast")
        seen = await gather(ws, lambda s: any(e["type"] == "chat.ack" for e in s))
        ack = next(e for e in seen if e["type"] == "chat.ack")
        assert ack["route"] == "phone"
        await ws.send(json.dumps({
            "type": "phone.reply", "reply_to": ack["message_id"], "model": "fast",
            "text": "Hi there. It is 3.5 degrees. Ask Mr. Smith.",
        }))
        seen += await gather(ws, lambda s: bool(says(s)) and says(s)[-1]["last"] is True)
    assert voice.tts.calls == ["Hi there.", "It is 3.5 degrees.", "Ask Mr. Smith."]
    says_ok(seen)


async def test_a_code_block_is_not_read_aloud(voice):
    from websockets.asyncio.client import connect
    voice.flint.answer = ["See this.\n```\nprint(1)\n```\nDone."]
    async with connect(voice.url) as ws:
        assert (await recv(ws))["type"] == "ready"
        await ws.send(json.dumps({"type": "auth.pin", "pin": voice.pin}))
        assert (await recv(ws))["type"] == "auth.ok"
        await stream(ws)
        await gather(ws, _done)
    assert voice.tts.calls == ["See this.", CODE_NOTE, "Done."]
    assert all("print" not in call for call in voice.tts.calls)


# ------------------------------------------- the speech stream is never left held


async def _stt_closed(voice, timeout=3.0):
    """True once the fake speech service has no stream open."""
    deadline = time.monotonic() + timeout
    while voice.stt.open and time.monotonic() < deadline:
        await asyncio.sleep(0.02)
    return voice.stt.open == 0


async def _sign_in(voice, ws):
    assert (await recv(ws))["type"] == "ready"
    await ws.send(json.dumps({"type": "auth.pin", "pin": voice.pin}))
    assert (await recv(ws))["type"] == "auth.ok"


async def _fresh_stream_works(voice, ws):
    cid = await stream(ws)
    seen = await gather(ws, lambda s: any(
        e["type"] == "voice.final" and e["client_id"] == cid for e in s) and _done(s))
    assert not [e for e in seen if e["type"] == "voice.error" and e.get("client_id") == cid]
    says_ok(seen)


async def test_start_spam_cannot_hold_the_speech_stream(voice):
    """Taps that open a stream and never send a stop used to leave it open for good:
    the next start replaced the turn without closing the old stream, and the real
    service takes one stream at a time."""
    from websockets.asyncio.client import connect
    voice.stt.strict = True
    async with connect(voice.url) as ws:
        await _sign_in(voice, ws)
        for i in range(8):
            await ws.send(json.dumps({"type": "voice.start", "client_id": f"spam-{i}", "mode": "flint"}))
            await asyncio.sleep(0.05)
        await _fresh_stream_works(voice, ws)
    assert await _stt_closed(voice)


async def test_start_stop_spam_cannot_hold_the_speech_stream(voice):
    from websockets.asyncio.client import connect
    voice.stt.strict = True
    voice.stt.mode = "empty"  # the flaps hear nothing, so they send no chat
    async with connect(voice.url) as ws:
        await _sign_in(voice, ws)
        for i in range(6):
            await stream(ws, packets=(), client_id=f"flap-{i}")
            await asyncio.sleep(0.03)
        await asyncio.sleep(0.3)
        voice.stt.mode = "ok"
        await _fresh_stream_works(voice, ws)
    assert await _stt_closed(voice)


async def test_a_disconnect_frees_the_speech_stream(voice):
    from websockets.asyncio.client import connect
    voice.stt.strict = True
    async with connect(voice.url) as ws:
        await _sign_in(voice, ws)
        for i in range(3):
            await ws.send(json.dumps({"type": "voice.start", "client_id": f"drop-{i}", "mode": "flint"}))
            await asyncio.sleep(0.05)
        await ws.send(b"\x01\x02")
        await gather(ws, lambda seen: any(e["type"] == "voice.partial" for e in seen))
    assert await _stt_closed(voice)
    async with connect(voice.url) as ws:
        await _sign_in(voice, ws)
        await _fresh_stream_works(voice, ws)


async def test_a_stream_that_gets_no_audio_is_given_up(voice, monkeypatch):
    """A safety net: even with no new tap and no disconnect, a stream that hears
    nothing is closed, so one dead turn can't block speech for everyone."""
    from websockets.asyncio.client import connect
    from hub import voice as voice_module
    monkeypatch.setattr(voice_module, "AUDIO_IDLE", 0.4)
    voice.stt.strict = True
    async with connect(voice.url) as ws:
        await _sign_in(voice, ws)
        await ws.send(json.dumps({"type": "voice.start", "client_id": "quiet", "mode": "flint"}))
        seen = await gather(ws, lambda s: any(e["type"] == "voice.error" for e in s))
        err = next(e for e in seen if e["type"] == "voice.error")
        assert err["client_id"] == "quiet" and err["reason"] == "empty"
        assert await _stt_closed(voice)
        await _fresh_stream_works(voice, ws)


async def test_a_turn_the_phone_transcribed_is_answered_and_spoken(voice):
    """voice.text: no audio, no desktop speech-to-text, but the reply is still spoken here."""
    from websockets.asyncio.client import connect
    async with connect(voice.url) as ws:
        assert (await recv(ws))["type"] == "ready"
        await ws.send(json.dumps({"type": "auth.pin", "pin": voice.pin}))
        assert (await recv(ws))["type"] == "auth.ok"
        await ws.send(json.dumps({"type": "voice.text", "client_id": "t-1", "mode": "flint", "text": "  what time is it  "}))
        seen = await gather(ws, _done)
        ack = next(e for e in seen if e["type"] == "chat.ack")
        assert ack["client_id"] == "t-1"
        assert says(seen) and says(seen)[-1]["last"] is True
        # The same turn again (a resend): same ack, marked duplicate, nothing answered twice.
        await ws.send(json.dumps({"type": "voice.text", "client_id": "t-1", "text": "what time is it"}))
        again = await gather(ws, lambda s: any(e["type"] == "chat.ack" for e in s))
        assert next(e for e in again if e["type"] == "chat.ack")["duplicate"] is True
        # An empty turn is refused.
        await ws.send(json.dumps({"type": "voice.text", "client_id": "t-2", "text": "   "}))
        bad = await gather(ws, lambda s: any(e["type"] == "error" for e in s))
        assert any(e["type"] == "error" for e in bad)
    assert voice.stt.starts == [] and voice.stt.packets == []  # the desktop speech-to-text was never used
    last = voice.flint.requests[-1]["messages"][-1]["content"]
    assert last.startswith("[Current time:")
    assert last.endswith("\nwhat time is it")
