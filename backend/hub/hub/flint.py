"""The models on Minty: one line of work at a time, with stages the hub observes.

Plan items 10 and 17. Since Dec 15 2026 the models run under PolyStrata on
Minty (port 8090), which holds one model at a time and loads the one a
request names (switch_on_request); each chat mode names its model
(CASSINI_MODE_MODELS, Riley's mapping). A plain llama-server still works: the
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

Because the line is single, one job that never finishes holds every chat
behind it (Dec 18 2026: a stream from Minty went quiet without closing, the
hub waited out a 600 s read timeout, and two later messages sat at "Queued,
you're next" for about ten minutes). So each job is bounded: the stream may
be silent for at most stall_timeout seconds, a chat may run at most
job_timeout seconds in all, and a tool may run at most tool_timeout seconds.
Past any of those the job fails with a message saying which, and the next
job starts.

Warm-up (Riley's pick Dec 15 2026, "Warm on app open"): when the app signs
in, the hub asks for Auto's model as background work, so the ~15 s load
happens while he types. It is only asked for when nothing is loaded, so it
never pushes out a model someone else is using (the night agent's Qwen4),
and at most once a minute. A chat that waits behind a warm-up sees
"loading", not "queued", because loading is what it is waiting for.
"""

import asyncio
import itertools
import json
import logging
import time

import httpx

log = logging.getLogger("jarvis.flint")

CHAT, BACKGROUND = 0, 1
MAX_TOOL_ROUNDS = 5


class FlintError(Exception):
    """Flint could not answer; the text is said to Riley as is."""


class Flint:
    def __init__(self, base_url, api_key=None, *, start_timeout=30.0, poll=0.25, client=None,
                 warm_gap=60.0, stall_timeout=120.0, job_timeout=600.0, tool_timeout=90.0):
        self.base = base_url.rstrip("/")
        self.headers = {"Authorization": f"Bearer {api_key}"} if api_key else {}
        self.start_timeout = start_timeout
        # Longest the model's stream may say nothing (including the wait for its first byte, which
        # covers a model load); longest a chat may run in all (None: no limit); longest one tool runs.
        self.stall_timeout = stall_timeout
        self.job_timeout = job_timeout
        self.tool_timeout = tool_timeout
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
        self.warm_gap = warm_gap
        self._last_warm = None  # time.monotonic() of the last warm-up asked for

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

    async def ask(self, messages, emit, priority=CHAT, model=None, tools=None, run_tool=None):
        """Queues a chat; emit(stage, **fields) is called for every stage
        and every piece of text. model: the model to ask (a PolyStrata
        name); None asks the server's first model. Returns the answer."""
        fut = asyncio.get_running_loop().create_future()
        job = {"messages": messages, "emit": emit, "future": fut, "priority": priority,
               "model": model, "tools": tools, "run_tool": run_tool}
        self._queue.append((priority, next(self._seq), job))
        self._queue.sort(key=lambda j: j[:2])
        await self._announce_queue()
        self._wake.set()
        self.start()
        return await fut

    async def _announce_queue(self):
        if self._busy is None:
            return
        warming = self._busy.get("warm", False)
        for pos, (_, _, job) in enumerate(self._queue, start=1):
            if warming and pos == 1:
                # Only a warm-up is ahead: the wait is the model loading.
                await job["emit"]("loading")
            else:
                await job["emit"]("queued", position=pos)

    async def warm(self, model):
        """Asks Minty to load model ahead of a chat. Returns why it did or
        didn't: "warming", or the reason it was skipped."""
        if not self.base or not model:
            return "not_configured"
        now = time.monotonic()
        if self._last_warm is not None and now - self._last_warm < self.warm_gap:
            return "too_soon"
        if self._busy is not None or self._queue:
            return "busy"
        st = await self._status()
        if st is None:
            return "no_status"  # not PolyStrata (or not reachable): don't guess
        if st.get("loaded"):
            # Already this model, or another one someone may be using.
            return "loaded" if st.get("model") == model else "other_model"
        self._last_warm = now

        async def quiet(stage, **fields):
            pass

        fut = asyncio.get_running_loop().create_future()
        # Nobody waits on a warm-up; a failure shows up in the next chat.
        fut.add_done_callback(lambda f: f.cancelled() or f.exception())
        job = {"messages": None, "emit": quiet, "future": fut, "priority": BACKGROUND,
               "model": model, "warm": True}
        self._queue.append((BACKGROUND, next(self._seq), job))
        self._queue.sort(key=lambda j: j[:2])
        self._wake.set()
        self.start()
        return "warming"

    async def _run(self):
        while True:
            while not self._queue:
                self._wake.clear()
                await self._wake.wait()
            _, _, job = self._queue.pop(0)
            self._busy = job
            started = time.monotonic()
            await self._announce_queue()
            try:
                if job.get("warm"):
                    text = await self._load(job["model"])
                else:
                    answer = self._answer(
                        job["messages"], job["emit"], job.get("model"),
                        job.get("tools"), job.get("run_tool"),
                    )
                    # Background work (the night run, the plan refine) has its own limits.
                    limit = self.job_timeout if job["priority"] == CHAT else None
                    text = await asyncio.wait_for(answer, limit)
                job["future"].set_result(text)
            except asyncio.TimeoutError:
                log.warning("flint chat stopped after %.0f s (limit %s s)", time.monotonic() - started, self.job_timeout)
                if not job["future"].done():
                    job["future"].set_exception(FlintError(
                        f"Flint took longer than {self.job_timeout:g} s to answer, so I stopped it. "
                        "Try again, or another mode."))
            except httpx.ReadTimeout:
                log.warning("flint stream silent for %s s; job stopped after %.0f s",
                            self.stall_timeout, time.monotonic() - started)
                if not job["future"].done():
                    job["future"].set_exception(FlintError(
                        f"Flint went quiet: nothing came from Minty for {self.stall_timeout:g} s, so I "
                        "stopped waiting. Try again, or another mode."))
            except Exception as e:  # noqa: BLE001 - every failure goes back to the asker
                log.warning("flint job failed after %.0f s: %r", time.monotonic() - started, e)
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

    async def _load(self, model):
        """The warm-up itself: one token from model, which makes PolyStrata
        load it. PolyStrata has no load-only call that the hub knows of."""
        await self._set_state("loading")
        body = {"model": model, "messages": [{"role": "user", "content": "hi"}],
                "max_tokens": 1, "stream": False}
        r = await self.http.post(f"{self.base}/v1/chat/completions", json=body,
                                 headers=self.headers)
        if r.status_code != 200:
            raise FlintError(f"Warming {model} answered HTTP {r.status_code}")
        await self._set_state("ready")
        return ""

    async def _stream_round(self, model, messages, emit, *, tools=None, emit_deltas=True,
                            emit_ready=True):
        body = {"model": model, "messages": messages, "stream": True}
        if tools:
            body["tools"] = tools
        phase = None
        parts = []
        calls = {}
        # The read timeout is the longest the stream may say nothing, starting with the wait for
        # the first byte (the client's own 600 s is for the other, long calls).
        quiet = httpx.Timeout(5.0, read=self.stall_timeout)
        async with self.http.stream(
            "POST", f"{self.base}/v1/chat/completions", json=body, headers=self.headers, timeout=quiet
        ) as r:
            if r.status_code != 200:
                detail = (await r.aread()).decode(errors="replace")[:300]
                raise FlintError(f"Flint answered HTTP {r.status_code}: {detail}")
            if emit_ready:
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
                    if delta.get("reasoning_content") and phase != "thinking":
                        phase = "thinking"
                        await emit("thinking")
                    for tc in delta.get("tool_calls") or ():
                        idx = tc.get("index", 0)
                        entry = calls.setdefault(
                            idx,
                            {"id": "", "type": "function", "function": {"name": "", "arguments": ""}},
                        )
                        if tc.get("id"):
                            entry["id"] = tc["id"]
                        if tc.get("type"):
                            entry["type"] = tc["type"]
                        fn = tc.get("function") or {}
                        if fn.get("name"):
                            entry["function"]["name"] += fn["name"]
                        if fn.get("arguments"):
                            entry["function"]["arguments"] += fn["arguments"]
                    text = delta.get("content")
                    if text:
                        parts.append(text)
                        if emit_deltas:
                            if phase != "writing":
                                phase = "writing"
                                await emit("writing")
                            await emit("delta", text=text)
        tool_calls = []
        for idx in sorted(calls):
            tc = calls[idx]
            if not tc["id"]:
                tc["id"] = f"call_{idx}"
            tool_calls.append(tc)
        return "".join(parts), parts, tool_calls

    async def _answer(self, messages, emit, model=None, tools=None, run_tool=None):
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

        conversation = list(messages)
        has_tools = bool(tools and run_tool)
        rounds = MAX_TOOL_ROUNDS if has_tools else 0
        try:
            for round_idx in range(rounds + 1):
                allow_tools = has_tools and round_idx < MAX_TOOL_ROUNDS
                raw_content, parts, tool_calls = await self._stream_round(
                    model, conversation, emit,
                    tools=tools if allow_tools else None,
                    emit_deltas=not allow_tools,
                    emit_ready=(round_idx == 0),
                )
                # Flint returns a content string alongside tool_calls, so any
                # reply with tool_calls is handled as a tool call first.
                if tool_calls:
                    if not allow_tools:
                        raise FlintError(
                            f"{model} on Minty kept calling tools after {MAX_TOOL_ROUNDS} rounds."
                        )
                    conversation.append({
                        "role": "assistant",
                        "content": raw_content or "",
                        "tool_calls": tool_calls,
                    })
                    for tc in tool_calls:
                        fn = tc["function"]
                        try:
                            args = json.loads(fn["arguments"] or "{}")
                            if not isinstance(args, dict):
                                raise ValueError("arguments must be a JSON object")
                        except ValueError as e:
                            result = json.dumps({"error": f"invalid arguments: {e}"})
                        else:
                            try:
                                result = await asyncio.wait_for(run_tool(fn["name"], args), self.tool_timeout)
                            except asyncio.TimeoutError:
                                log.warning("flint tool %s timed out after %s s", fn["name"], self.tool_timeout)
                                result = json.dumps({"error": f"tool {fn['name']} took longer than "
                                                              f"{self.tool_timeout:g} s and was stopped"})
                        conversation.append({
                            "role": "tool",
                            "tool_call_id": tc["id"],
                            "content": result,
                        })
                    continue

                text = raw_content.strip()
                if not text:
                    raise FlintError(
                        f"{model} on Minty gave an empty answer. Try again, or another mode."
                    )
                if allow_tools:
                    await emit("writing")
                    for part in parts:
                        await emit("delta", text=part)
                return text
        finally:
            if self.state == "busy":
                await self._set_state("ready")
