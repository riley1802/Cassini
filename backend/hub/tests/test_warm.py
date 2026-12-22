"""Warm on app open (Riley's pick, Dec 15 2026): signing in asks Minty to
load Auto's model, so the ~15 s load happens while he types. Never when
another model is loaded (it may be the night agent's), at most once a
minute, and a chat that waits behind it sees Loading, not Queued."""

import asyncio

from conftest import MODE_MODELS, _stack
from test_hub import signed_in, stages
from test_models import chat


async def wait_for(check, seconds=3.0):
    end = asyncio.get_running_loop().time() + seconds
    while not check():
        assert asyncio.get_running_loop().time() < end, "timed out"
        await asyncio.sleep(0.02)


def warm_requests(flint):
    return [r for r in flint.requests if r.get("max_tokens") == 1]


async def test_signing_in_loads_autos_model(poly_stack):
    async with signed_in(poly_stack):
        await wait_for(lambda: poly_stack.flint.loaded == "qwen3.6-test")
    (warm,) = warm_requests(poly_stack.flint)
    assert warm["model"] == "qwen3.6-test" and warm["stream"] is False


async def test_a_chat_after_the_warm_up_skips_loading(poly_stack):
    async with signed_in(poly_stack) as ws:
        await wait_for(lambda: poly_stack.flint.loaded == "qwen3.6-test")
        await asyncio.sleep(0.1)  # the warm-up job has finished
        ack, events = await chat(ws, "hi", "auto")
    assert "loading" not in stages(events, ack["message_id"])


async def test_a_chat_behind_the_warm_up_shows_loading_not_queued(poly_stack):
    poly_stack.flint.load_seconds = 1.0
    async with signed_in(poly_stack) as ws:
        await wait_for(lambda: poly_stack.flint.requests)  # the warm-up is under way
        ack, events = await chat(ws, "quick", "auto")
    seen = stages(events, ack["message_id"])
    assert "loading" in seen and "queued" not in seen
    assert events[-1]["type"] == "chat.reply"


async def test_another_loaded_model_is_left_alone(poly_stack):
    poly_stack.flint.loaded = "qwen4-test"  # say, the night agent's
    async with signed_in(poly_stack):
        await asyncio.sleep(0.5)
    assert poly_stack.flint.requests == []
    assert poly_stack.flint.loaded == "qwen4-test"


async def test_at_most_one_warm_up_a_minute(poly_stack):
    async with signed_in(poly_stack):
        await wait_for(lambda: poly_stack.flint.loaded == "qwen3.6-test")
    poly_stack.flint.loaded = None  # PolyStrata's idle timer unloaded it
    async with signed_in(poly_stack):
        await asyncio.sleep(0.5)
    assert len(warm_requests(poly_stack.flint)) == 1


async def test_it_can_be_turned_off(dsn):
    env = {"CASSINI_MODE_MODELS": MODE_MODELS, "CASSINI_WARM_ON_SIGN_IN": "0"}
    async with _stack(dsn, env, polystrata=True) as s:
        async with signed_in(s):
            await asyncio.sleep(0.5)
        assert s.flint.requests == []


async def test_no_warm_up_without_a_mode_map(stack):
    async with signed_in(stack):
        await asyncio.sleep(0.5)
    assert stack.flint.requests == []
