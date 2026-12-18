"""The search_history tool and 5-round tool loop (step 4)."""

import json
from datetime import datetime, timezone

from test_hub import recv, send, signed_in, stages, until


async def test_flint_calls_search_history_once_then_answers(poly_stack):
    store = poly_stack.hub.store
    chat_id, _ = await store.ensure_chat(mode="flint")
    old_mid = await store.add_message(chat_id, "riley", "We picked Titanium for the accent color.")
    t_old = datetime(2026, 12, 3, 18, 0, tzinfo=timezone.utc)
    await store.pool.execute("UPDATE messages SET created_at = $2 WHERE id = $1", old_mid, t_old)

    poly_stack.flint.turns = [
        {
            "think": ["Let me look that up."],
            # Flint returns a content string alongside tool_calls; must still run the tool.
            "answer": ["Let me search our history first."],
            "tool_calls": [
                {
                    "id": "call_search_1",
                    "type": "function",
                    "function": {
                        "name": "search_history",
                        "arguments": json.dumps({"query": "Titanium", "kind": "messages"}),
                    },
                }
            ],
        },
        {
            "think": ["Found it."],
            "answer": ["You picked Titanium on Dec 3."],
        },
    ]

    poly_stack.hub.s.warm_on_sign_in = False
    async with signed_in(poly_stack) as ws:
        await send(ws, "What accent color did we pick for Titanium?", mode="flint", chat_id=str(chat_id))
        ack = await recv(ws)
        assert ack["type"] == "chat.ack"
        events = await until(ws, lambda e: e["type"] == "chat.reply")

    chat_reqs = [r for r in poly_stack.flint.requests if r.get("max_tokens") != 1]
    assert len(chat_reqs) == 2
    first_req, second_req = chat_reqs
    assert [t["function"]["name"] for t in first_req["tools"]] == ["search_history"]

    tool_msg = second_req["messages"][-1]
    assert tool_msg["role"] == "tool" and tool_msg["tool_call_id"] == "call_search_1"
    hits = json.loads(tool_msg["content"])
    assert len(hits) == 1
    assert hits[0]["kind"] == "messages"
    assert hits[0]["date"] == t_old.astimezone().date().isoformat()
    assert "Titanium" in hits[0]["text"]

    # Non-empty pre-tool content must not leak into deltas or the final reply.
    deltas = "".join(e["text"] for e in events if e["type"] == "chat.delta")
    assert deltas == "You picked Titanium on Dec 3."
    assert stages(events, ack["message_id"]) == [
        "starting", "server_up", "loading", "ready", "thinking", "searching", "thinking", "writing"
    ]
    reply = events[-1]
    assert reply["text"] == "You picked Titanium on Dec 3."
    assert reply["dates"] == [t_old.astimezone().date().isoformat()]


async def test_reply_carries_all_hit_dates_and_omits_when_empty(poly_stack):
    store = poly_stack.hub.store
    chat_id, _ = await store.ensure_chat(mode="flint")
    days = [
        datetime(2026, 12, 8, 18, 0, tzinfo=timezone.utc),
        datetime(2026, 12, 3, 18, 0, tzinfo=timezone.utc),
    ]
    for day in days:
        mid = await store.add_message(chat_id, "riley", f"aurora note from {day.day}")
        await store.pool.execute("UPDATE messages SET created_at = $2 WHERE id = $1", mid, day)

    poly_stack.flint.turns = [
        {
            "think": [],
            "answer": [],
            "tool_calls": [{
                "id": "call_multi",
                "type": "function",
                "function": {"name": "search_history", "arguments": json.dumps({"query": "aurora"})},
            }],
        },
        {"think": [], "answer": ["Found both aurora notes."]},
    ]
    poly_stack.hub.s.warm_on_sign_in = False
    async with signed_in(poly_stack) as ws:
        await send(ws, "check aurora", mode="flint", chat_id=str(chat_id))
        ack = await recv(ws)
        events = await until(ws, lambda e: e["type"] == "chat.reply")
    assert "searching" in stages(events, ack["message_id"])
    assert events[-1]["dates"] == sorted(d.astimezone().date().isoformat() for d in days)

    # No hits found -> no dates key on chat.reply.
    poly_stack.flint.turns = [
        {
            "think": [],
            "answer": [],
            "tool_calls": [{
                "id": "call_empty",
                "type": "function",
                "function": {"name": "search_history", "arguments": json.dumps({"query": "unmatchedword"})},
            }],
        },
        {"think": [], "answer": ["Nothing matched."]},
    ]
    poly_stack.hub.s.warm_on_sign_in = False
    async with signed_in(poly_stack) as ws:
        await send(ws, "check unmatched", mode="flint", chat_id=str(chat_id))
        await recv(ws)
        events = await until(ws, lambda e: e["type"] == "chat.reply")
    assert "dates" not in events[-1]


async def test_tool_loop_caps_at_5_rounds(poly_stack):
    tool_turn = {
        "think": [],
        "answer": ["Searching again."],
        "tool_calls": [
            {
                "id": "call_loop",
                "type": "function",
                "function": {"name": "search_history", "arguments": json.dumps({"query": "nothing"})},
            }
        ],
    }
    # 5 tool-call rounds, then a 6th request without tools that answers in text.
    poly_stack.flint.turns = [dict(tool_turn) for _ in range(5)] + [
        {"think": [], "answer": ["I searched 5 times and found nothing."]}
    ]

    poly_stack.hub.s.warm_on_sign_in = False
    async with signed_in(poly_stack) as ws:
        await send(ws, "find anything", mode="flint")
        await recv(ws)
        events = await until(ws, lambda e: e["type"] == "chat.reply")

    chat_reqs = [r for r in poly_stack.flint.requests if r.get("max_tokens") != 1]
    assert len(chat_reqs) == 6
    assert "tools" in chat_reqs[4]
    assert "tools" not in chat_reqs[5]
    assert events[-1]["text"] == "I searched 5 times and found nothing."

    # If the server keeps returning tool_calls even on the 6th call, stop with an error.
    poly_stack.flint.turns = [dict(tool_turn) for _ in range(6)]
    poly_stack.hub.s.warm_on_sign_in = False
    async with signed_in(poly_stack) as ws:
        await send(ws, "find again", mode="flint")
        await recv(ws)
        events = await until(ws, lambda e: e["type"] in ("chat.reply", "chat.error"))
    assert events[-1]["type"] == "chat.error"
    assert "5 rounds" in events[-1]["text"]
