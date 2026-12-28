"""Verify a staged release before switching the public symlink. No network access."""
import argparse
from collections import Counter
import json
import os
from pathlib import Path
import re
import shutil
import xml.etree.ElementTree as ET

from select_publication import RECIPE, published


NS = "{http://www.sitemaps.org/schemas/sitemap/0.9}"
LIMIT = 50 * 1024 * 1024
ALTERNATE = re.compile(r'<link rel="alternate" hrefLang="([a-z]{2})" href="([^"]+)"', re.I)
LINK = re.compile(r'<a [^>]*?href="(/[a-z]{2}/[^"]+)"')
NOINDEX = re.compile(r'<meta\s+[^>]*name="(?:robots|googlebot)"[^>]*\bnoindex\b', re.I)


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def locations(file, tag, child, base):
    require(0 < file.stat().st_size <= LIMIT, file)
    tree = ET.parse(file).getroot()
    require(tree.tag == NS + tag and 0 < len(tree) <= 50000, file)
    for entry in tree:
        url = entry.findtext(NS + "loc") or ""
        require(entry.tag == NS + child and url.startswith(base + "/"), url)
        yield url[len(base):]


def audit(root, base, expected):
    require(f"Sitemap: {base}/sitemap.xml" in (root / "robots.txt").read_text().splitlines(), "robots.txt")
    require((root / "sitemap.xml").read_bytes() == (root / "roadmax.xml").read_bytes(), "index mismatch")
    pages = set()
    counts = Counter()
    recipes = {}
    for feed in locations(root / "sitemap.xml", "sitemapindex", "sitemap", base):
        match = re.fullmatch(r"/sitemap-(recipes|catalog)-([a-z]{2})-([1-9][0-9]*)\.xml", feed)
        require(match and feed not in counts, feed)
        for path in locations(root / feed[1:], "urlset", "url", base):
            require(re.fullmatch(r"/[a-z]{2}/[a-z0-9_/-]+", path) and path not in pages, path)
            require(path[1:3] == match[2], path)
            recipe = RECIPE.fullmatch(path)
            require(bool(recipe) == (match[1] == "recipes"), path)
            if recipe:
                lang, uid = recipe.groups()
                versions = recipes.setdefault(uid, {})
                require(lang not in versions, path)
                versions[lang] = path
            counts[feed] += 1
            pages.add(path)
        require(counts[feed] <= 30000, feed)
    require(set(json.loads((root / "hashes.json").read_text())) == pages, "Page manifest mismatch")
    require(len(list(root.rglob("*.html"))) == len(pages), "HTML count mismatch")
    if expected:
        require(len(recipes) == expected, f"Expected {expected} recipes, found {len(recipes)}")
        require(all({"ru", "en"} <= v.keys() for v in recipes.values()), "Missing RU/EN version")
    linked = set()
    for path in sorted(pages):
        doc = (root / (path[1:] + ".html")).read_text()
        require(f'<html lang="{path[1:3]}">' in doc, path)
        require(doc.count('rel="canonical"') == 1 and f'rel="canonical" href="{base}{path}"' in doc, path)
        require(not NOINDEX.search(doc), path)
        if path.endswith("/privacy"):
            require("<script" not in doc and "mailto:" in doc, path)
        for href in LINK.findall(doc):
            require(href in pages, f"{path} links to missing {href}")
            if not RECIPE.fullmatch(path):
                linked.add(href)
        recipe = RECIPE.fullmatch(path)
        if recipe:
            lang, uid = recipe.groups()
            require(json.loads((root / "published" / lang / (uid + ".json")).read_text()) == path, path)
            require(dict(ALTERNATE.findall(doc)) == {k: base + v for k, v in recipes[uid].items()}, path)
            data = json.loads(doc.split('<script type="application/ld+json">', 1)[1].split('</script>', 1)[0])
            require(data["@type"] == "Recipe" and data["name"].strip() and data["recipeIngredient"]
                    and data["recipeInstructions"] and data["image"][0].startswith(base + "/media/"), path)
            require(f'data-recipe="{uid}"' in doc and f'property="og:image" content="{data["image"][0]}"' in doc, path)
    require(all(p in linked for versions in recipes.values() for p in versions.values()), "Unlinked recipe")
    print(json.dumps(dict(recipes=len(recipes), pages=len(pages), feeds=counts), sort_keys=True))


def activate(root):
    """Caller holds operation.lock. Keep one previous release for rollback."""
    parent = root.parent
    current, previous = parent / "current", parent / "previous"

    def release(name):
        require(re.fullmatch(r"release-[0-9a-f-]{36}", name), name)
        path = parent / name
        require(path.is_dir() and not path.is_symlink(), path)
        return path

    def switch(target, link):
        temporary = parent / (".switch-" + root.name)
        temporary.symlink_to(target.name)
        os.replace(temporary, link)

    require(root == release(root.name), root)
    old = release(os.readlink(current)) if current.is_symlink() else None
    obsolete = release(os.readlink(previous)) if previous.is_symlink() else None
    require(not (parent / "paused").is_symlink() and not (parent / "paused").exists(), "Publication paused")
    require(root not in (old, obsolete), "Expected a new release")
    if old:
        before = published(current)
        after = published(root)
        require(all(langs <= after.get(uid, set()) for uid, langs in before.items()), "Lost recipe versions")
        paths = json.loads((root / "hashes.json").read_text())
        for path in json.loads((current / "hashes.json").read_text()):
            require(not RECIPE.fullmatch(path) or path in paths, f"Lost URL {path}")
        switch(old, previous)
    switch(root, current)
    if old and obsolete and obsolete != old:
        try:
            shutil.rmtree(obsolete)
        except OSError as exc:
            print(f"Could not remove obsolete release {obsolete}: {exc}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path)
    parser.add_argument("base")
    parser.add_argument("expected", type=int)
    parser.add_argument("--activate", action="store_true")
    args = parser.parse_args()
    audit(args.root, args.base, args.expected)
    if args.activate:
        activate(args.root)
