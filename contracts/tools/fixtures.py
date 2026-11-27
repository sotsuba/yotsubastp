#!/usr/bin/env python3
"""Seat-order fixtures shared by the Rust backend and the Android client (contracts/fixtures/README.md).

Usage: fixtures.py write    regenerate the seat id lists and manifest.json from the *.layout.json files
       fixtures.py check    exit 1 if a layout, seat id list or manifest entry disagrees (also runs gen_stadium --check)
"""

import json
import sys
from pathlib import Path

import gen_stadium
import layoutlib

DIR = Path(__file__).resolve().parent.parent / "fixtures"
MANIFEST = DIR / "manifest.json"
# Seat id lists are committed only for small layouts; for large ones the count and checksum are enough.
ID_LIST_MAX = 1000


def entries():
    for path in sorted(DIR.glob("*.layout.json")):
        layout = json.loads(path.read_text(encoding="utf-8"))
        layoutlib.validate(layout)
        ids = layoutlib.seat_ids(layout)
        entry = {
            "layout": path.name,
            "venueId": layout["venueId"],
            "layoutVersion": layout["version"],
            "seatCount": len(ids),
            "firstSeat": ids[0],
            "lastSeat": ids[-1],
            "sha256": layoutlib.checksum(ids),
        }
        if len(ids) <= ID_LIST_MAX:
            entry["seatIds"] = path.name.replace(".layout.json", ".seats.txt")
        yield entry, ids


def manifest_text(items):
    return json.dumps({"layouts": items}, indent=2) + "\n"


def write():
    items = []
    for entry, ids in entries():
        if "seatIds" in entry:
            (DIR / entry["seatIds"]).write_text("\n".join(ids) + "\n", encoding="utf-8")
        items.append(entry)
        print(f"{entry['layout']}: {entry['seatCount']} seats, sha256 {entry['sha256']}")
    MANIFEST.write_text(manifest_text(items), encoding="utf-8")
    return 0


def check():
    failures = []
    items = []
    for entry, ids in entries():
        items.append(entry)
        if "seatIds" in entry:
            path = DIR / entry["seatIds"]
            if not path.exists() or path.read_text(encoding="utf-8") != "\n".join(ids) + "\n":
                failures.append(f"{entry['seatIds']} does not list the seats of {entry['layout']} in seat order")
    if not MANIFEST.exists() or MANIFEST.read_text(encoding="utf-8") != manifest_text(items):
        failures.append("manifest.json is stale")
    if gen_stadium.main_check() != 0:
        failures.append("stadium-40k.layout.json differs from gen_stadium.py")
    for f in failures:
        print(f, file=sys.stderr)
    if not failures:
        print(f"{len(items)} layouts OK")
    return 1 if failures else 0


if __name__ == "__main__":
    commands = {"write": write, "check": check}
    if sys.argv[1:2] and sys.argv[1] in commands and len(sys.argv) == 2:
        try:
            sys.exit(commands[sys.argv[1]]())
        except ValueError as e:
            print(f"invalid layout: {e}", file=sys.stderr)
            sys.exit(1)
    print(__doc__, file=sys.stderr)
    sys.exit(2)
