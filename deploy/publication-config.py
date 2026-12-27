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
    cmp_id = settings.get("cmp", "")
    analytics = settings.get("analytics", "")
    client = ads.get("client", "")
    enabled = ads.get("enabled") is True
    if analytics and not re.fullmatch(r"G-[A-Z0-9]+", analytics):
        parser.error("Invalid GA4 measurement ID")
    if client and not re.fullmatch(r"ca-pub-\d{16}", client):
        parser.error("Invalid AdSense client")
    if (analytics or enabled or cmp_id) and not re.fullmatch(
            r"[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}", cmp_id):
        parser.error("A Cookiebot domain group ID is required")
    if enabled and (not client or not slots):
        parser.error("Provide the approved AdSense client and at least one slot")
    if any(key not in ("recipe", "related") or not re.fullmatch(r"\d+", value)
           for key, value in slots.items()):
        parser.error("Invalid placement or slot ID")
    public = {"cmp": cmp_id, "analytics": analytics,
              "ads": {"enabled": enabled, "client": client, "slots": slots}}
    if client:
        publish(args.directory, "ads.txt", f"google.com, {client[3:]}, DIRECT, f08c47fec0942fa0")
    else:
        (args.directory / "ads.txt").unlink(missing_ok=True)
    publish(args.directory, "publication.json", json.dumps(public))


if __name__ == "__main__":
    main()
