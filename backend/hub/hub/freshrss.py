"""FreshRSS Google Reader-compatible API client (api/greader.php).

Official docs: https://freshrss.github.io/FreshRSS/en/developers/06_GoogleReader_API.html
Login is POST accounts/ClientLogin; later calls send Authorization: GoogleLogin auth=...
Mutating calls also send the POST token from GET reader/api/0/token.

The API password is read from its file at use time and is never logged.
"""

from __future__ import annotations

import logging
from pathlib import Path
from urllib.parse import quote, urlencode
from xml.etree import ElementTree

import httpx

logger = logging.getLogger("hub.freshrss")

TIMEOUT = httpx.Timeout(10.0, read=20.0)
FEED_TIMEOUT = httpx.Timeout(10.0, read=20.0)
DEFAULT_LIMIT = 40
READ_TAG = "user/-/state/com.google/read"


class FreshRSSError(Exception):
    """A FreshRSS call failed; the text is safe to show or log."""


class FreshRSS:
    def __init__(self, url, user, password_file, client):
        self.url = (url or "").rstrip("/")
        self.user = user or "admin"
        self.password_file = password_file
        self.http = client
        self._auth = None
        self._token = None

    def configured(self):
        return bool(self.password_file)

    def _password(self):
        if not self.password_file:
            raise FreshRSSError("FreshRSS not set up")
        try:
            text = Path(self.password_file).read_text()
        except OSError:
            raise FreshRSSError("FreshRSS not set up") from None
        password = text.strip()
        if not password:
            raise FreshRSSError("FreshRSS not set up")
        return password

    def _headers(self):
        if not self._auth:
            raise FreshRSSError("FreshRSS is not signed in")
        return {"Authorization": f"GoogleLogin auth={self._auth}"}

    async def login(self):
        password = self._password()
        try:
            r = await self.http.post(
                f"{self.url}/accounts/ClientLogin",
                data={"Email": self.user, "Passwd": password},
                timeout=TIMEOUT,
            )
        except httpx.HTTPError as e:
            raise FreshRSSError(f"FreshRSS didn't answer ({e.__class__.__name__})") from None
        if r.status_code == 401:
            raise FreshRSSError("FreshRSS refused the API password")
        if r.status_code != 200:
            raise FreshRSSError(f"FreshRSS login answered HTTP {r.status_code}")
        auth = None
        for line in r.text.splitlines():
            if line.startswith("Auth="):
                auth = line.split("=", 1)[1].strip()
                break
        if not auth:
            raise FreshRSSError("FreshRSS login didn't return an auth token")
        self._auth = auth
        self._token = None
        return auth

    async def _ensure_login(self):
        if not self._auth:
            await self.login()

    async def _request(self, method, path, *, params=None, data=None, content=None,
                       headers_extra=None, retry=True):
        await self._ensure_login()
        url = f"{self.url}{path}"
        headers = self._headers()
        if headers_extra:
            headers.update(headers_extra)
        try:
            r = await self.http.request(
                method,
                url,
                params=params,
                data=data,
                content=content,
                headers=headers,
                timeout=TIMEOUT,
            )
        except httpx.HTTPError as e:
            raise FreshRSSError(f"FreshRSS didn't answer ({e.__class__.__name__})") from None
        if r.status_code == 401 and retry:
            self._auth = None
            self._token = None
            await self.login()
            return await self._request(
                method, path, params=params, data=data, content=content,
                headers_extra=headers_extra, retry=False,
            )
        if r.status_code == 401:
            raise FreshRSSError("FreshRSS refused the API password")
        if r.status_code >= 400:
            raise FreshRSSError(f"FreshRSS answered HTTP {r.status_code}")
        return r

    async def _post_token(self):
        if self._token:
            return self._token
        r = await self._request("GET", "/reader/api/0/token")
        token = r.text.strip()
        if not token:
            raise FreshRSSError("FreshRSS didn't return a POST token")
        self._token = token
        return token

    async def list_feeds(self):
        r = await self._request(
            "GET", "/reader/api/0/subscription/list", params={"output": "json"}
        )
        try:
            payload = r.json()
        except ValueError:
            raise FreshRSSError("FreshRSS subscription list wasn't JSON") from None
        feeds = []
        for raw in payload.get("subscriptions") or []:
            cats = raw.get("categories") or []
            category = None
            if cats:
                label = cats[0].get("label") or cats[0].get("id") or ""
                category = label.split("/")[-1] if label else None
            feeds.append({
                "id": raw.get("id") or "",
                "title": raw.get("title") or "",
                "url": raw.get("url") or "",
                "html_url": raw.get("htmlUrl") or "",
                "category": category,
            })
        return feeds

    async def list_categories(self):
        r = await self._request("GET", "/reader/api/0/tag/list", params={"output": "json"})
        try:
            payload = r.json()
        except ValueError:
            raise FreshRSSError("FreshRSS tag list wasn't JSON") from None
        names = []
        for tag in payload.get("tags") or []:
            if tag.get("type") != "folder":
                continue
            tid = tag.get("id") or ""
            prefix = "user/-/label/"
            if tid.startswith(prefix):
                names.append(tid[len(prefix):])
        return names

    async def items(self, category=None, unread_only=True, since=None, limit=DEFAULT_LIMIT, feed_id=None):
        if feed_id:
            stream = feed_id if str(feed_id).startswith("feed/") else f"feed/{feed_id}"
            path = f"/reader/api/0/stream/contents/{stream}"
        elif category:
            path = "/reader/api/0/stream/contents/user/-/label/" + quote(category, safe="")
        else:
            path = "/reader/api/0/stream/contents/user/-/state/com.google/reading-list"
        params = {"n": int(limit), "output": "json"}
        if unread_only:
            params["xt"] = READ_TAG
        if since is not None:
            params["ot"] = int(since)
        r = await self._request("GET", path, params=params)
        try:
            payload = r.json()
        except ValueError:
            raise FreshRSSError("FreshRSS item list wasn't JSON") from None
        return [_item(raw) for raw in payload.get("items") or []]

    async def add_feed(self, url, category=None):
        token = await self._post_token()
        r = await self._request(
            "POST",
            "/reader/api/0/subscription/quickadd",
            data={"quickadd": url, "T": token},
        )
        try:
            payload = r.json()
        except ValueError:
            raise FreshRSSError("FreshRSS quickadd didn't return JSON") from None
        if not payload.get("numResults"):
            err = payload.get("error") or "FreshRSS couldn't add that feed"
            raise FreshRSSError(str(err))
        feed_id = payload.get("streamId") or ""
        title = payload.get("streamName") or ""
        if category:
            await self.edit_feed(feed_id, category=category)
        feeds = await self.list_feeds()
        for feed in feeds:
            if feed["id"] == feed_id or feed["url"] == payload.get("query"):
                return feed
        return {"id": feed_id, "title": title, "url": payload.get("query") or url,
                "html_url": "", "category": category}

    async def edit_feed(self, feed_id, title=None, category=None):
        token = await self._post_token()
        stream = feed_id if str(feed_id).startswith("feed/") else f"feed/{feed_id}"
        data = {"s": stream, "ac": "edit", "T": token}
        if title:
            data["t"] = title
        if category:
            data["a"] = f"user/-/label/{category}"
        r = await self._request("POST", "/reader/api/0/subscription/edit", data=data)
        if r.text.strip() not in ("OK", ""):
            # FreshRSS answers OK; anything else is still treated as success if HTTP 200.
            pass
        feeds = await self.list_feeds()
        for feed in feeds:
            if feed["id"] == stream or feed["id"] == feed_id:
                return feed
        raise FreshRSSError("FreshRSS edited the feed but it is no longer in the list")

    async def remove_feed(self, feed_id):
        token = await self._post_token()
        stream = feed_id if str(feed_id).startswith("feed/") else f"feed/{feed_id}"
        r = await self._request(
            "POST",
            "/reader/api/0/subscription/edit",
            data={"s": stream, "ac": "unsubscribe", "T": token},
        )
        if r.status_code != 200:
            raise FreshRSSError("FreshRSS couldn't unsubscribe that feed")
        return True

    async def mark_read(self, item_ids):
        ids = [i for i in item_ids if i]
        if not ids:
            return
        token = await self._post_token()
        body = urlencode([("T", token), ("a", READ_TAG), *[("i", item_id) for item_id in ids]])
        await self._request(
            "POST",
            "/reader/api/0/edit-tag",
            content=body,
            headers_extra={"Content-Type": "application/x-www-form-urlencoded"},
        )


def _item(raw):
    href = ""
    for key in ("canonical", "alternate"):
        links = raw.get(key) or []
        if links and isinstance(links, list) and links[0].get("href"):
            href = links[0]["href"]
            break
    origin = raw.get("origin") or {}
    summary = ""
    for key in ("summary", "content"):
        block = raw.get(key) or {}
        if isinstance(block, dict) and block.get("content"):
            summary = block["content"]
            break
        if isinstance(block, str) and block:
            summary = block
            break
    published = raw.get("published") or raw.get("crawlTimeMsec")
    try:
        published = int(published) if published is not None else None
        if published and published > 10**12:
            published = published // 1000
    except (TypeError, ValueError):
        published = None
    return {
        "id": raw.get("id") or "",
        "title": raw.get("title") or "",
        "url": href,
        "feed": origin.get("title") or "",
        "published": published,
        "text": _plain(summary),
    }


def _plain(html):
    if not html:
        return ""
    text = html.replace("<br>", "\n").replace("<br/>", "\n").replace("<br />", "\n")
    out = []
    skip = False
    for ch in text:
        if ch == "<":
            skip = True
            continue
        if ch == ">":
            skip = False
            continue
        if not skip:
            out.append(ch)
    return " ".join("".join(out).split())


async def url_is_feed(http, url):
    """True when url returns RSS or Atom with at least one entry-like tag."""
    if not isinstance(url, str) or not url.startswith(("http://", "https://")):
        raise FreshRSSError("Feed URL must start with http:// or https://")
    try:
        r = await http.get(url, timeout=FEED_TIMEOUT, follow_redirects=True,
                           headers={"User-Agent": "Cassini-hub/1.0"})
    except httpx.HTTPError as e:
        raise FreshRSSError(f"That URL didn't answer ({e.__class__.__name__})") from None
    if r.status_code >= 400:
        raise FreshRSSError(f"That URL answered HTTP {r.status_code}")
    body = r.content[: 512_000]
    try:
        root = ElementTree.fromstring(body)
    except ElementTree.ParseError:
        raise FreshRSSError("That URL didn't return a valid RSS or Atom feed") from None
    tag = root.tag.lower()
    if tag.endswith("rss") or tag.endswith("rdf"):
        channel = None
        for child in list(root):
            if child.tag.lower().endswith("channel"):
                channel = child
                break
        items = []
        parent = channel if channel is not None else root
        for child in list(parent):
            if child.tag.lower().endswith("item"):
                items.append(child)
        if not items:
            raise FreshRSSError("That feed has no posts")
        return True
    if tag.endswith("feed"):
        entries = [c for c in list(root) if c.tag.lower().endswith("entry")]
        if not entries:
            raise FreshRSSError("That feed has no posts")
        return True
    raise FreshRSSError("That URL didn't return a valid RSS or Atom feed")


# Keep urlencode imported for tests that inspect form bodies if needed.
_ = urlencode
