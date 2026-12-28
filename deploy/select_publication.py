"""Build a stable, exact-size JSONL snapshot without loading the recipe texts into memory."""
import argparse
import json
import os
from pathlib import Path
import re
import tempfile


UUID = r"[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}"
RECIPE = re.compile(r"/([a-z]{2})/recipes/[a-z0-9-]+-(" + UUID + r")")


def published(current):
    if not current.exists() and not current.is_symlink():
        return {}
    paths = json.loads((current / "hashes.json").read_text())
    keep = {}
    for path in paths:
        match = RECIPE.fullmatch(path)
        if match:
            lang, uid = match.groups()
            keep.setdefault(uid, set()).add(lang)
    if not keep and not (current / "privacy-only").is_file():
        raise ValueError("Current release has no recipe history")
    return keep


def select(source, destination, current, limit, excluded=()):
    if limit < 0:
        raise ValueError("Expected a non-negative total")
    keep = published(current)
    positions = {}
    with source.open("rb") as stream:
        while True:
            offset = stream.tell()
            line = stream.readline()
            if not line:
                break
            row = json.loads(line)
            uid, lang = row["id"], row["locale"]
            if uid in excluded:
                continue
            if not re.fullmatch(UUID, uid) or not re.fullmatch("[a-z]{2}", lang):
                raise ValueError("Invalid snapshot key")
            versions = positions.setdefault(uid, {})
            if lang in versions:
                raise ValueError(f"Duplicate version {uid} {lang}")
            versions[lang] = offset
        if limit:
            positions = {uid: versions for uid, versions in positions.items()
                         if {"ru", "en"} <= versions.keys()}
        lost = [uid for uid, langs in keep.items() if not langs <= positions.get(uid, {}).keys()]
        if lost:
            raise ValueError(f"Would drop versions of {len(lost)} published recipes, first {lost[0]}")
        if limit and limit < len(keep):
            raise ValueError(f"Cannot shrink {len(keep)} published recipes to {limit}")
        if not positions or len(positions) < limit:
            raise ValueError(f"Only {len(positions)} available for a target of {limit}")
        # Preserve the order of the first release, even when a new UUID sorts before it.
        ids = list(keep) + sorted(positions.keys() - keep.keys())
        ids = ids[:limit] if limit else ids
        target = tempfile.NamedTemporaryFile(dir=destination.parent, delete=False)
        try:
            with target:
                for uid in ids:
                    for offset in positions[uid].values():
                        stream.seek(offset)
                        target.write(stream.readline().rstrip(b"\r\n") + b"\n")
            os.replace(target.name, destination)
        finally:
            Path(target.name).unlink(missing_ok=True)
    print(f"Eligible {len(positions)}, retained {len(keep)}, selected {len(ids)} recipes")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("destination", type=Path)
    parser.add_argument("current", type=Path)
    parser.add_argument("limit", type=int)
    parser.add_argument("--exclude", type=Path, help="One UUID per line, outside the document root")
    args = parser.parse_args()
    exclusions = set(args.exclude.read_text().split()) if args.exclude else set()
    if any(not re.fullmatch(UUID, uid) for uid in exclusions):
        parser.error("Invalid exclusion UUID")
    select(args.source, args.destination, args.current, args.limit, exclusions)
