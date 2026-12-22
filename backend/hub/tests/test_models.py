"""Typed chat through PolyStrata on Minty (Dec 15 2026): each chat mode names
its model (CASSINI_MODE_MODELS, Riley's picks: Auto and Fast Qwen3.6, Smart
Qwen4, Flint Flint). PolyStrata holds one model at a time, so a mode whose
model is not the loaded one shows a real Loading stage."""

import pytest

from hub.app import parse_mode_models
from test_hub import recv, send, signed_in, stages, until


async def chat(ws, text, mode):
    await send(ws, text, mode=mode)
    ack = await recv(ws)
    assert ack["type"] == "chat.ack", ack
    events = await until(ws, lambda e: e["type"] in ("chat.reply", "chat.error"))
    return ack, events


async def test_each_mode_asks_its_own_model(poly_stack):
    async with signed_in(poly_stack) as ws:
        for mode, model in (("auto", "qwen3.6-test"), ("fast", "qwen3.6-test"),
                            ("smart", "qwen4-test"), ("flint", "flint-test")):
            ack, events = await chat(ws, f"hello in {mode}", mode)
            assert (ack["route"], ack["route_by"], ack["model"]) == ("flint", "riley", model)
            reply = events[-1]
            assert reply["type"] == "chat.reply" and reply["model"] == model, reply
            assert poly_stack.flint.requests[-1]["model"] == model
    # Auto no longer asks the router: the mode map answers it.
    assert poly_stack.router_calls == []


async def test_loading_shows_only_when_the_model_must_switch(poly_stack):
    async with signed_in(poly_stack) as ws:
        # Nothing loaded yet: Loading.
        ack, events = await chat(ws, "first", "auto")
        assert "loading" in stages(events, ack["message_id"])
        # Same model again: no Loading.
        ack, events = await chat(ws, "second", "fast")
        assert "loading" not in stages(events, ack["message_id"])
        # Smart is Qwen4: a real switch, so Loading again.
        ack, events = await chat(ws, "third", "smart")
        assert stages(events, ack["message_id"])[:3] == ["starting", "server_up", "loading"]
        assert all(e.get("model") == "qwen4-test" for e in events if e["type"] == "flint.stage")


async def test_an_empty_answer_is_an_error(poly_stack):
    poly_stack.flint.think, poly_stack.flint.answer = [], []
    async with signed_in(poly_stack) as ws:
        _, events = await chat(ws, "say nothing", "auto")
    assert events[-1]["type"] == "chat.error"
    assert "empty answer" in events[-1]["text"]


async def test_a_mode_left_out_keeps_its_old_way(stack):
    # The plain stack has no mode map: Fast still goes to the phone.
    async with signed_in(stack) as ws:
        await send(ws, "quick one", mode="fast")
        ack = await recv(ws)
    assert (ack["route"], ack["model"]) == ("phone", "fast")


def test_parse_mode_models():
    assert parse_mode_models("") == {}
    assert parse_mode_models("auto=a, smart=b;flint=c") == {"auto": "a", "smart": "b", "flint": "c"}
    for bad in ("auto", "turbo=x", "auto="):
        with pytest.raises(ValueError):
            parse_mode_models(bad)


async def test_the_terminal_chat_script_talks_to_the_hub(poly_stack):
    """chat.py's own WebSocket client (standard library only) against the hub."""
    import asyncio
    import sys
    import uuid
    from pathlib import Path

    sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
    from chat import WebSocket

    def talk():
        ws = WebSocket(poly_stack.url, timeout=10)

        def rx():  # flint.state can come at any time, as in test_hub.recv
            while (ev := ws.recv())["type"] == "flint.state":
                pass
            return ev

        try:
            assert rx()["type"] == "ready"
            ws.send({"type": "auth.pin", "pin": poly_stack.pin})
            assert rx()["type"] == "auth.ok"
            ws.send({"type": "chat.send", "client_id": str(uuid.uuid4()), "text": "hi", "mode": "smart"})
            seen = []
            while True:
                ev = rx()
                seen.append(ev)
                if ev["type"] in ("chat.reply", "chat.error"):
                    return seen
        finally:
            ws.close()

    seen = await asyncio.to_thread(talk)
    assert seen[-1]["type"] == "chat.reply" and seen[-1]["model"] == "qwen4-test"
    assert "writing" in [e.get("stage") for e in seen if e["type"] == "flint.stage"]
