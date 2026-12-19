"""A fake FreshRSS Google Reader API on loopback, for hub tests."""

from datetime import datetime, timezone
from urllib.parse import parse_qs

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse, PlainTextResponse


class Form(dict):
    def __init__(self, parsed):
        super().__init__({k: (v[-1] if v else "") for k, v in parsed.items()})
        self._parsed = parsed

    def getlist(self, key):
        return self._parsed.get(key, [])


async def _form(request: Request):
    raw = (await request.body()).decode()
    return Form(parse_qs(raw, keep_blank_values=True))


RSS = """<?xml version="1.0"?>
<rss version="2.0"><channel><title>Example</title>
<item><title>One</title><link>https://example.test/one</link></item>
</channel></rss>
"""


class FakeFreshRSS:
    def __init__(self):
        self.user = "admin"
        self.password = "api-pass"
        self.auth = "admin/tokentokentoken"
        self.token = "post-token"
        self.force_401 = False
        self.logins = 0
        self.feeds = [
            {
                "id": "feed/1",
                "title": "Self-Host Weekly",
                "url": "https://example.test/self.xml",
                "htmlUrl": "https://example.test/",
                "categories": [{"id": "user/-/label/Self-hosting", "label": "Self-hosting"}],
            }
        ]
        self.categories = ["Self-hosting", "Gaming"]
        now = int(datetime.now(timezone.utc).timestamp())
        self.items = [
            {
                "id": "tag:google.com,2005:reader/item/1",
                "title": "A new self-host release",
                "published": now - 3600,
                "canonical": [{"href": "https://example.test/one"}],
                "origin": {"title": "Self-Host Weekly", "streamId": "feed/1"},
                "summary": {"content": "Version 2 is out with backup fixes."},
                "categories": ["user/-/label/Self-hosting"],
                "unread": True,
            }
        ]
        self.added = []
        self.removed = []
        self.edited = []
        self.read_ids = []
        self.app = FastAPI()
        self._routes()

    def _routes(self):
        app = self.app
        fake = self

        def authed(request: Request):
            if fake.force_401:
                fake.force_401 = False
                return False
            header = request.headers.get("authorization") or ""
            return header == f"GoogleLogin auth={fake.auth}"

        @app.post("/accounts/ClientLogin")
        async def login(request: Request):
            fake.logins += 1
            form = await _form(request)
            if form.get("Email") != fake.user or form.get("Passwd") != fake.password:
                return PlainTextResponse("Error=BadAuthentication", 401)
            return PlainTextResponse(f"SID={fake.auth}\nAuth={fake.auth}\n")

        @app.get("/reader/api/0/token")
        async def token(request: Request):
            if not authed(request):
                return PlainTextResponse("unauthorized", 401)
            return PlainTextResponse(fake.token)

        @app.get("/reader/api/0/subscription/list")
        async def subs(request: Request):
            if not authed(request):
                return PlainTextResponse("unauthorized", 401)
            return {"subscriptions": fake.feeds}

        @app.get("/reader/api/0/tag/list")
        async def tags(request: Request):
            if not authed(request):
                return PlainTextResponse("unauthorized", 401)
            return {
                "tags": [
                    {"id": f"user/-/label/{name}", "type": "folder"}
                    for name in fake.categories
                ]
            }

        @app.get("/reader/api/0/stream/contents/{path:path}")
        async def stream(path: str, request: Request):
            if not authed(request):
                return PlainTextResponse("unauthorized", 401)
            unread = request.query_params.get("xt") == "user/-/state/com.google/read"
            items = []
            for item in fake.items:
                if unread and not item.get("unread", True):
                    continue
                if "label/" in path:
                    label = path.split("label/", 1)[1]
                    cats = item.get("categories") or []
                    if not any(c.endswith(label) or c.endswith("/" + label) for c in cats):
                        continue
                items.append({k: v for k, v in item.items() if k != "unread"})
            return {"items": items}

        @app.post("/reader/api/0/subscription/quickadd")
        async def quickadd(request: Request):
            if not authed(request):
                return PlainTextResponse("unauthorized", 401)
            form = await _form(request)
            url = form.get("quickadd")
            feed = {
                "id": f"feed/{len(fake.feeds) + 1}",
                "title": "Added feed",
                "url": url,
                "htmlUrl": url,
                "categories": [],
            }
            fake.feeds.append(feed)
            fake.added.append(url)
            return {
                "numResults": 1,
                "query": url,
                "streamId": feed["id"],
                "streamName": feed["title"],
            }

        @app.post("/reader/api/0/subscription/edit")
        async def edit(request: Request):
            if not authed(request):
                return PlainTextResponse("unauthorized", 401)
            form = await _form(request)
            action = form.get("ac")
            stream = form.get("s")
            if action == "unsubscribe":
                fake.feeds = [f for f in fake.feeds if f["id"] != stream]
                fake.removed.append(stream)
                return PlainTextResponse("OK")
            if action == "edit":
                for feed in fake.feeds:
                    if feed["id"] == stream:
                        if form.get("t"):
                            feed["title"] = form.get("t")
                        if form.get("a"):
                            label = form.get("a").split("/")[-1]
                            feed["categories"] = [{"id": form.get("a"), "label": label}]
                            if label not in fake.categories:
                                fake.categories.append(label)
                        fake.edited.append(dict(feed))
                return PlainTextResponse("OK")
            return JSONResponse({"error": "bad"}, 400)

        @app.post("/reader/api/0/edit-tag")
        async def edit_tag(request: Request):
            if not authed(request):
                return PlainTextResponse("unauthorized", 401)
            form = await _form(request)
            ids = form.getlist("i")
            fake.read_ids.extend(ids)
            for item in fake.items:
                if item["id"] in ids:
                    item["unread"] = False
            return PlainTextResponse("OK")

        @app.get("/feed.xml")
        async def feed_xml():
            return PlainTextResponse(RSS, media_type="application/rss+xml")
