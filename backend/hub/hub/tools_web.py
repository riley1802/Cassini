"""Web search and page reading tools via SearXNG + Crawl4AI (job 2 step 7)."""

import httpx

from .tools import Tool, ToolError

MAX_RESULTS = 10
MAX_READ_TOP = 3
MAX_PAGE_CHARS = 8000


def _http_client(ctx):
    if ctx.hub is not None and ctx.hub.http is not None:
        return ctx.hub.http, False
    return httpx.AsyncClient(timeout=httpx.Timeout(10.0, read=60.0), trust_env=False), True


def _extract_markdown(entry):
    md = entry.get("markdown")
    if isinstance(md, dict):
        text = md.get("fit_markdown") or md.get("raw_markdown") or ""
    elif isinstance(md, str):
        text = md
    else:
        text = entry.get("extracted_content") or ""
    text = text.strip()
    if len(text) > MAX_PAGE_CHARS:
        return text[:MAX_PAGE_CHARS] + "\n...[truncated]"
    return text


async def _crawl_urls(ctx, urls):
    if ctx.hub is None or not ctx.hub.s.crawl4ai_url:
        raise ToolError("Crawl4AI URL is not configured in the hub.")
    headers = {}
    if ctx.hub.s.crawl4ai_key:
        headers["Authorization"] = f"Bearer {ctx.hub.s.crawl4ai_key}"
    client, owned = _http_client(ctx)
    try:
        r = await client.post(
            f"{ctx.hub.s.crawl4ai_url}/crawl",
            json={"urls": urls},
            headers=headers,
            timeout=30.0,
        )
        if r.status_code == 401:
            raise ToolError("Crawl4AI authentication required (CASSINI_CRAWL4AI_KEY_FILE not configured).")
        r.raise_for_status()
        data = r.json()
    except ToolError:
        raise
    except (httpx.HTTPError, ValueError) as e:
        raise ToolError(f"Crawl4AI failed: {e}") from None
    finally:
        if owned:
            await client.aclose()

    pages = {}
    for item in data.get("results") or []:
        url = item.get("url")
        if url:
            pages[url] = _extract_markdown(item)
    return pages


async def _web_search(ctx, args):
    query = args.get("query")
    if not isinstance(query, str) or not query.strip():
        raise ToolError("query must be a non-empty string")
    limit = args.get("limit", 5)
    if isinstance(limit, bool) or not isinstance(limit, int) or not 1 <= limit <= MAX_RESULTS:
        raise ToolError(f"limit must be an integer from 1 to {MAX_RESULTS}")
    read_top = args.get("read_top", 1)
    if isinstance(read_top, bool) or not isinstance(read_top, int) or not 0 <= read_top <= MAX_READ_TOP:
        raise ToolError(f"read_top must be an integer from 0 to {MAX_READ_TOP}")
    if ctx.hub is None or not ctx.hub.s.searxng_url:
        raise ToolError("SearXNG URL is not configured in the hub.")

    if ctx.emit is not None:
        await ctx.emit("searching_web")

    client, owned = _http_client(ctx)
    try:
        r = await client.get(
            f"{ctx.hub.s.searxng_url}/search",
            params={"q": query.strip(), "format": "json"},
            timeout=15.0,
        )
        r.raise_for_status()
        payload = r.json()
    except (httpx.HTTPError, ValueError) as e:
        raise ToolError(f"SearXNG search failed: {e}") from None
    finally:
        if owned:
            await client.aclose()

    results = []
    for raw in (payload.get("results") or [])[:limit]:
        results.append({
            "title": raw.get("title") or "",
            "url": raw.get("url") or "",
            "snippet": raw.get("content") or "",
        })

    crawl_error = None
    urls_to_read = [r["url"] for r in results[:read_top] if r["url"]]
    if urls_to_read and ctx.hub.s.crawl4ai_url:
        try:
            pages = await _crawl_urls(ctx, urls_to_read)
            for item in results:
                if item["url"] in pages and pages[item["url"]]:
                    item["markdown"] = pages[item["url"]]
        except ToolError as e:
            crawl_error = str(e)

    out = {"query": query.strip(), "results": results}
    if not results:
        # SearXNG says which engines it could not ask (blocked, CAPTCHA, too many requests).
        blocked = [
            f"{e[0]}: {e[1]}" for e in (payload.get("unresponsive_engines") or [])
            if isinstance(e, (list, tuple)) and len(e) >= 2
        ]
        if blocked:
            out["unresponsive_engines"] = blocked
    if crawl_error:
        out["crawl_error"] = crawl_error
    return out


async def _read_webpage(ctx, args):
    url = args.get("url")
    if not isinstance(url, str) or not url.startswith(("http://", "https://")):
        raise ToolError("url must start with http:// or https://")
    pages = await _crawl_urls(ctx, [url])
    return {"url": url, "markdown": pages.get(url, "")}


WEB_SEARCH = Tool(
    name="web_search",
    description=(
        "Search the web with SearXNG and optionally read the top result pages as Markdown "
        "using Crawl4AI."
    ),
    parameters={
        "type": "object",
        "properties": {
            "query": {"type": "string", "description": "Search query."},
            "limit": {"type": "integer", "description": f"Max search results (1 to {MAX_RESULTS}, default 5)."},
            "read_top": {"type": "integer", "description": f"How many top results to read via Crawl4AI (0 to {MAX_READ_TOP}, default 1)."},
        },
        "required": ["query"],
    },
    mutates=False,
    fn=_web_search,
)

READ_WEBPAGE = Tool(
    name="read_webpage",
    description="Fetch a web page via Crawl4AI and return its content as clean Markdown.",
    parameters={
        "type": "object",
        "properties": {
            "url": {"type": "string", "description": "The http:// or https:// URL to read."},
        },
        "required": ["url"],
    },
    mutates=False,
    fn=_read_webpage,
)
