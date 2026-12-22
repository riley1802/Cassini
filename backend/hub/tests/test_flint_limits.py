"""One job must not hold the whole chat line (Dec 18 2026): a stream from Minty went quiet
without closing, the hub waited 600 s, and later messages sat at "Queued, you're next".
Now a silent stream, a too-long chat and a slow tool are each cut off, and the next job runs."""

import asyncio

from conftest import MODE_MODELS, _stack
from test_hub import recv, send, signed_in, stages, until

SHORT = {
    "CASSINI_MODE_MODELS": MODE_MODELS,
    "CASSINI_FLINT_STALL_SECONDS": "0.5",
    "CASSINI_FLINT_JOB_SECONDS": "1.0",
    "CASSINI_FLINT_TOOL_SECONDS": "0.3",
}


async def test_a_silent_stream_fails_and_the_next_message_is_answered(dsn):
    async with _stack(dsn, SHORT, polystrata=True) as s:
        s.hub.s.warm_on_sign_in = False
        s.flint.stall_after = 2  # two thinking pieces, then nothing, and the connection stays open
        async with signed_in(s) as ws:
            await send(ws, "first", mode="fast")
            a1 = await recv(ws)
            await send(ws, "second", mode="fast")
            a2 = (await until(ws, lambda e: e["type"] == "chat.ack"))[-1]
            assert a1["type"] == a2["type"] == "chat.ack"
            events = await until(ws, lambda e: e["type"] == "chat.error")
            err = events[-1]
            assert err["message_id"] == a1["message_id"]
            assert "went quiet" in err["text"] and "0.5 s" in err["text"]
            # The second message was waiting behind it ("queued"), and is answered once the first fails.
            assert "queued" in stages(events, a2["message_id"])
            s.flint.stall_after = None
            events = await until(ws, lambda e: e["type"] == "chat.reply")
            assert events[-1]["type"] == "chat.reply"


async def test_a_chat_that_runs_too_long_is_stopped(dsn):
    async with _stack(dsn, {**SHORT, "CASSINI_FLINT_STALL_SECONDS": "5"}, polystrata=True) as s:
        s.hub.s.warm_on_sign_in = False
        s.flint.think = ["t"] * 100
        s.flint.chunk_delay = 0.05  # about 5 s of steady pieces: never silent, but too long
        async with signed_in(s) as ws:
            await send(ws, "ramble", mode="fast")
            await recv(ws)
            events = await until(ws, lambda e: e["type"] in ("chat.reply", "chat.error"))
    assert events[-1]["type"] == "chat.error"
    assert "took longer than 1 s" in events[-1]["text"]


async def test_a_slow_tool_is_cut_off_and_the_chat_goes_on(poly_stack):
    flint = poly_stack.hub.flint
    flint.tool_timeout = 0.3
    poly_stack.flint.turns = [
        {"think": [], "answer": [], "tool_calls": [{"id": "c1", "function": {"name": "slow", "arguments": "{}"}}]},
        {"think": [], "answer": ["done"]},
    ]

    async def slow(name, args):
        await asyncio.sleep(5)

    async def emit(stage, **fields):
        pass

    text = await flint.ask(
        [{"role": "user", "content": "hi"}], emit, model="flint-test",
        tools=[{"type": "function", "function": {"name": "slow"}}], run_tool=slow,
    )
    assert text == "done"
    tool_message = poly_stack.flint.requests[-1]["messages"][-1]
    assert tool_message["role"] == "tool" and "took longer than 0.3 s" in tool_message["content"]
