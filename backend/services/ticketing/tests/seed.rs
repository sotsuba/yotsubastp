//! The dev seed (T3.1.4, T3.1.5) on a fresh, migrated database, run as `ticketing_app`. Setup as in `schema.rs`.

use serde_json::Value;
use sha2::{Digest, Sha256};
use sqlx::PgPool;
use sqlx::pool::PoolConnection;
use sqlx::postgres::Postgres;
use std::path::PathBuf;
use ticketing::seed::{self, Seed, Summary};

const TABLES: &[&str] = &[
    "venue",
    "layout",
    "seat",
    "event",
    "price_version",
    "price_category",
    "price_rule",
    "event_seat",
];

fn fixture(name: &str) -> String {
    let dir = PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../../../contracts/fixtures");
    std::fs::read_to_string(dir.join(name)).unwrap()
}

fn seeds() -> Vec<Seed> {
    let root = PathBuf::from(env!("CARGO_MANIFEST_DIR"));
    seed::load(
        &root.join("seed"),
        &root.join("../../../contracts/fixtures"),
    )
    .unwrap()
}

async fn app(pool: &PgPool) -> PoolConnection<Postgres> {
    let mut conn = pool.acquire().await.unwrap();
    sqlx::query("SET ROLE ticketing_app")
        .execute(&mut *conn)
        .await
        .unwrap();
    conn
}

/// One digest per table over every column of every row.
async fn snapshot(conn: &mut PoolConnection<Postgres>) -> Vec<String> {
    let mut digests = Vec::new();
    for table in TABLES {
        let sql = format!(
            "SELECT coalesce(md5(string_agg(t::text, '|' ORDER BY t::text)), '') FROM {table} t"
        );
        let digest: String = sqlx::query_scalar(sqlx::AssertSqlSafe(sql))
            .fetch_one(&mut **conn)
            .await
            .unwrap();
        digests.push(format!("{table}: {digest}"));
    }
    digests
}

/// Seat ids in layout order, status and category of every seat of `event`.
async fn event_seats(
    conn: &mut PoolConnection<Postgres>,
    event: &str,
) -> Vec<(String, String, Option<String>)> {
    sqlx::query_as(
        "SELECT es.seat_id, es.status, es.category_id::text FROM event_seat es
         JOIN seat s ON (s.venue_id, s.layout_version, s.id) = (es.venue_id, es.layout_version, es.seat_id)
         WHERE es.event_id = $1::uuid ORDER BY s.ord",
    )
    .bind(event)
    .fetch_all(&mut **conn)
    .await
    .unwrap()
}

/// Some seats are BLOCKED, and every other seat has one category.
fn assert_priced(event: &str, seats: &[(String, String, Option<String>)]) {
    let blocked = seats.iter().filter(|s| s.1 == "BLOCKED").count();
    assert!(blocked > 0, "{event}: no BLOCKED seats");
    for (seat, status, category) in seats {
        assert!(
            status == "BLOCKED" || category.is_some(),
            "{event}: {seat} unpriced"
        );
    }
}

#[sqlx::test]
async fn seed_is_idempotent_and_prices_every_sellable_seat(pool: PgPool) {
    let seeds = seeds();
    let mut conn = app(&pool).await;

    let first = seed::run(&mut conn, &seeds).await.unwrap();
    assert_eq!(
        first,
        Summary {
            layouts: 2,
            events: 6
        }
    );
    let before = snapshot(&mut conn).await;
    let second = seed::run(&mut conn, &seeds).await.unwrap();
    assert_eq!(second, Summary::default());
    assert_eq!(snapshot(&mut conn).await, before);

    // Every priced Sky Arena event has the 249 seats in fixture order.
    let expected: Vec<String> = fixture("sky-arena.seats.txt")
        .lines()
        .map(str::to_owned)
        .collect();
    let events: Vec<String> = sqlx::query_scalar(
        "SELECT id::text FROM event WHERE venue_id = 'sky-arena' AND price_version IS NOT NULL",
    )
    .fetch_all(&mut *conn)
    .await
    .unwrap();
    assert_eq!(events.len(), 4);
    for event in &events {
        let seats = event_seats(&mut conn, event).await;
        let ids: Vec<&String> = seats.iter().map(|s| &s.0).collect();
        assert_eq!(ids, expected.iter().collect::<Vec<_>>(), "{event}");
        assert_priced(event, &seats);
    }

    // The DRAFT event is unpriced and has no inventory yet.
    let drafts: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM event e WHERE status = 'DRAFT' AND price_version IS NULL
         AND NOT EXISTS (SELECT FROM event_seat es WHERE es.event_id = e.id)",
    )
    .fetch_one(&mut *conn)
    .await
    .unwrap();
    assert_eq!(drafts, 1);

    // The stadium match: seat count and checksum equal the fixture manifest; all ten categories in use.
    let manifest: Value = serde_json::from_str(&fixture("manifest.json")).unwrap();
    let entry = manifest["layouts"]
        .as_array()
        .unwrap()
        .iter()
        .find(|l| l["venueId"] == "stadium-40k")
        .unwrap();
    let event: String =
        sqlx::query_scalar("SELECT id::text FROM event WHERE venue_id = 'stadium-40k'")
            .fetch_one(&mut *conn)
            .await
            .unwrap();
    let seats = event_seats(&mut conn, &event).await;
    assert_eq!(seats.len() as u64, entry["seatCount"].as_u64().unwrap());
    let ids: Vec<&str> = seats.iter().map(|s| s.0.as_str()).collect();
    let digest = Sha256::digest(ids.join("\n").as_bytes());
    let hex: String = digest.iter().map(|b| format!("{b:02x}")).collect();
    assert_eq!(hex, entry["sha256"].as_str().unwrap());
    assert_priced(&event, &seats);
    let used: std::collections::BTreeSet<&str> =
        seats.iter().filter_map(|s| s.2.as_deref()).collect();
    assert_eq!(used.len(), 10);
}

#[sqlx::test]
async fn seed_refuses_a_changed_layout(pool: PgPool) {
    let mut seeds = seeds();
    seeds.retain(|s| s.dataset.venue.id == "sky-arena");
    let mut conn = app(&pool).await;
    seed::run(&mut conn, &seeds).await.unwrap();
    seeds[0].layout["name"] = "Sky Arena 2".into();
    let err = seed::run(&mut conn, &seeds).await.unwrap_err();
    assert!(err.to_string().contains("immutable"), "{err}");
}
