"""The models on Minty: one line of work at a time, with stages the hub observes.

Plan items 10 and 17. Since Dec 15 2026 the models run under PolyStrata on
Minty (port 8090), which holds one model at a time and loads the one a
request names (switch_on_request); each chat mode names its model
(JARVIS_MODE_MODELS, Riley's mapping). A plain llama-server still works: the
hub falls back to /props when there is no /v1/status. The hub never starts or
stops a model; it only asks. Every stage below is lit by something the hub
actually saw, never by a timer or a guess:

  queued     another job is using Flint; position 1 is "you're next"
  starting   the hub is asking Minty for Flint
  server_up  the server answered GET /health (503 or 200)
  loading    the model asked for is not the one loaded (PolyStrata's
             /v1/status), or llama-server said it is asleep or loading
  ready      the first piece of the answer arrived
  thinking   Flint is reasoning (its reasoning text is not passed on)
  writing    Flint is writing the answer

GET /health, GET /v1/status and GET /props don't load a model or reset an
idle timer, so polling them is free. An empty answer is an error: PolyStrata
can end a failed request with HTTP 200 and no text.

Jobs are served one at a time, chats before background work; a background
job that is already running finishes first. No max_tokens is sent: Flint's
thinking alone ran from 215 to over 1,000 tokens on one short question.
"""

import asyncio
import itertools
import json
import time

import httpx

CHAT, BACKGROUND = 0, 1


class FlintError(Exception):
    """Flint could not answer; the text is said to Riley as is."""


class Flint:
    def __init__(self, base_url, api_key=None, *, start_timeout=30.0, poll=0.25, client=None):
        self.base = base_url.rstrip("/")
        self.headers = {"Authorization": f"Bearer {api_key}"} if api_key else {}
        self.start_timeout = start_timeout
        self.poll = poll
        self.http = client or httpx.AsyncClient(timeout=httpx.Timeout(5.0, read=600.0), trust_env=False)
        self.state = "unknown"
        self.model = None
        self._queue = []  # [(priority, seq, job)]
        self._seq = itertools.count()
        self._wake = asyncio.Event()
        self._busy = None  # the running job
        self._worker = None
        self._listeners = []

    # ------------------------------------------------------------ state

    def on_state(self, fn):
        self._listeners.append(fn)

    async def _set_state(self, state):
        if state != self.state:
            self.state = state
            for fn in self._listeners:
                await fn(state)

    async def _status(self):
        """PolyStrata's /v1/status as a dict, or None (llama-server has none)."""
        try:
            r = await self.http.get(f"{self.base}/v1/status", headers=self.headers, timeout=2.0)
            if r.status_code == 200:
                st = r.json()
                if isinstance(st, dict) and "loaded" in st:
                    return st
        except (httpx.HTTPError, ValueError):
            pass
        return None

    async def probe(self):
        """The model server's state, without loading anything."""
        if not self.base:
            return "not_configured"
        try:
            r = await self.http.get(f"{self.base}/health", timeout=2.0)
        except httpx.HTTPError:
            return "unreachable"
        if r.status_code == 503:
            return "loading"
        if r.status_code != 200:
            return "unreachable"
        st = await self._status()
        if st is not None:
            if not st.get("loaded"):
                return "asleep"
            return "busy" if self._busy else "ready"
        try:
            p = await self.http.get(f"{self.base}/props", headers=self.headers, timeout=2.0)
            if p.status_code == 200 and p.json().get("is_sleeping"):
                return "asleep"
        except (httpx.HTTPError, ValueError):
            pass
        return "busy" if self._busy else "ready"

    async def watch(self, every=5.0):
        """Keeps .state current for the "connected, ready" message."""
        while True:
            await self._set_state(await self.probe())
            await asyncio.sleep(every)

    # ------------------------------------------------------------ queue

    def start(self):
        if self._worker is None:
            self._worker = asyncio.create_task(self._run())

    async def ask(self, messages, emit, priority=CHAT, model=None):
        """Queues a chat; emit(stage, **fields) is called for every stage
        and every piece of text. model: the model to ask (a PolyStrata
        name); None asks the server's first model. Returns the answer."""
        fut = asyncio.get_running_loop().create_future()
        job = {"messages": messages, "emit": emit, "future": fut, "priority": priority, "model": model}
        self._queue.append((priority, next(self._seq), job))
        self._queue.sort(key=lambda j: j[:2])
        await self._announce_queue()
        self._wake.set()
        self.start()
        return await fut

    async def _announce_queue(self):
        if self._busy is None:
            return
        for pos, (_, _, job) in enumerate(self._queue, start=1):
            await job["emit"]("queued", position=pos)

    async def _run(self):
        while True:
            while not self._queue:
                self._wake.clear()
                await self._wake.wait()
            _, _, job = self._queue.pop(0)
            self._busy = job
            await self._announce_queue()
            try:
                text = await self._answer(job["messages"], job["emit"], job.get("model"))
                job["future"].set_result(text)
            except Exception as e:  # noqa: BLE001 - every failure goes back to the asker
                if not job["future"].done():
                    job["future"].set_exception(e if isinstance(e, FlintError) else FlintError(f"Flint failed: {e}"))
            finally:
                self._busy = None

    # ------------------------------------------------------------ one answer

    async def _wait_for_server(self, emit):
        if not self.base:
            raise FlintError("Flint's address on Minty isn't set in the hub yet.")
        await emit("starting")
        deadline = time.monotonic() + self.start_timeout
        while True:
            try:
                r = await self.http.get(f"{self.base}/health", timeout=2.0)
                if r.status_code in (200, 503):
                    await emit("server_up")
                    return r.status_code
            except httpx.HTTPError:
                pass
            if time.monotonic() >= deadline:
                await self._set_state("unreachable")
                raise FlintError(
                    f"Flint's server on Minty didn't answer within {self.start_timeout:.0f} s. "
                    "Minty may be off, asleep or off the tailnet."
                )
            await asyncio.sleep(self.poll)

    async def _model_id(self):
        if self.model is None:
            r = await self.http.get(f"{self.base}/v1/models", headers=self.headers, timeout=5.0)
            r.raise_for_status()
            self.model = r.json()["data"][0]["id"]
        return self.model

    async def _answer(self, messages, emit, model=None):
        health = await self._wait_for_server(emit)
        model = model or await self._model_id()
        asleep = health == 503
        st = None if asleep else await self._status()
        if st is not None:
            # PolyStrata: it loads the named model if another one (or none) is in.
            asleep = not st.get("loaded") or st.get("model") != model
        elif not asleep:
            try:
                p = await self.http.get(f"{self.base}/props", headers=self.headers, timeout=2.0)
                asleep = p.status_code == 200 and bool(p.json().get("is_sleeping"))
            except (httpx.HTTPError, ValueError):
                pass
        if asleep:
            await emit("loading")
            await self._set_state("loading")

        body = {"model": model, "messages": messages, "stream": True}
        phase = None
        answer = []
        async with self.http.stream(
            "POST", f"{self.base}/v1/chat/completions", json=body, headers=self.headers
        ) as r:
            if r.status_code != 200:
                detail = (await r.aread()).decode(errors="replace")[:300]
                raise FlintError(f"Flint answered HTTP {r.status_code}: {detail}")
            await emit("ready")
            await self._set_state("busy")
            async for line in r.aiter_lines():
                if not line.startswith("data:"):
                    continue
                data = line[5:].strip()
                if data == "[DONE]":
                    break
                try:
                    chunk = json.loads(data)
                except ValueError:
                    continue
                if "error" in chunk:
                    raise FlintError(f"Flint stopped with an error: {chunk['error']}")
                for choice in chunk.get("choices", []):
                    delta = choice.get("delta") or {}
                    if delta.get("reasoning_content") and phase is None:
                        phase = "thinking"
                        await emit("thinking")
                    text = delta.get("content")
                    if text:
                        if phase != "writing":
                            phase = "writing"
                            await emit("writing")
                        answer.append(text)
                        await emit("delta", text=text)
        await self._set_state("ready")
        text = "".join(answer).strip()
        if not text:
            raise FlintError(f"{model} on Minty gave an empty answer. Try again, or another mode.")
        return text
