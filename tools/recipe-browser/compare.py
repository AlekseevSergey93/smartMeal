"""Read-only, bounded comparison of recipe markup in HTTP and Chromium. No DB credentials needed."""

import argparse
import asyncio
import json
import random
import re
import threading
import time
from html.parser import HTMLParser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import HTTPRedirectHandler, Request, build_opener

import zendriver as zd
from zendriver import cdp

AGENT = "SmartMealBot/0.1 (personal meal planner)"
FIXTURES = Path(__file__).resolve().parents[2] / "application/src/test/resources/fixtures"
RECIPE_URL = re.compile(
    r"https://(?:eda\.rambler\.ru/recepty/[\w-]+/[a-z0-9-]+-\d+|www\.allrecipes\.com/recipe/\d+/[a-z0-9-]+)/?"
)


class JsonScripts(HTMLParser):
    def __init__(self):
        super().__init__()
        self.in_json = False
        self.scripts = []

    def handle_starttag(self, tag, attrs):
        self.in_json = tag == "script" and dict(attrs).get("type") == "application/ld+json"

    def handle_data(self, data):
        if self.in_json:
            self.scripts.append(data)

    def handle_endtag(self, tag):
        if tag == "script":
            self.in_json = False


def array(value):
    return value if isinstance(value, list) else [value] if value else []


def recipes(data):
    for obj in array(data):
        if isinstance(obj, dict):
            if "Recipe" in array(obj.get("@type")):
                yield obj
            yield from recipes(obj.get("@graph"))


def steps(data):
    for item in array(data):
        if isinstance(item, dict):
            if "itemListElement" in item:
                yield from steps(item["itemListElement"])
            elif item.get("text") or item.get("name"):
                yield item.get("text") or item["name"]
        elif isinstance(item, str):
            yield from filter(str.strip, item.splitlines())


def summary(html):
    parser = JsonScripts()
    parser.feed(html)
    result = {"json_ld_blocks": len(parser.scripts), "recipe": False}
    for script in parser.scripts:
        try:
            recipe = next(recipes(json.loads(script, strict=False)), None)
        except ValueError:
            continue
        if recipe:
            photos = [p if isinstance(p, str) else p.get("url") or p.get("contentUrl")
                      for p in array(recipe.get("image")) if isinstance(p, (str, dict))]
            result.update(
                recipe=True, name=bool(recipe.get("name") or recipe.get("headline")),
                servings=bool(recipe.get("recipeYield")),
                ingredients=len(array(recipe.get("recipeIngredient"))),
                steps=len(list(steps(recipe.get("recipeInstructions")))),
                cover=any(url and "/no_img.jpg" not in url for url in photos),
            )
            break
    return result


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def http_sample(url):
    start = time.monotonic()
    try:
        response = build_opener(NoRedirect()).open(Request(url, headers={"User-Agent": AGENT}), timeout=30)
    except HTTPError as error:
        response = error
    with response:
        body = response.read()
        return dict(status=response.status, ms=round(1000 * (time.monotonic() - start)),
                    requests=1, body_bytes=len(body), **summary(body.decode("utf-8", "replace")))


async def browser_sample(browser, url):
    """Allow just the document. Inline JS runs, external scripts and all media stay off the network."""
    tab = await browser.get("about:blank", new_tab=True)
    stats = {"requests": 0, "blocked": 0, "status": None, "transfer_bytes": 0}
    loaded = asyncio.Event()
    document_id = None

    async def intercept(event):
        if (event.resource_type == cdp.network.ResourceType.DOCUMENT and event.request.url == url
                and event.request.method == "GET" and not stats["requests"]):
            stats["requests"] += 1
            await tab.send(cdp.fetch.continue_request(event.request_id))
        else:
            stats["blocked"] += 1
            await tab.send(cdp.fetch.fail_request(event.request_id, cdp.network.ErrorReason.BLOCKED_BY_CLIENT))

    def received(event):
        nonlocal document_id
        if event.type_ == cdp.network.ResourceType.DOCUMENT and event.response.url == url:
            document_id = event.request_id
            stats["status"] = int(event.response.status)

    def finished(event):
        if event.request_id == document_id:
            stats["transfer_bytes"] = int(event.encoded_data_length)
            loaded.set()

    try:
        tab.add_handler(cdp.fetch.RequestPaused, intercept)
        tab.add_handler(cdp.network.ResponseReceived, received)
        tab.add_handler(cdp.network.LoadingFinished, finished)
        await tab.send(cdp.network.enable())
        await tab.send(cdp.network.set_cache_disabled(True))
        await tab.send(cdp.fetch.enable())
        start = time.monotonic()
        async with asyncio.timeout(35):
            await tab.get(url)
            await loaded.wait()
            await tab.wait_for_ready_state("complete")
            html = await tab.get_content()
        stats["ms"] = round(1000 * (time.monotonic() - start))
        return {**stats, **summary(html)}
    finally:
        await tab.close()


async def compare(urls, chrome, live):
    browser = await zd.start(headless=True, browser_executable_path=chrome, user_agent=AGENT,
                             browser_connection_max_tries=60)
    try:
        for index, url in enumerate(urls):
            if index and live:
                await pause()
            http = await asyncio.to_thread(http_sample, url)
            row = {"url": url, "http": http}
            if http["status"] != 200:
                print(json.dumps(row), flush=True)
                break
            if live:
                await pause()
            rendered = await browser_sample(browser, url)
            row["browser"] = rendered
            row["same_fields"] = all(http.get(k) == rendered.get(k) for k in
                                     ("recipe", "name", "servings", "ingredients", "steps", "cover"))
            print(json.dumps(row), flush=True)
            if rendered["status"] != 200:
                break
    finally:
        await browser.stop()


async def pause():
    await asyncio.sleep((random.randint(1000, 3000) + random.randint(0, 500)) / 1000)


class Fixtures(BaseHTTPRequestHandler):
    files = {"/eda": "eda/omelet.html", "/allrecipes": "allrecipes/quick-beef-stir-fry.html"}

    def do_GET(self):
        if self.path not in self.files:
            self.send_error(404)
            return
        body = (FIXTURES / self.files[self.path]).read_bytes()
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *args):
        pass


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--chrome", help="Path to installed Chromium/Chrome")
    parser.add_argument("urls", nargs="*", help="Up to five accessible recipe URLs, or omit to use local fixtures")
    args = parser.parse_args()
    if args.urls:
        if len(args.urls) > 5 or not all(RECIPE_URL.fullmatch(url) for url in args.urls):
            parser.error("Provide at most five Eda or Allrecipes recipe URLs")
        asyncio.run(compare(args.urls, args.chrome, True))
    else:
        with ThreadingHTTPServer(("127.0.0.1", 0), Fixtures) as server:
            threading.Thread(target=server.serve_forever, daemon=True).start()
            try:
                urls = [f"http://127.0.0.1:{server.server_port}{p}" for p in Fixtures.files]
                asyncio.run(compare(urls, args.chrome, False))
            finally:
                server.shutdown()


if __name__ == "__main__":
    main()
