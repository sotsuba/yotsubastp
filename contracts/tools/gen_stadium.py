#!/usr/bin/env python3
"""Generates contracts/fixtures/stadium-40k.layout.json: a closed bowl of ~40,000 seats (ADR 034 scale target).

Two tiers of arc sections around a pitch. Seats per row are computed here and stored in `rowSeats`, so clients never
redo this math: each row holds as many seats as fit along its arc at `seatGap` spacing.

Usage: gen_stadium.py            write the fixture
       gen_stadium.py --check    exit 1 if the committed fixture differs from what this script generates
"""

import math
import sys
from pathlib import Path

import layoutlib

OUT = Path(__file__).resolve().parent.parent / "fixtures" / "stadium-40k.layout.json"

CENTER = 4000.0
SEAT_GAP = 18.0  # along the arc; 18 units ≈ 0.5 m
ROW_GAP = 26.0
AISLE_DEG = 1.0  # angular gap between neighbouring sections
# tier id, name, section prefix, sections, first-row radius, rows
TIERS = [
    ("lower", "Lower", "L", 28, 2400.0, 26),
    ("upper", "Upper", "U", 36, 3260.0, 17),
]
PITCH_HALF = (1890.0, 1224.0)  # 105 m x 68 m at 36 units per metre
GATES = 8


def row_seats(span_deg, inner, rows):
    return [math.floor(math.radians(span_deg) * (inner + r * ROW_GAP) / SEAT_GAP) for r in range(rows)]


def sections():
    out = []
    for tier, _, prefix, count, inner, rows in TIERS:
        width = 360.0 / count
        for i in range(count):
            # Section 1 starts at the top (180°) and numbering runs clockwise on screen (decreasing angle).
            start = round(180.0 - (i + 1) * width + AISLE_DEG / 2, 3)
            end = round(180.0 - i * width - AISLE_DEG / 2, 3)
            sid = f"{prefix}{i + 1:02d}"
            out.append({
                "id": sid,
                "tier": tier,
                "label": sid,
                "rowSeats": row_seats(end - start, inner, rows),
                "geometry": {"kind": "arc", "startDeg": start, "endDeg": end, "innerRadius": inner, "rowGap": ROW_GAP, "seatGap": SEAT_GAP},
            })
    return out


def layout():
    secs = sections()
    outer = max(inner + (rows - 1) * ROW_GAP for _, _, _, _, inner, rows in TIERS)
    margin = outer + 200.0
    gate_radius = outer + 120.0
    gates = []
    for g in range(GATES):
        a = math.radians(180.0 - g * 360.0 / GATES)
        gates.append({"id": chr(ord("A") + g), "position": {"x": round(CENTER + gate_radius * math.sin(a), 2), "y": round(CENTER + gate_radius * math.cos(a), 2)}})
    result = {
        "venueId": "stadium-40k",
        "version": 1,
        "name": "Demo Stadium",
        "timezone": "Asia/Ho_Chi_Minh",
        "bounds": {"minX": CENTER - margin, "minY": CENTER - margin, "maxX": CENTER + margin, "maxY": CENTER + margin},
        "center": {"x": CENTER, "y": CENTER},
        "seatRadius": 7,
        "stage": {"rect": {"minX": CENTER - PITCH_HALF[0], "minY": CENTER - PITCH_HALF[1], "maxX": CENTER + PITCH_HALF[0], "maxY": CENTER + PITCH_HALF[1]}, "label": "PITCH"},
        "gates": gates,
        "tiers": [{"id": t[0], "name": t[1], "standing": False} for t in TIERS],
        "sections": secs,
        "seatCount": sum(sum(s["rowSeats"]) for s in secs),
    }
    layoutlib.validate(result)
    return result


def main_check():
    if not OUT.exists() or OUT.read_text(encoding="utf-8") != layoutlib.dumps(layout()):
        print(f"{OUT.name} differs from the generator output; run contracts/tools/gen_stadium.py", file=sys.stderr)
        return 1
    print(f"{OUT.name} matches the generator")
    return 0


def main():
    if sys.argv[1:] == ["--check"]:
        return main_check()
    if sys.argv[1:]:
        print(__doc__, file=sys.stderr)
        return 2
    result = layout()
    OUT.write_text(layoutlib.dumps(result), encoding="utf-8")
    print(f"wrote {OUT} ({result['seatCount']} seats)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
