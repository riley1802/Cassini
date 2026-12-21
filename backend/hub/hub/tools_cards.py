"""The make_card chat tool (job 9: cards on command), registered in hub/tools.py.

"Make me a card about Rust" saves a request and answers at once. The card is written
right after the reply, by the cards watcher (hub/cards.py): a chat tool runs inside
the chat turn, and Minty runs one model job at a time, so a card written from in
here would wait on the turn itself. Undo cancels a waiting request, or archives a
card that was already written. Nothing is deleted.
"""

import logging

from .tools import Tool, ToolError
from .tools_work import _req_str

logger = logging.getLogger("hub.tools_cards")

MAX_TOPIC = 100
MAX_OPEN_REQUESTS = 5


async def _wait_note(hub):
    """What the reply should tell Riley, from a look at Minty (no model call)."""
    from . import cards

    try:
        block = await cards.minty_block_reason(hub)
    except Exception as e:  # noqa: BLE001 - the note is a courtesy, never a failure
        logger.info("make_card could not check Minty: %s", e)
        block = None
    if block == "game running on Minty":
        return ("A game is running on Minty, so no card will be written yet. Tell Riley you will "
                "make the card when he is done gaming and message him then. Never say it is ready "
                "or done.")
    if block:
        return ("Minty can't write it right now. Tell Riley you will make the card as soon as Minty "
                "is free and message him then. Never say it is ready or done.")
    return ("The card is NOT written yet; it is written right after this reply. Tell Riley you are "
            "making it and that he will get a message when it is ready. Never say it is ready or "
            "done. Keep it to one short line.")


async def _make_card(ctx, args):
    topic = _req_str(args, "topic", MAX_TOPIC)
    from . import cards

    if not cards.topic_words(topic):
        raise ToolError("topic needs at least one real word, like Rust or home servers")
    hub, store = ctx.hub, ctx.store
    if hub is None or store is None:
        raise ToolError("The hub can't take a card request right now")
    open_rows = await store.open_card_requests()
    for row in open_rows:
        if row["topic"].strip().lower() == topic.strip().lower():
            return {
                "ok": True,
                "already_waiting": True,
                "note": "That card is already on its way. Tell Riley so, in one short line.",
            }
    if len(open_rows) >= MAX_OPEN_REQUESTS:
        raise ToolError(f"{MAX_OPEN_REQUESTS} card requests are already waiting; ask again once one is done")
    row = await store.add_card_request(topic.strip(), chat_id=ctx.chat_id, message_id=ctx.message_id)
    summary = f"Card request: {topic.strip()}"
    change = await ctx.record_change(
        "make_card",
        "card.request",
        summary,
        target_id=str(row["id"]),
        before=None,
        after={"topic": row["topic"]},
    )
    return {
        "ok": True,
        "change_id": str(change["id"]),
        "request_id": str(row["id"]),
        "summary": summary,
        "note": await _wait_note(hub),
    }


async def undo_card_request(hub, store, row, actor="riley"):
    """Cancel the request if it hasn't produced a card; archive the card if it has."""
    from . import db

    request_id = row["target_id"]
    if not request_id:
        raise ToolError("Nothing left to undo; missing request id.")
    req = await store.get_card_request(request_id)
    if req is None:
        raise ToolError("That card request is gone.")
    if req["status"] in ("waiting", "making"):
        ended = await store.finish_card_request(request_id, "cancelled", note="undone")
        if ended is not None:
            return
        req = await store.get_card_request(request_id)  # it finished while we looked
    if req["status"] == "done" and req["card_id"] is not None:
        archived = await store.archive_card(req["card_id"])
        if archived is not None and hasattr(hub, "broadcast"):
            await hub.broadcast({"type": "cards.changed", "card": db.card_json(archived)})
        return
    raise ToolError("That card request already ended, so there is nothing to undo.")


MAKE_CARD = Tool(
    name="make_card",
    description=(
        "Make a card about a topic for Riley's Cards tab, from his news feeds first and a web "
        "search if the feeds have nothing. Use it when he asks for a card about something, like "
        "\"make me a card about Rust\". The card is written right after your reply and shows in "
        "the Cards tab; he is told when it's ready. Shows Undo."
    ),
    parameters={
        "type": "object",
        "properties": {
            "topic": {"type": "string", "description": "What the card is about, e.g. Rust or home servers."},
        },
        "required": ["topic"],
    },
    mutates=True,
    fn=_make_card,
)
