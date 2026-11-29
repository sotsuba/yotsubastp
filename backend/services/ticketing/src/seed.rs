//! Dev/demo dataset (T3.1.4, T3.1.5): one JSON file per venue in `seed/` (categories, price rules, blocked
//! seats, events with dates relative to the first run), each naming its layout in `contracts/fixtures/`.
//! Run by the `seed` binary as `ticketing_app`, in dev/demo only (never in production).
//!
//! Idempotent: everything runs in one transaction, and an event that already exists is left as it is, so a
//! second run changes nothing (dates keep the first run's "now"). Prices go through `resolve_categories`,
//! the same path as the admin import (P04).

use serde::Deserialize;
use serde_json::Value;
use sqlx::{Connection, PgConnection};
use std::collections::BTreeMap;
use std::path::Path;

pub type Error = Box<dyn std::error::Error + Send + Sync>;

const PRICE_VERSION: i32 = 1;
/// Doors open and sales close this long before the show (PoC `doorsOpenMinutes`).
const DOORS_BEFORE_START: &str = "2 hours";

/// One venue's dataset file.
#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct Dataset {
    pub venue: Venue,
    /// Price plans by name, shared by the events that name them.
    pub pricings: BTreeMap<String, Pricing>,
    pub events: Vec<Event>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct Venue {
    pub id: String,
    pub layout_version: i32,
    /// File name in the fixtures directory.
    pub layout_file: String,
    pub city: String,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct Pricing {
    pub categories: Vec<Category>,
    pub rules: Vec<Rule>,
    /// Organizer hold-backs (sound desk, camera), `BLOCKED` before the sale.
    pub blocked: Vec<String>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct Category {
    pub id: String,
    pub name: String,
    pub color: String,
    pub price_vnd: i64,
    pub note: Option<String>,
}

/// Seats of `sections`, optionally narrowed to a row range and a seat range (inclusive); the most specific
/// rule wins (DOMAIN.md).
#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct Rule {
    /// Category name, unique within the pricing.
    pub category: String,
    pub sections: Vec<String>,
    pub rows: Option<(i32, i32)>,
    pub seats: Option<(i32, i32)>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct Event {
    pub id: String,
    pub title: String,
    pub subtitle: String,
    pub description: String,
    pub genre: String,
    pub colors: Vec<String>,
    pub status: String,
    /// Show starts this many days after the first seed run, at `start_time` (`HH:MM`) venue time.
    pub start_day: i32,
    pub start_time: String,
    /// The show ends this long after it starts; account deletion is blocked until then (ADR 051).
    pub duration_minutes: i32,
    /// Sale opens this many days from the first run (negative: already open).
    pub sale_open_day: i32,
    pub purchase_limit: i16,
    pub sale_mode: String,
    /// Name in `pricings`; `None` keeps the event DRAFT and unpriced.
    pub pricing: Option<String>,
}

/// A dataset with its layout document.
pub struct Seed {
    pub dataset: Dataset,
    pub layout: Value,
}

impl Dataset {
    /// Checks the references inside the file: event → pricing, rule → category (by unique name).
    fn validate(&self) -> Result<(), Error> {
        for (name, pricing) in &self.pricings {
            for c in &pricing.categories {
                if pricing
                    .categories
                    .iter()
                    .filter(|o| o.name == c.name)
                    .count()
                    > 1
                {
                    return Err(
                        format!("pricing {name}: duplicate category name {:?}", c.name).into(),
                    );
                }
            }
            for r in &pricing.rules {
                if !pricing.categories.iter().any(|c| c.name == r.category) {
                    return Err(format!(
                        "pricing {name}: rule names unknown category {:?}",
                        r.category
                    )
                    .into());
                }
            }
        }
        for e in &self.events {
            if let Some(p) = &e.pricing
                && !self.pricings.contains_key(p)
            {
                return Err(format!("event {}: unknown pricing {p:?}", e.title).into());
            }
        }
        Ok(())
    }
}

/// Loads every `*.json` dataset in `seed_dir` (in file name order) with the layout it names in `fixtures_dir`.
pub fn load(seed_dir: &Path, fixtures_dir: &Path) -> Result<Vec<Seed>, Error> {
    let read =
        |path: &Path| std::fs::read_to_string(path).map_err(|e| format!("{}: {e}", path.display()));
    let mut paths: Vec<_> = std::fs::read_dir(seed_dir)
        .map_err(|e| format!("{}: {e}", seed_dir.display()))?
        .map(|entry| entry.map(|e| e.path()))
        .collect::<Result<_, _>>()?;
    paths.retain(|p| p.extension().is_some_and(|x| x == "json"));
    paths.sort();
    let mut seeds = Vec::new();
    for path in paths {
        let dataset: Dataset =
            serde_json::from_str(&read(&path)?).map_err(|e| format!("{}: {e}", path.display()))?;
        dataset
            .validate()
            .map_err(|e| format!("{}: {e}", path.display()))?;
        let layout = serde_json::from_str(&read(&fixtures_dir.join(&dataset.venue.layout_file))?)?;
        seeds.push(Seed { dataset, layout });
    }
    Ok(seeds)
}

/// What a run created; all zero on a repeated run.
#[derive(Debug, Default, PartialEq, Eq)]
pub struct Summary {
    pub layouts: u64,
    pub events: u64,
}

/// Seeds every venue in `seeds` with its events, in one transaction.
pub async fn run(conn: &mut PgConnection, seeds: &[Seed]) -> Result<Summary, Error> {
    let mut tx = conn.begin().await?;
    let mut summary = Summary::default();
    for seed in seeds {
        let venue = &seed.dataset.venue;
        if seed.layout["venueId"] != venue.id.as_str()
            || seed.layout["version"] != venue.layout_version
        {
            return Err(format!(
                "{}: expected layout {}/{}",
                venue.layout_file, venue.id, venue.layout_version
            )
            .into());
        }
        summary.layouts += insert_layout(&mut tx, venue, &seed.layout).await?;
        for event in &seed.dataset.events {
            let pricing = event.pricing.as_ref().map(|p| &seed.dataset.pricings[p]);
            if insert_event(&mut tx, venue, event, pricing).await? {
                summary.events += 1;
            }
        }
    }
    tx.commit().await?;
    Ok(summary)
}

/// Inserts the venue and its layout; returns 0 if they exist (and refuses a stored layout that differs).
async fn insert_layout(tx: &mut PgConnection, venue: &Venue, layout: &Value) -> Result<u64, Error> {
    sqlx::query(
        "INSERT INTO venue (id, name, city, timezone) VALUES ($1, $2, $3, $4) ON CONFLICT (id) DO NOTHING",
    )
    .bind(&venue.id)
    .bind(layout["name"].as_str())
    .bind(&venue.city)
    .bind(layout["timezone"].as_str())
    .execute(&mut *tx)
    .await?;
    let inserted = sqlx::query(
        "INSERT INTO layout (venue_id, version, spec) VALUES ($1, $2, $3) ON CONFLICT (venue_id, version) DO NOTHING",
    )
    .bind(&venue.id)
    .bind(venue.layout_version)
    .bind(layout)
    .execute(&mut *tx)
    .await?
    .rows_affected();
    let same: bool =
        sqlx::query_scalar("SELECT spec = $3 FROM layout WHERE venue_id = $1 AND version = $2")
            .bind(&venue.id)
            .bind(venue.layout_version)
            .bind(layout)
            .fetch_one(&mut *tx)
            .await?;
    if !same {
        return Err(format!(
            "stored layout {}/{} differs from the fixture; layouts are immutable, publish a new version instead",
            venue.id, venue.layout_version
        )
        .into());
    }
    Ok(inserted)
}

const INSERT_EVENT: &str = "INSERT INTO event (id, venue_id, layout_version, title, subtitle, description, genre, colors, status,
                            starts_at, ends_at, doors_open_at, sale_opens_at, sale_closes_at, purchase_limit, sale_mode)
         SELECT $1::uuid, v.id, $3, $4, $5, $6, $7, $8, 'DRAFT', s.at, s.at + make_interval(mins => $15),
                s.at - $12::interval, now() + make_interval(days => $11), s.at - $12::interval, $13, $14
         FROM venue v
         CROSS JOIN LATERAL (SELECT (date_trunc('day', now() AT TIME ZONE v.timezone)
                                     + make_interval(days => $9) + $10::time) AT TIME ZONE v.timezone AS at) s
         WHERE v.id = $2
         ON CONFLICT (id) DO NOTHING";
const INSERT_EVENT_LEGACY: &str = "INSERT INTO event (id, venue_id, layout_version, title, subtitle, description, genre, colors, status,
                            starts_at, doors_open_at, sale_opens_at, sale_closes_at, purchase_limit, sale_mode)
         SELECT $1::uuid, v.id, $3, $4, $5, $6, $7, $8, 'DRAFT', s.at, s.at - $12::interval,
                now() + make_interval(days => $11), s.at - $12::interval, $13, $14
         FROM venue v
         CROSS JOIN LATERAL (SELECT (date_trunc('day', now() AT TIME ZONE v.timezone)
                                     + make_interval(days => $9) + $10::time) AT TIME ZONE v.timezone AS at) s
         WHERE v.id = $2
         ON CONFLICT (id) DO NOTHING";

/// Inserts, prices and opens `e`; returns false (and changes nothing) if it already exists.
async fn insert_event(
    tx: &mut PgConnection,
    venue: &Venue,
    e: &Event,
    pricing: Option<&Pricing>,
) -> Result<bool, Error> {
    // Before migration 0010 there is no `ends_at`; the P03 upgrade test seeds that older schema.
    let has_end: bool = sqlx::query_scalar(
        "SELECT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = current_schema() AND table_name = 'event' AND column_name = 'ends_at')",
    )
    .fetch_one(&mut *tx)
    .await?;
    let sql = if has_end {
        INSERT_EVENT
    } else {
        INSERT_EVENT_LEGACY
    };
    let mut insert = sqlx::query(sql)
        .bind(&e.id)
        .bind(&venue.id)
        .bind(venue.layout_version)
        .bind(&e.title)
        .bind(&e.subtitle)
        .bind(&e.description)
        .bind(&e.genre)
        .bind(&e.colors)
        .bind(e.start_day)
        .bind(&e.start_time)
        .bind(e.sale_open_day)
        .bind(DOORS_BEFORE_START)
        .bind(e.purchase_limit)
        .bind(&e.sale_mode);
    if has_end {
        insert = insert.bind(e.duration_minutes);
    }
    let inserted = insert.execute(&mut *tx).await?.rows_affected();
    if inserted == 0 {
        return Ok(false);
    }
    let Some(pricing) = pricing else {
        return Ok(true);
    };

    sqlx::query("INSERT INTO price_version (event_id, version) VALUES ($1::uuid, $2)")
        .bind(&e.id)
        .bind(PRICE_VERSION)
        .execute(&mut *tx)
        .await?;
    for (position, c) in pricing.categories.iter().enumerate() {
        sqlx::query(
            "INSERT INTO price_category (event_id, price_version, id, position, name, color, price_vnd, note)
             VALUES ($1::uuid, $2, $3::uuid, $4, $5, $6, $7, $8)",
        )
        .bind(&e.id)
        .bind(PRICE_VERSION)
        .bind(&c.id)
        .bind(i16::try_from(position)?)
        .bind(&c.name)
        .bind(&c.color)
        .bind(c.price_vnd)
        .bind(&c.note)
        .execute(&mut *tx)
        .await?;
    }
    for r in &pricing.rules {
        // `validate` guarantees the name resolves.
        let category = pricing
            .categories
            .iter()
            .find(|c| c.name == r.category)
            .map(|c| &c.id);
        sqlx::query(
            "INSERT INTO price_rule (event_id, price_version, category_id, section_id, row_from, row_to,
                                     seat_from, seat_to)
             SELECT $1::uuid, $2, $3::uuid, section, $5, $6, $7, $8 FROM unnest($4::text[]) AS section",
        )
        .bind(&e.id)
        .bind(PRICE_VERSION)
        .bind(category)
        .bind(&r.sections)
        .bind(r.rows.map(|r| r.0))
        .bind(r.rows.map(|r| r.1))
        .bind(r.seats.map(|s| s.0))
        .bind(r.seats.map(|s| s.1))
        .execute(&mut *tx)
        .await?;
    }
    sqlx::query("SELECT resolve_categories($1::uuid, $2)")
        .bind(&e.id)
        .bind(PRICE_VERSION)
        .execute(&mut *tx)
        .await?;

    let blocked = sqlx::query(
        "UPDATE event_seat SET status = 'BLOCKED', version = version + 1
         WHERE event_id = $1::uuid AND seat_id = ANY($2) AND status = 'AVAILABLE'",
    )
    .bind(&e.id)
    .bind(&pricing.blocked)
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
        .bind(&e.id)
        .bind(&e.status)
        .execute(&mut *tx)
        .await?;
    Ok(true)
}
