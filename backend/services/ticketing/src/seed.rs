//! Dev/demo dataset (T3.1.4): Sky Arena (layout from the shared fixture) and its events, with dates relative
//! to the first run. Run by the `seed` binary as `ticketing_app`, in dev/demo only (never in production).
//!
//! Idempotent: everything runs in one transaction, and an event that already exists is left as it is, so a
//! second run changes nothing (dates keep the first run's "now"). Prices go through `resolve_categories`,
//! the same path as the admin import (P04).

use serde_json::Value;
use sqlx::{Connection, PgConnection};

pub type Error = Box<dyn std::error::Error + Send + Sync>;

pub const VENUE_ID: &str = "sky-arena";
pub const LAYOUT_VERSION: i32 = 1;
const PRICE_VERSION: i32 = 1;
/// Doors open and sales close this long before the show (PoC `doorsOpenMinutes`).
const DOORS_BEFORE_START: &str = "2 hours";

struct Category {
    id: &'static str,
    name: &'static str,
    color: &'static str,
    price_vnd: i64,
    note: Option<&'static str>,
}

/// Category index, section ids, optional row range, optional seat range.
type Rule = (
    usize,
    &'static [&'static str],
    Option<(i32, i32)>,
    Option<(i32, i32)>,
);

struct Pricing {
    categories: &'static [Category],
    rules: &'static [Rule],
    /// Organizer hold-backs (sound desk, camera), `BLOCKED` before the sale.
    blocked: &'static [&'static str],
}

struct Event {
    id: &'static str,
    title: &'static str,
    subtitle: &'static str,
    description: &'static str,
    genre: &'static str,
    colors: &'static [&'static str],
    status: &'static str,
    /// Show starts this many days after the first seed run, at `start_minute` local time.
    start_day: i32,
    start_minute: i32,
    /// Sale opens this many days from the first run (negative: already open).
    sale_open_day: i32,
    purchase_limit: i16,
    sale_mode: &'static str,
    /// `None` keeps the event DRAFT and unpriced.
    pricing: Option<&'static Pricing>,
}

const FLOOR: &[&str] = &["FL-A", "FL-B", "FL-C"];
const LOWER: &[&str] = &["101", "102", "103", "104", "105", "106", "107"];
const UPPER: &[&str] = &[
    "201", "202", "203", "204", "205", "206", "207", "208", "209",
];
const UPPER_CENTER: &[&str] = &["202", "203", "204", "205", "206", "207", "208"];
const UPPER_SIDES: &[&str] = &["201", "209"];

/// Concert: standing floor, a VIP seat range, a front-row band, then lower and upper.
const CONCERT: Pricing = Pricing {
    categories: &[
        Category {
            id: "0194d000-0000-7000-8000-0000000c0001",
            name: "VIP",
            color: "#C9A227",
            price_vnd: 3_000_000,
            note: Some("Hàng đầu, chính diện sân khấu"),
        },
        Category {
            id: "0194d000-0000-7000-8000-0000000c0002",
            name: "Floor (đứng)",
            color: "#D81B60",
            price_vnd: 1_500_000,
            note: None,
        },
        Category {
            id: "0194d000-0000-7000-8000-0000000c0003",
            name: "Lower hàng 1",
            color: "#3B4BC8",
            price_vnd: 1_200_000,
            note: None,
        },
        Category {
            id: "0194d000-0000-7000-8000-0000000c0004",
            name: "Lower",
            color: "#5C6BC0",
            price_vnd: 900_000,
            note: None,
        },
        Category {
            id: "0194d000-0000-7000-8000-0000000c0005",
            name: "Upper",
            color: "#26A69A",
            price_vnd: 500_000,
            note: None,
        },
    ],
    rules: &[
        (0, &["104"], Some((1, 1)), Some((2, 4))),
        (1, FLOOR, None, None),
        (2, LOWER, Some((1, 1)), None),
        (3, LOWER, None, None),
        (4, UPPER, None, None),
    ],
    blocked: &["FL-B-3-3", "FL-B-3-4", "104-3-1"],
};

/// Seated show: premium floor, lower, upper, cheaper upper sides with a restricted view.
const SEATED: Pricing = Pricing {
    categories: &[
        Category {
            id: "0194d000-0000-7000-8000-0000000c0011",
            name: "Premium",
            color: "#0D47A1",
            price_vnd: 1_800_000,
            note: None,
        },
        Category {
            id: "0194d000-0000-7000-8000-0000000c0012",
            name: "Lower",
            color: "#1E88E5",
            price_vnd: 900_000,
            note: None,
        },
        Category {
            id: "0194d000-0000-7000-8000-0000000c0013",
            name: "Upper",
            color: "#90CAF9",
            price_vnd: 450_000,
            note: None,
        },
        Category {
            id: "0194d000-0000-7000-8000-0000000c0014",
            name: "Upper góc",
            color: "#B0BEC5",
            price_vnd: 300_000,
            note: Some("Tầm nhìn bị che một phần"),
        },
    ],
    rules: &[
        (0, FLOOR, None, None),
        (1, LOWER, None, None),
        (2, UPPER_CENTER, None, None),
        (3, UPPER_SIDES, None, None),
    ],
    blocked: &["104-3-3"],
};

/// Events from the PoC catalog (`android/app/src/main/assets/data.json`) that use Sky Arena, plus one DRAFT.
const EVENTS: &[Event] = &[
    Event {
        id: "0194d000-0000-7000-8000-000000000001",
        title: "Sóng Âm Live 2026",
        subtitle: "Đêm nhạc pop – rock cuối năm",
        description: "Một đêm nhạc ngoài trời với 12 nghệ sĩ, sân khấu 360° và màn pháo hoa kết thúc.",
        genre: "concert",
        colors: &["#3B4BC8", "#D81B60"],
        status: "ON_SALE",
        start_day: 21,
        start_minute: 19 * 60 + 30,
        sale_open_day: -3,
        purchase_limit: 1,
        sale_mode: "HIGH_DEMAND",
        pricing: Some(&CONCERT),
    },
    Event {
        id: "0194d000-0000-7000-8000-000000000002",
        title: "Giao hưởng Mùa Đông",
        subtitle: "Dàn nhạc giao hưởng & hợp xướng",
        description: "Chương trình hòa nhạc Giáng sinh với các tác phẩm cổ điển và bản phối mới.",
        genre: "theatre",
        colors: &["#0D47A1", "#90CAF9"],
        status: "ON_SALE",
        start_day: 26,
        start_minute: 20 * 60,
        sale_open_day: -10,
        purchase_limit: 4,
        sale_mode: "NORMAL",
        pricing: Some(&SEATED),
    },
    Event {
        id: "0194d000-0000-7000-8000-000000000003",
        title: "Neon Pulse Festival",
        subtitle: "EDM · 2 sân khấu · 8 DJ",
        description: "Lễ hội nhạc điện tử với hệ thống ánh sáng laser và sân khấu chính hình bán nguyệt.",
        genre: "concert",
        colors: &["#6A1B9A", "#00ACC1"],
        status: "PUBLISHED",
        start_day: 42,
        start_minute: 18 * 60,
        sale_open_day: 7,
        purchase_limit: 1,
        sale_mode: "HIGH_DEMAND",
        pricing: Some(&CONCERT),
    },
    Event {
        id: "0194d000-0000-7000-8000-000000000004",
        title: "Chung kết Esports Cup",
        subtitle: "Bo5 · Tường thuật trực tiếp",
        description: "Trận chung kết giữa hai đội mạnh nhất mùa giải, kèm khu trải nghiệm thiết bị.",
        genre: "esports",
        colors: &["#1B5E20", "#C6FF00"],
        status: "ON_SALE",
        start_day: 56,
        start_minute: 14 * 60,
        sale_open_day: -1,
        purchase_limit: 4,
        sale_mode: "NORMAL",
        pricing: Some(&SEATED),
    },
    Event {
        id: "0194d000-0000-7000-8000-000000000005",
        title: "Sự kiện nháp",
        subtitle: "Chưa công bố",
        description: "Sự kiện DRAFT: người mua không thấy (404).",
        genre: "concert",
        colors: &[],
        status: "DRAFT",
        start_day: 90,
        start_minute: 19 * 60,
        sale_open_day: 60,
        purchase_limit: 2,
        sale_mode: "NORMAL",
        pricing: None,
    },
];

/// What a run created; all zero on a repeated run.
#[derive(Debug, Default, PartialEq, Eq)]
pub struct Summary {
    pub layouts: u64,
    pub events: u64,
}

/// Seeds Sky Arena from `layout` (the `contracts/fixtures/sky-arena.layout.json` document).
pub async fn run(conn: &mut PgConnection, layout: &Value) -> Result<Summary, Error> {
    if layout["venueId"] != VENUE_ID || layout["version"] != LAYOUT_VERSION {
        return Err(format!("expected the {VENUE_ID} layout version {LAYOUT_VERSION}").into());
    }
    let mut tx = conn.begin().await?;
    let mut summary = Summary::default();

    sqlx::query(
        "INSERT INTO venue (id, name, city, timezone) VALUES ($1, $2, 'TP.HCM', $3) ON CONFLICT (id) DO NOTHING",
    )
    .bind(VENUE_ID)
    .bind(layout["name"].as_str())
    .bind(layout["timezone"].as_str())
    .execute(&mut *tx)
    .await?;
    summary.layouts = sqlx::query(
        "INSERT INTO layout (venue_id, version, spec) VALUES ($1, $2, $3) ON CONFLICT (venue_id, version) DO NOTHING",
    )
    .bind(VENUE_ID)
    .bind(LAYOUT_VERSION)
    .bind(layout)
    .execute(&mut *tx)
    .await?
    .rows_affected();
    let same: bool =
        sqlx::query_scalar("SELECT spec = $3 FROM layout WHERE venue_id = $1 AND version = $2")
            .bind(VENUE_ID)
            .bind(LAYOUT_VERSION)
            .bind(layout)
            .fetch_one(&mut *tx)
            .await?;
    if !same {
        return Err(format!(
            "stored layout {VENUE_ID}/{LAYOUT_VERSION} differs from the fixture; layouts are immutable, \
             publish a new version instead"
        )
        .into());
    }

    for event in EVENTS {
        if insert_event(&mut tx, event).await? {
            summary.events += 1;
        }
    }
    tx.commit().await?;
    Ok(summary)
}

/// Inserts, prices and opens `event`; returns false (and changes nothing) if it already exists.
async fn insert_event(tx: &mut PgConnection, e: &Event) -> Result<bool, Error> {
    let inserted = sqlx::query(
        "INSERT INTO event (id, venue_id, layout_version, title, subtitle, description, genre, colors, status,
                            starts_at, doors_open_at, sale_opens_at, sale_closes_at, purchase_limit, sale_mode)
         SELECT $1::uuid, v.id, $3, $4, $5, $6, $7, $8, 'DRAFT', s.at, s.at - $12::interval,
                now() + make_interval(days => $11), s.at - $12::interval, $13, $14
         FROM venue v
         CROSS JOIN LATERAL (SELECT (date_trunc('day', now() AT TIME ZONE v.timezone)
                                     + make_interval(days => $9, mins => $10)) AT TIME ZONE v.timezone AS at) s
         WHERE v.id = $2
         ON CONFLICT (id) DO NOTHING",
    )
    .bind(e.id)
    .bind(VENUE_ID)
    .bind(LAYOUT_VERSION)
    .bind(e.title)
    .bind(e.subtitle)
    .bind(e.description)
    .bind(e.genre)
    .bind(e.colors)
    .bind(e.start_day)
    .bind(e.start_minute)
    .bind(e.sale_open_day)
    .bind(DOORS_BEFORE_START)
    .bind(e.purchase_limit)
    .bind(e.sale_mode)
    .execute(&mut *tx)
    .await?
    .rows_affected();
    if inserted == 0 {
        return Ok(false);
    }
    let Some(pricing) = e.pricing else {
        return Ok(true);
    };

    sqlx::query("INSERT INTO price_version (event_id, version) VALUES ($1::uuid, $2)")
        .bind(e.id)
        .bind(PRICE_VERSION)
        .execute(&mut *tx)
        .await?;
    for (position, c) in pricing.categories.iter().enumerate() {
        sqlx::query(
            "INSERT INTO price_category (event_id, price_version, id, position, name, color, price_vnd, note)
             VALUES ($1::uuid, $2, $3::uuid, $4, $5, $6, $7, $8)",
        )
        .bind(e.id)
        .bind(PRICE_VERSION)
        .bind(c.id)
        .bind(i16::try_from(position)?)
        .bind(c.name)
        .bind(c.color)
        .bind(c.price_vnd)
        .bind(c.note)
        .execute(&mut *tx)
        .await?;
    }
    for &(category, sections, rows, seats) in pricing.rules {
        sqlx::query(
            "INSERT INTO price_rule (event_id, price_version, category_id, section_id, row_from, row_to,
                                     seat_from, seat_to)
             SELECT $1::uuid, $2, $3::uuid, section, $5, $6, $7, $8 FROM unnest($4::text[]) AS section",
        )
        .bind(e.id)
        .bind(PRICE_VERSION)
        .bind(pricing.categories[category].id)
        .bind(sections)
        .bind(rows.map(|r| r.0))
        .bind(rows.map(|r| r.1))
        .bind(seats.map(|s| s.0))
        .bind(seats.map(|s| s.1))
        .execute(&mut *tx)
        .await?;
    }
    sqlx::query("SELECT resolve_categories($1::uuid, $2)")
        .bind(e.id)
        .bind(PRICE_VERSION)
        .execute(&mut *tx)
        .await?;

    let blocked = sqlx::query(
        "UPDATE event_seat SET status = 'BLOCKED', version = version + 1
         WHERE event_id = $1::uuid AND seat_id = ANY($2) AND status = 'AVAILABLE'",
    )
    .bind(e.id)
    .bind(pricing.blocked)
    .execute(&mut *tx)
    .await?
    .rows_affected();
    if blocked != pricing.blocked.len() as u64 {
        return Err(format!(
            "{}: unknown seat in the blocked list {:?}",
            e.title, pricing.blocked
        )
        .into());
    }
    sqlx::query("UPDATE event SET status = $2 WHERE id = $1::uuid")
        .bind(e.id)
        .bind(e.status)
        .execute(&mut *tx)
        .await?;
    Ok(true)
}
