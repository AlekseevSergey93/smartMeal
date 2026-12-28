"""Publish public identifiers only. No account credentials or private keys belong in this file."""
import argparse
import json
import os
from pathlib import Path
import re
import tempfile


def publish(directory, name, data):
    with tempfile.NamedTemporaryFile(mode="w", dir=directory, delete=False) as target:
        target.write(data + "\n")
        os.fchmod(target.fileno(), 0o644)
    os.replace(target.name, directory / name)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("settings", type=Path)
    parser.add_argument("--directory", type=Path, default=Path("data/publication"))
    args = parser.parse_args()
    settings = json.loads(args.settings.read_text())
    ads = settings.get("ads", {})
    slots = ads.get("slots", {})
    cmp = settings.get("cmp", "")
    analytics = settings.get("analytics", "")
    client = ads.get("client", "")
    enabled = ads.get("enabled") is True
    if not isinstance(analytics, str) or (analytics and not re.fullmatch(r"G-[A-Z0-9]+", analytics)):
        parser.error("Invalid GA4 measurement ID")
    if not isinstance(client, str) or (client and not re.fullmatch(r"ca-pub-\d{16}", client)):
        parser.error("Invalid AdSense client")
    if cmp not in ("", "local", "google"):
        parser.error("Use an empty cmp to disable tracking, local for analytics, or google for Privacy & messaging")
    if enabled and cmp != "google":
        parser.error("Ad slots require Google CMP, separate from the local analytics choice")
    if enabled and (not client or not slots):
        parser.error("Provide the approved AdSense client and at least one slot")
    if not isinstance(slots, dict) or any(
            key not in ("recipe", "related") or not isinstance(value, str) or not re.fullmatch(r"\d+", value)
            for key, value in slots.items()):
        parser.error("Invalid placement or slot ID")
    public = {"cmp": cmp, "analytics": analytics if cmp else "",
              "ads": {"enabled": enabled, "client": client, "slots": slots}}
    if client:
        publish(args.directory, "ads.txt", f"google.com, {client[3:]}, DIRECT, f08c47fec0942fa0")
    else:
        (args.directory / "ads.txt").unlink(missing_ok=True)
    publish(args.directory, "publication.json", json.dumps(public))


if __name__ == "__main__":
    main()
