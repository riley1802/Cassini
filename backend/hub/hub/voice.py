"""Tap to talk: the phone's Opus stream, speech-to-text, and spoken replies.

PROTOCOL.md, section Voice. One signed-in session has one voice device: the
connection that sent the latest voice.start (or voice.clip, which replaces a
dropped stream). A newer start from another device moves it. voice.say goes
only there. Everyone still gets the text.

Speech-to-text is the desktop's realtime socket (CASSINI_STT_URL). The voice
is CASSINI_TTS_URL. Neither package beyond the hub's shell.nix is required.
"""

import asyncio
import base64
import json
import logging

import httpx
from websockets.asyncio.client import connect

from . import db

log = logging.getLogger("hub.voice")

FINAL_WAIT = 10.0  # seconds to wait for speech-to-text's final after stop
AUDIO_IDLE = 20.0  # seconds with no packet before an open stream is given up; the phone sends one every 20 ms
MAX_PACKETS = 30_000
MAX_PACKET = 64 * 1024
MAX_AUDIO = 8 * 1024 * 1024
CODE_NOTE = "I put the code on screen."
# A period after one of these, then a space, is not the end of a sentence.
_ABBREV = {"mr", "dr", "e.g", "i.e"}

_TEXT = {
    "busy": "Speech-to-text is busy with another stream. Try again in a moment.",
    "stt_down": "Speech-to-text isn't answering.",
    "empty": "I didn't hear anything.",
    "tts_down": "The voice isn't answering, so this reply is text only.",
}


def stt_ws_url(http_url):
    """http://127.0.0.1:8089 -> ws://127.0.0.1:8089/v1/audio/transcriptions/realtime"""
    base = http_url.rstrip("/")
    if base.startswith("https://"):
        base = "wss://" + base[len("https://"):]
    elif base.startswith("http://"):
        base = "ws://" + base[len("http://"):]
    return base + "/v1/audio/transcriptions/realtime"


def _abbrev(text, dot):
    j = dot
    while j > 0 and (text[j - 1].isalpha() or text[j - 1] == "."):
        j -= 1
    return text[j:dot].lower() in _ABBREV


def sentence_end(text, flush):
    """Index of a . ! ? that ends a sentence, or None.

    It has to be followed by a space, or be the last character when [flush]
    is true (the reply is finished). A decimal (3.5) is not followed by a
    space, so it stays. Mr. Dr. e.g. i.e. are not ends either.
    """
    n = len(text)
    i = 0
    while i < n:
        c = text[i]
        if c in ".!?":
            at_end = i == n - 1
            nxt = None if at_end else text[i + 1]
            boundary = (nxt is not None and nxt.isspace()) or (flush and at_end)
            if boundary and not (c == "." and _abbrev(text, i)):
                return i
        i += 1
    return None


class SentenceBuffer:
    """Sentences from a reply as it arrives. Code fences are not spoken."""

    def __init__(self):
        self.buf = ""
        self.in_code = False
        self.said_code = False

    def feed(self, text):
        if text:
            self.buf += text
        return self._pull(False)

    def flush(self):
        return self._pull(True)

    def _pull(self, flush):
        out = []
        while True:
            if self.in_code:
                end = self.buf.find("```")
                if end < 0:
                    if flush:
                        self.buf = ""
                        self.in_code = False
                        self._note(out)
                    break
                self.buf = self.buf[end + 3:]
                self.in_code = False
                self._note(out)
                continue
            fence = self.buf.find("```")
            region = self.buf if fence < 0 else self.buf[:fence]
            cut = sentence_end(region, flush and fence < 0)
            if cut is not None:
                sentence = region[:cut + 1].strip()
                rest = region[cut + 1:].lstrip()
                self.buf = rest if fence < 0 else rest + self.buf[fence:]
                if sentence:
                    out.append(sentence)
                continue
            if fence >= 0:
                prose = region.strip()
                self.buf = self.buf[fence + 3:]
                self.in_code = True
                if prose:
                    out.append(prose)
                self._note(out)
                continue
            if flush:
                tail = self.buf.strip()
                self.buf = ""
                if tail:
                    out.append(tail)
            break
        return out

    def _note(self, out):
        if not self.said_code:
            out.append(CODE_NOTE)
            self.said_code = True


class TTSDown(Exception):
    pass


class _STTFailed(Exception):
    """Speech-to-text sent an error before a final."""


class _Turn:
    def __init__(self, conn, client_id, chat_id, mode, channel=None):
        self.conn = conn
        self.client_id = client_id
        self.chat_id = chat_id
        self.mode = mode
        self.channel = channel
        self.audio = asyncio.Queue()
        self.final_fut = asyncio.get_running_loop().create_future()
        self.failed = asyncio.Event()
        self.problem = None
        self.done = False
        self.stopping = False  # stop or clip already handed over; don't cancel on disconnect
        self.task = None


class _Speech:
    """One reply, spoken one sentence at a time, in order."""

    def __init__(self, voice, reply_id, client_id):
        self.voice = voice
        self.reply_id = str(reply_id)
        self.client_id = client_id
        self.buf = SentenceBuffer()
        self.queue = asyncio.Queue()
        self.hushed = False
        self.failed = False
        self.seq = 0
        self.task = asyncio.create_task(self._run())

    def push(self, text):
        if self.hushed:
            return
        for sentence in self.buf.feed(text):
            self.queue.put_nowait(sentence)

    def close(self):
        """No more text. Queued sentences are still spoken."""
        if not self.hushed:
            for sentence in self.buf.flush():
                self.queue.put_nowait(sentence)
        self.queue.put_nowait(None)

    def hush(self):
        """Drop what hasn't been sent. A sentence already at the voice service is not sent."""
        self.hushed = True
        while True:
            try:
                self.queue.get_nowait()
            except asyncio.QueueEmpty:
                break
        self.queue.put_nowait(None)

    async def _run(self):
        held = None
        try:
            while True:
                item = await self.queue.get()
                if self.hushed:
                    if item is None:
                        return
                    continue
                if item is None:
                    if held is not None:
                        await self._speak(held, last=True)
                    return
                if held is not None:
                    await self._speak(held, last=False)
                    if self.hushed:
                        held = None
                        continue
                held = item
        finally:
            self.voice.speeches.discard(self)

    async def _speak(self, text, last):
        if self.hushed or self.failed or not text:
            return
        try:
            audio = await self.voice.synthesize(text)
        except TTSDown:
            self.failed = True
            self.hushed = True
            await self.voice._error(self.voice.device, "tts_down", self.client_id)
            return
        if self.hushed:
            return
        await self.voice.send_say(self.reply_id, self.seq, audio, last)
        self.seq += 1


class Voice:
    def __init__(self, hub):
        self.hub = hub
        self.turns = {}  # conn -> its latest _Turn
        # Every turn whose task is still running, including one a newer start replaced
        # in self.turns. Each holds a stream open on speech-to-text, which takes one at
        # a time, so none may be forgotten while it runs.
        self.live = set()
        self.speeches = set()
        # Per signed-in session (the resume token): the connection that last
        # took the mic. latest is the token that tapped most recently, so a
        # second device moves who hears voice.say.
        self.by_token = {}
        self.latest = None
        self.armed = {}  # Riley's message id -> client_id, for replies we speak

    @property
    def device(self):
        conn = self.by_token.get(self.latest)
        return conn if conn is not None else None

    def claim(self, conn):
        token = conn.token
        if not token:
            return
        self.by_token[token] = conn
        self.latest = token

    def drop_conn(self, conn):
        token = conn.token
        if token and self.by_token.get(token) is conn:
            self.by_token.pop(token, None)
            if self.latest == token:
                self.latest = None
        for turn in list(self.live):
            if turn.conn is conn and not turn.stopping and turn.task and not turn.task.done():
                turn.task.cancel()

    def drop_token(self, token):
        if token and self.by_token.get(token) is not None and self.latest == token:
            self.by_token.pop(token, None)
            self.latest = None
        elif token:
            self.by_token.pop(token, None)

    def arm(self, message_id, client_id):
        self.armed[str(message_id)] = client_id

    def pop_armed(self, message_id):
        return self.armed.pop(str(message_id), None)

    async def shutdown(self):
        for turn in list(self.live):
            if turn.task and not turn.task.done():
                turn.task.cancel()
        for speech in list(self.speeches):
            speech.hush()

    # --------------------------------------------------------- app messages

    async def start(self, conn, msg):
        client_id, chat_id, mode, channel = _turn_fields(msg)
        if await self._replay_duplicate(conn, client_id, mode, channel):
            return
        self.claim(conn)
        await self._cancel_others(conn)
        await self._supersede(conn)
        turn = _Turn(conn, client_id, chat_id, mode, channel)
        self._begin(turn, packets=None)

    async def stop(self, conn, msg):
        client_id = _client(msg)
        turn = self.turns.get(conn)
        if turn is None or turn.client_id != client_id or turn.done:
            await self._error(conn, "stt_down", client_id,
                              "That turn is already over.")
            return
        turn.stopping = True
        await turn.audio.put(None)

    async def clip(self, conn, msg):
        client_id, chat_id, mode, channel = _turn_fields(msg)
        packets = _packets(msg.get("packets"))
        if await self._replay_duplicate(conn, client_id, mode, channel):
            return
        self.claim(conn)
        await self._cancel_others(conn)
        await self._supersede(conn)
        turn = _Turn(conn, client_id, chat_id, mode, channel)
        turn.stopping = True
        self._begin(turn, packets=packets)

    async def text(self, conn, msg):
        """A turn the phone already turned into words (speech-to-text on the phone). It claims the
        voice device like a streamed turn and is answered the same way: the text reply as usual,
        and the reply spoken on this device, sentence by sentence."""
        client_id, chat_id, mode, channel = _turn_fields(msg)
        text = msg.get("text")
        if not isinstance(text, str) or not text.strip():
            _bad("text is empty")
        if await self._replay_duplicate(conn, client_id, mode, channel):
            return
        self.claim(conn)
        await self._supersede(conn)
        body = {"type": "chat.send", "client_id": client_id, "text": text.strip()}
        if chat_id:
            body["chat_id"] = chat_id
        if mode:
            body["mode"] = mode
        if channel:
            body["channel"] = channel
        from .app import BadRequest
        try:
            await self.hub.chat_send(conn.ws, body, from_voice=True)
        except BadRequest as e:
            await self._send(conn, {"type": "error", "for": "voice.text", "client_id": client_id,
                                    "text": str(e)})

    async def hush(self, _conn):
        """Stop speaking the reply. The text keeps going."""
        for speech in list(self.speeches):
            speech.hush()

    async def on_audio(self, conn, data):
        turn = self.turns.get(conn)
        if turn is None or turn.done or turn.stopping:
            return
        await turn.audio.put(data)

    # --------------------------------------------------------- one turn

    def _begin(self, turn, packets):
        self.turns[turn.conn] = turn
        self.live.add(turn)
        turn.task = asyncio.create_task(self._run(turn, packets=packets))

    async def _cancel_turn(self, turn):
        """Stop a turn and wait until its speech-to-text stream is closed."""
        if turn.task and not turn.task.done():
            turn.task.cancel()
            try:
                await turn.task
            except (asyncio.CancelledError, Exception):  # noqa: BLE001
                pass
        self.live.discard(turn)
        if self.turns.get(turn.conn) is turn:
            self.turns.pop(turn.conn, None)

    async def _cancel_others(self, keep):
        for turn in list(self.live):
            if turn.conn is not keep:
                await self._cancel_turn(turn)

    async def _supersede(self, conn):
        """A new tap replaces this connection's turn that never got its stop: close its
        stream first, so the new turn can open one. A turn that was stopped is finishing
        its own words (FINAL_WAIT at most), so it is left to finish."""
        for turn in list(self.live):
            if turn.conn is conn and not turn.stopping:
                await self._cancel_turn(turn)

    async def _replay_duplicate(self, conn, client_id, mode, channel=None):
        old = await self.hub.store.find_client_message(client_id)
        if not old:
            return False
        row = await self.hub.store.get_message(old["id"])
        text = row["text"] if row else ""
        await self._send(conn, {"type": "voice.final", "client_id": client_id, "text": text})
        from .app import BadRequest
        try:
            await self.hub.chat_send(conn.ws, {
                "type": "chat.send", "client_id": client_id, "text": text,
                "chat_id": str(old["chat_id"]),
                **({"mode": mode} if mode else {}),
                **({"channel": channel} if channel else {}),
            }, from_voice=False)
        except BadRequest as e:
            await self._send(conn, {"type": "error", "for": "voice.clip", "client_id": client_id,
                                    "text": str(e)})
        return True

    async def _run(self, turn, packets):
        try:
            await self._transcribe(turn, packets)
        except asyncio.CancelledError:
            raise
        except Exception:  # noqa: BLE001 - the phone hears a reason, not a hang
            log.exception("voice turn failed")
            await self._fail(turn, "stt_down")
        finally:
            self.live.discard(turn)
            if self.turns.get(turn.conn) is turn:
                self.turns.pop(turn.conn, None)

    async def _transcribe(self, turn, packets):
        url = stt_ws_url(self.hub.s.stt_url)
        try:
            ws_cm = connect(url, open_timeout=5, close_timeout=1, max_size=2 ** 20)
            stt = await ws_cm.__aenter__()
        except Exception:  # noqa: BLE001
            await self._fail(turn, "stt_down")
            return
        reader = asyncio.create_task(self._read_stt(turn, stt))
        try:
            try:
                await stt.send(json.dumps({"type": "start", "sample_rate": 16000, "format": "opus"}))
            except Exception:  # noqa: BLE001
                await self._wait_problem(turn, 1.0)
                await self._fail(turn, turn.problem or "stt_down")
                return
            if packets is None:
                while True:
                    item = await self._next_audio(turn)
                    if item == "fail":
                        await self._fail(turn, turn.problem or "stt_down")
                        return
                    if item == "idle":
                        await self._fail(turn, "empty")
                        return
                    if item is None:
                        break
                    try:
                        await stt.send(item)
                    except Exception:  # noqa: BLE001
                        await self._wait_problem(turn, 1.0)
                        await self._fail(turn, turn.problem or "stt_down")
                        return
            else:
                for packet in packets:
                    if turn.failed.is_set():
                        await self._fail(turn, turn.problem or "stt_down")
                        return
                    try:
                        await stt.send(packet)
                    except Exception:  # noqa: BLE001
                        await self._wait_problem(turn, 1.0)
                        await self._fail(turn, turn.problem or "stt_down")
                        return
            if turn.failed.is_set() and not turn.final_fut.done():
                await self._fail(turn, turn.problem or "stt_down")
                return
            turn.stopping = True
            try:
                await stt.send(json.dumps({"type": "stop"}))
            except Exception:  # noqa: BLE001
                await self._wait_problem(turn, 1.0)
                await self._fail(turn, turn.problem or "stt_down")
                return
            try:
                text = await self._wait_final(turn)
            except _STTFailed:
                await self._fail(turn, turn.problem or "stt_down")
                return
            except TimeoutError:
                await self._fail(turn, "stt_down")
                return
            await self._accept(turn, text)
        finally:
            reader.cancel()
            try:
                await reader
            except (asyncio.CancelledError, Exception):  # noqa: BLE001
                pass
            try:
                await ws_cm.__aexit__(None, None, None)
            except Exception:  # noqa: BLE001
                pass

    async def _wait_final(self, turn):
        """The final text, or _STTFailed, or TimeoutError after FINAL_WAIT."""

        async def _final():
            return await asyncio.shield(turn.final_fut)

        final_task = asyncio.create_task(_final())
        fail_task = asyncio.create_task(turn.failed.wait())
        try:
            done, _pending = await asyncio.wait(
                {final_task, fail_task}, timeout=FINAL_WAIT, return_when=asyncio.FIRST_COMPLETED,
            )
            if final_task in done and not final_task.cancelled():
                return final_task.result()
            if not done:
                raise TimeoutError
            raise _STTFailed
        finally:
            for task in (final_task, fail_task):
                if not task.done():
                    task.cancel()

    async def _next_audio(self, turn):
        get = asyncio.create_task(turn.audio.get())
        fail = asyncio.create_task(turn.failed.wait())
        done, _pending = await asyncio.wait(
            {get, fail}, timeout=AUDIO_IDLE, return_when=asyncio.FIRST_COMPLETED,
        )
        if get in done:
            fail.cancel()
            return get.result()
        get.cancel()
        fail.cancel()
        return "fail" if fail in done else "idle"

    async def _read_stt(self, turn, stt):
        try:
            async for raw in stt:
                if isinstance(raw, bytes) or turn.done:
                    continue
                try:
                    msg = json.loads(raw)
                except ValueError:
                    continue
                kind = msg.get("type")
                if kind == "partial":
                    await self._send(turn.conn, {
                        "type": "voice.partial", "client_id": turn.client_id,
                        "text": msg.get("text") or "",
                    })
                elif kind == "final":
                    if not turn.final_fut.done():
                        turn.final_fut.set_result(msg.get("text") or "")
                elif kind == "error":
                    err = (msg.get("error") or "")
                    turn.problem = "busy" if err == "busy" else "stt_down"
                    turn.failed.set()
                    return
        except asyncio.CancelledError:
            raise
        except Exception:  # noqa: BLE001
            if not turn.final_fut.done():
                turn.problem = turn.problem or "stt_down"
                turn.failed.set()

    async def _wait_problem(self, turn, seconds):
        if turn.failed.is_set():
            return
        try:
            await asyncio.wait_for(turn.failed.wait(), seconds)
        except TimeoutError:
            pass

    async def _accept(self, turn, text):
        if turn.done:
            return
        turn.done = True
        text = (text or "").strip()
        if not text:
            await self._error(turn.conn, "empty", turn.client_id)
            return
        await self._send(turn.conn, {"type": "voice.final", "client_id": turn.client_id, "text": text})
        body = {"type": "chat.send", "client_id": turn.client_id, "text": text}
        if turn.chat_id:
            body["chat_id"] = turn.chat_id
        if turn.mode:
            body["mode"] = turn.mode
        if turn.channel:
            body["channel"] = turn.channel
        try:
            await self.hub.chat_send(turn.conn.ws, body, from_voice=True)
        except BadRequest as e:
            await self._send(turn.conn, {"type": "error", "for": "voice.final",
                                         "client_id": turn.client_id, "text": str(e)})

    async def _fail(self, turn, reason):
        if turn.done:
            return
        turn.done = True
        if reason not in _TEXT:
            reason = "stt_down"
        await self._error(turn.conn, reason, turn.client_id)

    # --------------------------------------------------------- speaking

    def open_speech(self, reply_id, client_id):
        speech = _Speech(self, reply_id, client_id)
        self.speeches.add(speech)
        return speech

    def speak_whole(self, reply_id, text, client_id):
        """A phone reply arrives in one piece. Still one sentence at a time."""
        speech = self.open_speech(reply_id, client_id)
        speech.push(text)
        speech.close()

    async def synthesize(self, text):
        url = self.hub.s.tts_url.rstrip("/") + "/v1/audio/speech"
        try:
            r = await self.hub.http.post(url, json={"input": text, "response_format": "opus"},
                                        timeout=120.0)
        except httpx.HTTPError as e:
            raise TTSDown from e
        if r.status_code != 200 or not r.content:
            raise TTSDown
        return r.content

    async def send_say(self, reply_id, seq, audio, last):
        conn = self.device
        if conn is None:
            return
        await self._send(conn, {
            "type": "voice.say",
            "message_id": reply_id,
            "seq": seq,
            "audio": base64.b64encode(audio).decode("ascii"),
            "last": bool(last),
        })

    async def _error(self, conn, reason, client_id, text=None):
        if conn is None:
            return
        body = {"type": "voice.error", "text": text or _TEXT[reason], "reason": reason}
        if client_id:
            body["client_id"] = client_id
        await self._send(conn, body)

    async def _send(self, conn, event):
        try:
            await conn.ws.send_json(event)
            return True
        except Exception:  # noqa: BLE001
            self.hub.clients.discard(conn.ws)
            return False


def _bad(text):
    # Imported lazily: app.py imports this module, and BadRequest lives there.
    from .app import BadRequest
    raise BadRequest(text)


def _client(msg):
    client_id = msg.get("client_id")
    if not isinstance(client_id, str) or not client_id or len(client_id) > 100:
        _bad("client_id is missing")
    return client_id


def _turn_fields(msg):
    client_id = _client(msg)
    mode = msg.get("mode")
    if mode is not None and mode not in db.MODES:
        _bad(f"mode must be one of {', '.join(db.MODES)}")
    chat_id = msg.get("chat_id")
    if chat_id is not None and not isinstance(chat_id, str):
        _bad("chat_id is not a chat id")
    channel = msg.get("channel")
    if channel is not None and channel not in db.CHANNELS:
        _bad(f"channel must be one of {', '.join(db.CHANNELS)}")
    return client_id, chat_id, mode, channel


def _packets(value):
    if not isinstance(value, list) or not value:
        _bad("packets is empty")
    if len(value) > MAX_PACKETS:
        _bad("packets is too long")
    out = []
    total = 0
    for item in value:
        if not isinstance(item, str):
            _bad("packets must be base64")
        try:
            raw = base64.b64decode(item, validate=True)
        except Exception:  # noqa: BLE001
            _bad("packets must be base64")
        if not raw or len(raw) > MAX_PACKET:
            _bad("a packet is empty or too large")
        total += len(raw)
        if total > MAX_AUDIO:
            _bad("packets is too long")
        out.append(raw)
    return out
