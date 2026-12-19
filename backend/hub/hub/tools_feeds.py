"""FreshRSS feed tools, registered in hub/tools.py."""

from .freshrss import FreshRSSError, url_is_feed
from .tools import Tool, ToolError
from .tools_work import _opt_str, _req_str

MAX_URL = 2000
MAX_TITLE = 200
MAX_CATEGORY = 80
NOT_SET_UP = "FreshRSS not set up"


def _client(ctx):
    hub = ctx.hub
    if hub is None or getattr(hub, "freshrss", None) is None or not hub.freshrss.configured():
        raise ToolError(NOT_SET_UP)
    return hub.freshrss


async def _list_feeds(ctx, args):
    client = _client(ctx)
    category = _opt_str(args, "category", MAX_CATEGORY)
    try:
        feeds = await client.list_feeds()
        categories = await client.list_categories()
    except FreshRSSError as e:
        raise ToolError(str(e)) from None
    if category:
        feeds = [f for f in feeds if (f.get("category") or "") == category]
    return {"feeds": feeds, "categories": categories}


async def _read_feed(ctx, args):
    client = _client(ctx)
    category = _opt_str(args, "category", MAX_CATEGORY)
    feed = _opt_str(args, "feed", MAX_TITLE)
    limit = args.get("limit", 10)
    if isinstance(limit, bool) or not isinstance(limit, int) or not 1 <= limit <= 40:
        raise ToolError("limit must be a whole number from 1 to 40")
    unread_only = args.get("unread_only", False)
    if not isinstance(unread_only, bool):
        raise ToolError("unread_only must be true or false")
    feed_id = None
    if feed:
        try:
            feeds = await client.list_feeds()
        except FreshRSSError as e:
            raise ToolError(str(e)) from None
        match = next((f for f in feeds if f["id"] == feed or f["title"] == feed or f["url"] == feed), None)
        if match is None:
            raise ToolError("That feed isn't in FreshRSS")
        feed_id = match["id"]
    try:
        items = await client.items(
            category=None if feed_id else category,
            unread_only=unread_only,
            limit=limit,
            feed_id=feed_id,
        )
    except FreshRSSError as e:
        raise ToolError(str(e)) from None
    return {
        "items": [
            {
                "id": i["id"],
                "title": i["title"],
                "url": i["url"],
                "feed": i["feed"],
                "published": i["published"],
                "text": (i.get("text") or "")[:800],
            }
            for i in items
        ]
    }


async def _add_feed(ctx, args):
    client = _client(ctx)
    url = _req_str(args, "url", MAX_URL)
    category = _req_str(args, "category", MAX_CATEGORY)
    http = ctx.hub.http if ctx.hub is not None else None
    if http is None:
        raise ToolError("The hub can't check that feed URL right now")
    try:
        await url_is_feed(http, url)
    except FreshRSSError as e:
        raise ToolError(str(e)) from None
    try:
        feed = await client.add_feed(url, category=category)
    except FreshRSSError as e:
        raise ToolError(str(e)) from None
    summary = f"Added feed: {feed.get('title') or url} ({category})"
    change = await ctx.record_change(
        "add_feed",
        "feed.add",
        summary,
        target_id=feed.get("id"),
        before=None,
        after=feed,
    )
    return {"ok": True, "change_id": str(change["id"]), "feed": feed, "summary": summary}


async def _edit_feed(ctx, args):
    client = _client(ctx)
    feed_id = _req_str(args, "feed_id", 200)
    title = _opt_str(args, "title", MAX_TITLE)
    category = _opt_str(args, "category", MAX_CATEGORY)
    if title is None and category is None:
        raise ToolError("provide title, category, or both")
    try:
        feeds = await client.list_feeds()
    except FreshRSSError as e:
        raise ToolError(str(e)) from None
    old = next((f for f in feeds if f["id"] == feed_id or f["id"] == f"feed/{feed_id}"), None)
    if old is None:
        raise ToolError("That feed isn't in FreshRSS")
    try:
        feed = await client.edit_feed(old["id"], title=title, category=category)
    except FreshRSSError as e:
        raise ToolError(str(e)) from None
    bits = []
    if title:
        bits.append(f"renamed to {feed.get('title')}")
    if category:
        bits.append(f"moved to {feed.get('category') or category}")
    summary = f"Updated feed {old.get('title')}: " + ", ".join(bits)
    change = await ctx.record_change(
        "edit_feed",
        "feed.edit",
        summary,
        target_id=old["id"],
        before=old,
        after=feed,
    )
    return {"ok": True, "change_id": str(change["id"]), "feed": feed, "summary": summary}


async def _remove_feed(ctx, args):
    client = _client(ctx)
    feed_id = _req_str(args, "feed_id", 200)
    try:
        feeds = await client.list_feeds()
    except FreshRSSError as e:
        raise ToolError(str(e)) from None
    old = next((f for f in feeds if f["id"] == feed_id or f["id"] == f"feed/{feed_id}"), None)
    if old is None:
        raise ToolError("That feed isn't in FreshRSS")
    try:
        await client.remove_feed(old["id"])
    except FreshRSSError as e:
        raise ToolError(str(e)) from None
    summary = f"Removed feed: {old.get('title') or old.get('url')}"
    change = await ctx.record_change(
        "remove_feed",
        "feed.remove",
        summary,
        target_id=old["id"],
        before=old,
        after=None,
    )
    return {"ok": True, "change_id": str(change["id"]), "feed": old, "summary": summary}


async def undo_feed_add(hub, store, row, actor="riley"):
    after = row["after"] or {}
    feed_id = after.get("id") or row["target_id"]
    if not feed_id:
        raise ToolError("Nothing left to undo; missing feed id.")
    try:
        await hub.freshrss.remove_feed(feed_id)
    except FreshRSSError as e:
        raise ToolError(str(e)) from None


async def undo_feed_remove(hub, store, row, actor="riley"):
    before = row["before"] or {}
    url = before.get("url")
    if not url:
        raise ToolError("Nothing left to undo; missing feed URL.")
    try:
        feed = await hub.freshrss.add_feed(url, category=before.get("category"))
        if before.get("title"):
            await hub.freshrss.edit_feed(feed["id"], title=before["title"], category=before.get("category"))
    except FreshRSSError as e:
        raise ToolError(str(e)) from None


async def undo_feed_edit(hub, store, row, actor="riley"):
    before = row["before"] or {}
    feed_id = before.get("id") or row["target_id"]
    if not feed_id:
        raise ToolError("Nothing left to undo; missing feed id.")
    try:
        await hub.freshrss.edit_feed(feed_id, title=before.get("title"), category=before.get("category"))
    except FreshRSSError as e:
        raise ToolError(str(e)) from None


LIST_FEEDS = Tool(
    name="list_feeds",
    description="List Riley's FreshRSS feeds and categories.",
    parameters={
        "type": "object",
        "properties": {
            "category": {"type": "string", "description": "Optional category name to filter by."},
        },
        "required": [],
    },
    mutates=False,
    fn=_list_feeds,
)

READ_FEED = Tool(
    name="read_feed",
    description="Read recent items from a FreshRSS category or one feed.",
    parameters={
        "type": "object",
        "properties": {
            "category": {"type": "string", "description": "Category name, e.g. Gaming."},
            "feed": {"type": "string", "description": "Feed id, title, or URL."},
            "limit": {"type": "integer", "description": "How many items (1 to 40, default 10)."},
            "unread_only": {"type": "boolean", "description": "If true, only unread items."},
        },
        "required": [],
    },
    mutates=False,
    fn=_read_feed,
)

ADD_FEED = Tool(
    name="add_feed",
    description="Add a feed to FreshRSS after checking the URL is a valid RSS or Atom feed. Shows Undo.",
    parameters={
        "type": "object",
        "properties": {
            "url": {"type": "string", "description": "The feed URL."},
            "category": {"type": "string", "description": "FreshRSS category to put it in."},
        },
        "required": ["url", "category"],
    },
    mutates=True,
    fn=_add_feed,
)

EDIT_FEED = Tool(
    name="edit_feed",
    description="Rename a FreshRSS feed and/or move it to another category. Shows Undo.",
    parameters={
        "type": "object",
        "properties": {
            "feed_id": {"type": "string", "description": "The feed id from list_feeds."},
            "title": {"type": "string", "description": "New title."},
            "category": {"type": "string", "description": "New category name."},
        },
        "required": ["feed_id"],
    },
    mutates=True,
    fn=_edit_feed,
)

REMOVE_FEED = Tool(
    name="remove_feed",
    description="Unsubscribe a feed from FreshRSS. Shows Undo, which re-adds the same URL, title and category.",
    parameters={
        "type": "object",
        "properties": {
            "feed_id": {"type": "string", "description": "The feed id from list_feeds."},
        },
        "required": ["feed_id"],
    },
    mutates=True,
    fn=_remove_feed,
)
