"""Shared helpers for layout fixtures (contracts/openapi.yaml `Layout`). Standard library only.

Seat order: sections in array order, then row 1..n, then seat 1..rowSeats[row-1].
Seat id: "{sectionId}-{row}-{number}". Checksum: SHA-256 (hex) of the ids joined by "\n", no trailing newline.
"""

import hashlib
import json


def seat_ids(layout):
    """Seat ids of a layout, in seat order."""
    return [
        f"{s['id']}-{row}-{n}"
        for s in layout["sections"]
        for row, count in enumerate(s["rowSeats"], start=1)
        for n in range(1, count + 1)
    ]


def checksum(ids):
    return hashlib.sha256("\n".join(ids).encode("utf-8")).hexdigest()


def validate(layout):
    """Checks the cross-field rules a JSON schema cannot express. Raises ValueError."""
    tiers = {t["id"] for t in layout["tiers"]}
    seen = set()
    for s in layout["sections"]:
        if s["id"] in seen:
            raise ValueError(f"duplicate section id {s['id']}")
        seen.add(s["id"])
        if s["tier"] not in tiers:
            raise ValueError(f"section {s['id']} has unknown tier {s['tier']}")
        if s["geometry"]["kind"] not in ("grid", "arc"):
            raise ValueError(f"section {s['id']} has unknown geometry {s['geometry']['kind']}")
    ids = seat_ids(layout)
    if len(ids) != layout["seatCount"]:
        raise ValueError(f"seatCount {layout['seatCount']} != {len(ids)} seats")
    if len(set(ids)) != len(ids):
        raise ValueError("seat ids are not unique")
    b = layout["bounds"]
    if not (b["minX"] <= b["maxX"] and b["minY"] <= b["maxY"]):
        raise ValueError("invalid bounds")


def dumps(layout):
    """Stable, diff-friendly JSON: two-space indent, one section or gate per line, trailing newline."""
    lines = ["{"]
    keys = list(layout)
    for i, key in enumerate(keys):
        comma = "," if i < len(keys) - 1 else ""
        value = layout[key]
        if key in ("sections", "gates", "tiers"):
            items = [json.dumps(item, ensure_ascii=False, separators=(",", ":")) for item in value]
            body = ",\n".join(f"    {item}" for item in items)
            lines.append(f'  "{key}": [\n{body}\n  ]{comma}')
        else:
            lines.append(f'  "{key}": {json.dumps(value, ensure_ascii=False, separators=(",", ":"))}{comma}')
    lines.append("}")
    return "\n".join(lines) + "\n"
