"""Cards from FreshRSS, written by the prose model (Qwen3.6).

Riley's schedule (Dec 19 2026): one card every hour from 10 AM to midnight,
America/Chicago. Change SCHEDULE to change the day. Midnight (hour 0) belongs
to the day that started at 10 AM.

Cards on command (job 9): "make me a card about Rust" in chat saves a request.
The watcher writes it once Minty is free: his feeds first, web search snippets
if the feeds have nothing on the topic. See process_requests below.
"""

from __future__ import annotations

import asyncio
from datetime import datetime, timedelta, timezone
import json
import logging
import re

from . import db, tools
from .dreaming import check_minty_ready
from .flint import BACKGROUND, FlintError
from .freshrss import FreshRSSError
from .tools import ToolContext

logger = logging.getLogger("hub.cards")

# hour -> slot label, topic, FreshRSS category (None = every category).
# 1 PM "U.S. news" and 4 PM "national news" stay two slots, as Riley named them.
SCHEDULE = {
    10: {"label": "10 AM", "topic": "local news", "category": "Local news"},
    11: {"label": "11 AM", "topic": "gaming", "category": "Gaming"},
    12: {"label": "12 PM", "topic": "global news", "category": "World news"},
    13: {"label": "1 PM", "topic": "U.S. news", "category": "U.S. news"},
    14: {"label": "2 PM", "topic": "self-hosting", "category": "Self-hosting"},
    15: {"label": "3 PM", "topic": "homelab", "category": "Homelab"},
    16: {"label": "4 PM", "topic": "national news", "category": "National news"},
    17: {"label": "5 PM", "topic": "gaming", "category": "Gaming"},
    18: {"label": "6 PM", "topic": "homelab", "category": "Homelab"},
    19: {"label": "7 PM", "topic": "Cassini picks", "category": None},
    20: {"label": "8 PM", "topic": "self-hosting", "category": "Self-hosting"},
    21: {"label": "9 PM", "topic": "homelab", "category": "Homelab"},
    22: {"label": "10 PM", "topic": "Cassini picks", "category": None},
    23: {"label": "11 PM", "topic": "Cassini picks", "category": None},
    0: {"label": "12 AM", "topic": "self-hosting", "category": "Self-hosting"},
}

TOPIC_CATEGORY = {
    "self-hosting": "Self-hosting",
    "gaming": "Gaming",
    "homelab": "Homelab",
    "local news": "Local news",
    "U.S. news": "U.S. news",
    "national news": "National news",
    "global news": "World news",
    "Cassini picks": None,
}

LOOKBACK = timedelta(hours=48)
USED_FOR = timedelta(days=7)
RETRY_AFTER = timedelta(minutes=15)
CANDIDATE_LIMIT = 12
ITEM_CHARS = 800
TITLE_MAX = 70
GAMING_DEEP = "Cassini will write this when you're done gaming"

COMMAND_LABEL = "On request"
WEB_FEED_LABEL = "Web search (snippets only)"
FEED_SCAN_LIMIT = 200
WEB_RESULT_LIMIT = 8
TOPIC_STOPWORDS = frozenset(
    "a an and about for from in is it of on or the to with".split()
)


def slot_for(local_now):
    """(card_day, hour, spec) for this local time, or None outside slot hours."""
    hour = local_now.hour
    spec = SCHEDULE.get(hour)
    if spec is None:
        return None
    day = local_now.date()
    if hour == 0:
        day = day - timedelta(days=1)
    return day, hour, spec


def slot_display(slot_hour, topic):
    spec = SCHEDULE.get(slot_hour) or {}
    label = spec.get("label") or f"{slot_hour}:00"
    topic_label = topic[:1].upper() + topic[1:] if topic else ""
    if topic == "U.S. news":
        topic_label = "U.S. news"
    elif topic == "Cassini picks":
        topic_label = "Cassini picks"
    return f"{label} - {topic_label}"


class CardWatcher:
    def __init__(self, hub):
        self.hub = hub
        self._retry = {}  # (day, hour) -> {"fails": int, "next": datetime}
        self._gave_up = set()

    async def watch(self):
        every = self.hub.s.cards_watch_every
        while True:
            try:
                await self.tick()
            except asyncio.CancelledError:
                raise
            except Exception as e:  # noqa: BLE001
                logger.exception("Cards watcher error: %s", e)
            await asyncio.sleep(every)

    async def tick(self, *, now=None):
        hub = self.hub
        now_utc = now or hub.now()
        if now_utc.tzinfo is None:
            now_utc = now_utc.replace(tzinfo=timezone.utc)
        local_now = now_utc.astimezone(db.HEALTH_TZ)

        due = []
        current = slot_for(local_now)
        if current is not None:
            due.append(current)
        for key, info in list(self._retry.items()):
            if key in self._gave_up:
                continue
            if now_utc >= info["next"] and info["fails"] == 1:
                day, hour = key
                spec = SCHEDULE.get(hour)
                if spec is not None and (day, hour, spec) not in due:
                    due.append((day, hour, spec))

        made = []
        for day, hour, spec in due:
            card = await self._make_slot(day, hour, spec, now_utc, local_now)
            if card is not None:
                made.append(card)
        made.extend(await process_requests(self.hub, now_utc, local_now))
        return made

    async def _make_slot(self, day, hour, spec, now_utc, local_now):
        hub = self.hub
        store = hub.store
        key = (day, hour)
        if key in self._gave_up:
            return None
        existing = await store.get_card_slot(day, hour)
        if existing is not None:
            self._retry.pop(key, None)
            return None

        retry = self._retry.get(key)
        if retry is not None and now_utc < retry["next"]:
            return None
        # Only start a slot during its own hour. A 15-minute retry may land
        # in the next hour; a restart never back-fills a missed hour.
        current = slot_for(local_now)
        in_hour = current is not None and current[0] == day and current[1] == hour
        if not in_hour and retry is None:
            return None

        if not hub.freshrss.configured():
            logger.info("Cards slot %s %s skipped: FreshRSS not set up", day, hour)
            return None

        try:
            card = await write_card(hub, day, hour, spec, now_utc)
        except _Retryable as e:
            return await self._fail_retry(key, str(e), now_utc)
        except FreshRSSError as e:
            msg = str(e)
            if msg == "FreshRSS not set up":
                logger.info("Cards slot %s %s skipped: FreshRSS not set up", day, hour)
                return None
            logger.info("Cards slot %s %s skipped: %s", day, hour, msg)
            return await self._fail_retry(key, msg, now_utc)
        if card is None:
            return None
        self._retry.pop(key, None)
        event = {"type": "cards.new", "card": db.card_json(card)}
        if hasattr(hub, "broadcast"):
            await hub.broadcast(event)
        return card

    async def _fail_retry(self, key, reason, now_utc):
        info = self._retry.get(key)
        if info is None:
            self._retry[key] = {"fails": 1, "next": now_utc + RETRY_AFTER}
            logger.info("Cards slot %s %s skipped: %s; retry once in 15 min", key[0], key[1], reason)
            return None
        self._gave_up.add(key)
        self._retry.pop(key, None)
        logger.info("Cards slot %s %s skipped for the day: %s", key[0], key[1], reason)
        return None


class _Retryable(Exception):
    pass


def cards_model(hub):
    return (
        hub.s.cards_model
        or hub.s.mode_models.get("auto")
        or hub.s.mode_models.get("fast")
    )


async def minty_block_reason(hub):
    """None if a cards model call may proceed; otherwise a skip reason.
    Gaming uses dreaming.check_minty_ready and never loads a model."""
    ok, reason = await check_minty_ready(hub)
    if not ok:
        if reason and ("MX Bikes" in reason or "game" in reason.lower()):
            return "game running on Minty"
        return reason or "Minty is unreachable"
    model = cards_model(hub)
    if not model:
        return "cards model is not set"
    st = await hub.flint._status()
    if st is not None and st.get("loaded") and st.get("model") and st.get("model") != model:
        return "Minty busy"
    return None


def fresh_candidates(items, used, since):
    """The candidate rules for every card: a link, not used in a card in the last
    7 days, and published inside the lookback."""
    out = []
    for item in items:
        url = item.get("url") or ""
        if not url or url in used:
            continue
        if item.get("published") and item["published"] < since:
            continue
        out.append(item)
    return out


async def write_card(hub, day, hour, spec, now_utc):
    store = hub.store
    client = hub.freshrss
    category = spec["category"]
    try:
        categories = await client.list_categories()
    except FreshRSSError:
        raise
    if category is not None and category not in categories:
        logger.info("Cards slot %s %s skipped: category %s is missing", day, hour, category)
        return None

    since = int((now_utc - LOOKBACK).timestamp())
    items = await client.items(category=category, unread_only=True, since=since, limit=CANDIDATE_LIMIT)
    used = await store.card_source_urls_since(now_utc - USED_FOR)
    candidates = fresh_candidates(items, used, since)
    if not candidates:
        logger.info("Cards slot %s %s skipped: no unread items in the last 48 h", day, hour)
        return None

    return await finish_card(hub, day, hour, spec, candidates, now_utc, popup=True)


async def finish_card(hub, day, hour, spec, candidates, now_utc, *, origin="hourly", popup=True):
    """Ask the model to pick and write, then store the card. The one card writer, for
    hourly slots and for cards on command. Raises _Retryable when Minty can't take a
    model call now (a game is running, another model is loaded, the model failed)."""
    store = hub.store
    block = await minty_block_reason(hub)
    if block:
        if block == "game running on Minty":
            logger.info("skipped: game running on Minty")
        raise _Retryable(block)

    parsed = await _ask_card_json(hub, spec, candidates)
    if parsed is None:
        logger.info("Cards slot %s %s skipped: model JSON was bad twice", day, hour)
        return None

    pick = candidates[parsed["pick_index"]]
    source = {
        "title": pick["title"],
        "url": pick["url"],
        "feed": pick["feed"],
        "published": _published_iso(pick.get("published")),
        "id": pick.get("id") or "",
        "text": (pick.get("text") or "")[:ITEM_CHARS],
    }
    row = await store.add_card(
        day=day,
        slot_hour=hour,
        slot_label=spec["label"],
        topic=spec["topic"],
        title=parsed["title"],
        summary=parsed["summary"],
        source_items=[source],
        notable=parsed["notable"],
        score=parsed["score"],
        origin=origin,
    )
    if popup:
        await maybe_popup(hub, row, now_utc)
    try:
        if pick.get("id"):
            await hub.freshrss.mark_read([pick["id"]])
    except FreshRSSError as e:
        logger.info("Cards slot %s %s: marked card stored but FreshRSS mark-read failed: %s", day, hour, e)
    return row


async def _ask_card_json(hub, spec, candidates):
    model = cards_model(hub)
    lines = []
    for i, item in enumerate(candidates):
        snippet = (item.get("text") or "")[:ITEM_CHARS]
        lines.append(
            f"[{i}] title: {item.get('title')}\n"
            f"feed: {item.get('feed')}\n"
            f"link: {item.get('url')}\n"
            f"text: {snippet}"
        )
    prompt = (
        "You write one card for Riley from the feed items below. "
        "Pick the single most interesting item. Reply with strict JSON only, no markdown, "
        "with keys pick_index (integer index from the list), title (at most 70 characters), "
        "summary (2-3 plain sentences, no hype, saying why it matters to someone who "
        f"self-hosts, games, or follows local AI as fits the topic '{spec['topic']}'), "
        "notable (true or false), "
        "score (integer 1 to 10 for how much Riley would want to see this card right away).\n\n"
    )
    if spec.get("asked"):
        prompt += (
            f"Riley asked for a card about '{spec['topic']}'. Pick the item that is most about "
            "that. Say only what the item's title and text say; never add a link to the topic "
            "that they don't state.\n\n"
        )
    prompt += "\n\n".join(lines)
    messages = [
        {"role": "system", "content": "Reply with one JSON object and nothing else."},
        {"role": "user", "content": prompt},
    ]

    async def quiet(_stage, **_fields):
        pass

    last_err = None
    for _attempt in range(2):
        block = await minty_block_reason(hub)
        if block:
            if block == "game running on Minty":
                logger.info("skipped: game running on Minty")
            raise _Retryable(block)
        try:
            text = await hub.flint.ask(messages, quiet, priority=BACKGROUND, model=model)
        except FlintError as e:
            raise _Retryable(str(e)) from None
        parsed = parse_card_json(text, len(candidates))
        if parsed is not None:
            return parsed
        last_err = text
    logger.info("Cards model returned bad JSON twice: %s", (last_err or "")[:200])
    return None


def parse_card_json(text, n_items):
    if not isinstance(text, str) or not text.strip():
        return None
    raw = text.strip()
    fence = re.search(r"```(?:json)?\s*(\{.*?\})\s*```", raw, re.S)
    if fence:
        raw = fence.group(1)
    else:
        start, end = raw.find("{"), raw.rfind("}")
        if start < 0 or end <= start:
            return None
        raw = raw[start:end + 1]
    try:
        data = json.loads(raw)
    except ValueError:
        return None
    if not isinstance(data, dict):
        return None
    idx = data.get("pick_index")
    title = data.get("title")
    summary = data.get("summary")
    notable = data.get("notable")
    score = data.get("score")
    if isinstance(idx, bool) or not isinstance(idx, int) or not 0 <= idx < n_items:
        return None
    if not isinstance(title, str) or not title.strip() or len(title.strip()) > TITLE_MAX:
        return None
    if not isinstance(summary, str) or not summary.strip():
        return None
    if not isinstance(notable, bool):
        return None
    if isinstance(score, bool) or not isinstance(score, int) or not 1 <= score <= 10:
        return None
    return {
        "pick_index": idx,
        "title": title.strip(),
        "summary": summary.strip(),
        "notable": notable,
        "score": score,
    }


POPUP_MIN_SCORE = 9


async def maybe_popup(hub, row, now_utc):
    """Pop up at most one card per America/Chicago calendar day, and only if score >= 9."""
    score = row["score"]
    if score is None or score < POPUP_MIN_SCORE:
        return None
    day = now_utc.astimezone(db.HEALTH_TZ).date()
    claimed = await hub.store.claim_card_popup(day, row["id"], now_utc)
    if claimed is None:
        return None
    event = {
        "type": "cards.popup",
        "id": str(row["id"]),
        "title": row["title"],
        "summary": row["summary"],
        "score": score,
    }
    if hasattr(hub, "broadcast"):
        await hub.broadcast(event)
    return event


async def deep_page(hub, card_id):
    store = hub.store
    row = await store.get_card(card_id)
    if row is None:
        raise ValueError("That card is gone.")
    if row["deep_page"]:
        return row
    block = await minty_block_reason(hub)
    if block == "game running on Minty":
        logger.info("skipped: game running on Minty")
        return {**dict(row), "deep_page": GAMING_DEEP, "_ephemeral": True}
    if block:
        raise FreshRSSError(block) if block == "FreshRSS not set up" else _DeepError(block)

    sources = row["source_items"] or []
    article_bits = []
    fetch_notes = []
    ctx = ToolContext(hub=hub, store=store, actor="hub")
    for src in sources:
        url = src.get("url") or ""
        fetched = None
        if url:
            try:
                raw = await tools.run("read_webpage", {"url": url}, ctx)
                result = json.loads(raw) if isinstance(raw, str) else raw
                if isinstance(result, dict) and result.get("error"):
                    fetch_notes.append(f"The page {url} could not be fetched ({result['error']}).")
                else:
                    fetched = (result or {}).get("markdown") or ""
            except Exception as e:  # noqa: BLE001
                fetch_notes.append(f"The page {url} could not be fetched ({e}).")
        if fetched:
            article_bits.append(f"Source: {url}\n{fetched[:6000]}")
        else:
            feed_text = src.get("text") or ""
            if feed_text:
                article_bits.append(f"Source: {url}\nFeed text only:\n{feed_text}")
                if url:
                    fetch_notes.append(
                        f"The full page at {url} could not be fetched; this uses the feed text."
                    )
            elif url:
                fetch_notes.append(f"The page {url} could not be fetched, and the feed had no text.")

    links = "\n".join(f"- {s.get('title')}: {s.get('url')}" for s in sources if s.get("url"))
    prompt = (
        "Write a readable article-style page in markdown for Riley about this card. "
        "Sections: what happened, the key details, why it matters to Riley, and the source links at the bottom. "
        "Use only the source text below. If a page could not be fetched, say so; never invent details.\n\n"
        f"Card title: {row['title']}\nCard summary: {row['summary']}\nTopic: {row['topic']}\n\n"
        + "\n\n".join(article_bits)
        + ("\n\nFetch notes:\n" + "\n".join(fetch_notes) if fetch_notes else "")
        + "\n\nSource links:\n" + links
    )
    messages = [
        {"role": "system", "content": "Write markdown only. Do not invent facts that are not in the sources."},
        {"role": "user", "content": prompt},
    ]

    async def quiet(_stage, **_fields):
        pass

    model = cards_model(hub)
    block = await minty_block_reason(hub)
    if block == "game running on Minty":
        logger.info("skipped: game running on Minty")
        return {**dict(row), "deep_page": GAMING_DEEP, "_ephemeral": True}
    if block:
        raise _DeepError(block)
    try:
        text = await hub.flint.ask(messages, quiet, priority=BACKGROUND, model=model)
    except FlintError as e:
        raise _DeepError(str(e)) from None
    page = text.strip()
    if fetch_notes and "could not be fetched" not in page.lower() and "couldn't be fetched" not in page.lower():
        page = page + "\n\n" + "\n".join(fetch_notes)
    if links and "http" not in page:
        page = page + "\n\n## Sources\n" + links
    saved = await store.set_card_deep_page(row["id"], page)
    return saved


class _DeepError(Exception):
    pass


# ---------------------------------------------------------------- cards on command


def topic_words(topic):
    """The words a feed item must contain to count as being about the topic."""
    words = re.findall(r"\w[\w+#]*", (topic or "").lower())
    return [w for w in words if w not in TOPIC_STOPWORDS]


def _has_words(words, text):
    hay = text.lower()
    return all(re.search(rf"(?<!\w){re.escape(w)}(?!\w)", hay) for w in words)


def item_matches_topic(item, words):
    """Only what the card writer is shown counts: the title, the feed name and the first
    ITEM_CHARS of text. A word further down would pick an item the model can't see is
    about the topic, and it then makes the link up (first live card, Dec 21 2026)."""
    if not words:
        return False
    text = (item.get("text") or "")[:ITEM_CHARS]
    return _has_words(words, " ".join([str(item.get("title") or ""), text, str(item.get("feed") or "")]))


def topic_matches(items, words):
    """The items about the topic, those that name it in the title first."""
    matches = [i for i in items if item_matches_topic(i, words)]
    return sorted(matches, key=lambda i: not _has_words(words, str(i.get("title") or "")))


async def _web_candidates(hub, topic, used):
    """(candidates, why_none). Search results as card candidates. No page is read (the hub
    has no Crawl4AI key): the text of each candidate is the search snippet and nothing more.
    why_none says when the search itself was down or blocked, so the chat message can."""
    ctx = ToolContext(hub=hub, store=hub.store, actor="hub")
    try:
        raw = await tools.run("web_search", {"query": topic, "limit": WEB_RESULT_LIMIT, "read_top": 0}, ctx)
        result = json.loads(raw) if isinstance(raw, str) else raw
    except Exception as e:  # noqa: BLE001
        logger.info("Card request web search failed: %s", e)
        return [], "web search isn't working right now"
    if not isinstance(result, dict) or result.get("error"):
        logger.info("Card request web search gave no results: %s", (result or {}).get("error"))
        return [], "web search isn't working right now"
    blocked = result.get("unresponsive_engines") or []
    if blocked:
        logger.info("Card request web search: engines not answering: %s", blocked)
    out = []
    for r in result.get("results") or []:
        url = r.get("url") or ""
        snippet = (r.get("snippet") or "").strip()
        if not url or not snippet or url in used:
            continue
        out.append({
            "id": "",
            "title": r.get("title") or url,
            "url": url,
            "feed": WEB_FEED_LABEL,
            "published": None,
            "text": snippet,
        })
    why = None
    if not out and blocked:
        why = "web search is blocked right now (its search engines aren't answering)"
    return out, why


async def _write_requested_card(hub, req, now_utc, local_now):
    """(card row, None) or (None, why not). Raises _Retryable while Minty can't take it."""
    store = hub.store
    block = await minty_block_reason(hub)
    if block:
        if block == "game running on Minty":
            logger.info("skipped: game running on Minty")
        raise _Retryable(block)

    topic = req["topic"]
    since = int((now_utc - LOOKBACK).timestamp())
    used = await store.card_source_urls_since(now_utc - USED_FOR)
    candidates = []
    client = getattr(hub, "freshrss", None)
    if client is not None and client.configured():
        words = topic_words(topic)
        try:
            items = await client.items(category=None, unread_only=True, since=since, limit=FEED_SCAN_LIMIT)
        except FreshRSSError as e:
            logger.info("Card request %s: feeds not readable (%s); trying the web", topic, e)
            items = []
        candidates = topic_matches(fresh_candidates(items, used, since), words)[:CANDIDATE_LIMIT]
    web_why = None
    if not candidates:
        candidates, web_why = await _web_candidates(hub, topic, used)
    if not candidates:
        if web_why:
            return None, f"nothing about it in your unread feeds, and {web_why}"
        return None, "nothing came up in your feeds or in a web search"

    spec = {"label": COMMAND_LABEL, "topic": topic, "category": None, "asked": True}
    row = await finish_card(
        hub, local_now.date(), local_now.hour, spec, candidates, now_utc,
        origin="command", popup=False,
    )
    if row is None:
        return None, "the model's answer wasn't usable, twice"
    return row, None


async def _say(hub, req, text, card_id=None):
    """A message from Cassini in the chat the request came from."""
    store = hub.store
    chat_id = req["chat_id"] or await store.latest_chat_id()
    if chat_id is None:
        chat_id, _ = await store.ensure_chat(mode="auto")
    channel = await store.chat_channel(chat_id) or "everything"
    mid = await store.add_message(chat_id, "flint", text, reply_to=None, card_id=card_id)
    event = {
        "type": "chat.reply",
        "chat_id": str(chat_id),
        "channel": channel,
        "reply_to": None,
        "message_id": str(mid),
        "author": "flint",
        "text": text,
    }
    if card_id is not None:
        event["card_id"] = str(card_id)
    if hasattr(hub, "broadcast"):
        await hub.broadcast(event)
    return event


async def process_requests(hub, now_utc, local_now):
    """One pass over the waiting card requests, oldest first. Returns the cards made."""
    store = hub.store
    made = []
    expiry = timedelta(hours=hub.s.card_request_expiry_hours)
    for req in await store.open_card_requests():
        if req["status"] == "making":
            # Left over from a stopped hub: this pass is the only writer.
            req = await store.release_card_request(req["id"])
            if req is None:
                continue
        if now_utc - req["created_at"] >= expiry:
            ended = await store.finish_card_request(
                req["id"], "gave_up", note="waited too long", only_from=("waiting",),
            )
            if ended is not None:
                hours = hub.s.card_request_expiry_hours
                await _say(hub, req, (
                    f"I couldn't make your card about {req['topic']} in {hours:g} hours, "
                    "so I stopped trying. Ask me again whenever you want it."
                ))
            continue
        if await store.claim_card_request(req["id"]) is None:
            continue  # Undo cancelled it
        try:
            row, why = await _write_requested_card(hub, req, now_utc, local_now)
        except _Retryable as e:
            logger.info("Card request %s waits: %s", req["id"], e)
            await store.release_card_request(req["id"])
            continue
        except asyncio.CancelledError:
            raise
        except Exception as e:  # noqa: BLE001
            logger.exception("Card request %s failed: %s", req["id"], e)
            await store.release_card_request(req["id"])
            continue
        if row is None:
            ended = await store.finish_card_request(
                req["id"], "empty", note=why, only_from=("making",),
            )
            if ended is not None:
                await _say(hub, req, f"I couldn't make a card about {req['topic']}: {why}.")
            continue
        done = await store.finish_card_request(
            req["id"], "done", card_id=row["id"], only_from=("making",),
        )
        if done is None:
            # Undo cancelled the request while the card was being written.
            await store.archive_card(row["id"])
            continue
        made.append(row)
        if hasattr(hub, "broadcast"):
            await hub.broadcast({"type": "cards.new", "card": db.card_json(row)})
        await _say(
            hub, req, f"Your card about {req['topic']} is ready: {row['title']}",
            card_id=row["id"],
        )
    return made


def _published_iso(published):
    if not published:
        return None
    try:
        return datetime.fromtimestamp(int(published), tz=timezone.utc).isoformat()
    except (TypeError, ValueError, OSError):
        return None
