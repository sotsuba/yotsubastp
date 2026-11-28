//! The dev seed (T3.1.4) on a fresh, migrated database, run as `ticketing_app`. Setup as in `schema.rs`.

use serde_json::Value;
use sqlx::PgPool;
use sqlx::pool::PoolConnection;
use sqlx::postgres::Postgres;
use std::path::PathBuf;
use ticketing::seed::{self, Summary};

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

#[sqlx::test]
async fn seed_is_idempotent_and_prices_every_sellable_seat(pool: PgPool) {
    let layout: Value = serde_json::from_str(&fixture("sky-arena.layout.json")).unwrap();
    let mut conn = app(&pool).await;

    let first = seed::run(&mut conn, &layout).await.unwrap();
    assert_eq!(
        first,
        Summary {
            layouts: 1,
            events: 5
        }
    );
    let before = snapshot(&mut conn).await;
    let second = seed::run(&mut conn, &layout).await.unwrap();
    assert_eq!(second, Summary::default());
    assert_eq!(snapshot(&mut conn).await, before);

    // Every priced event has the 249 seats in fixture order, and every seat that is not BLOCKED one category.
    let expected: Vec<String> = fixture("sky-arena.seats.txt")
        .lines()
        .map(str::to_owned)
        .collect();
    let events: Vec<(String, String)> = sqlx::query_as(
        "SELECT id::text, status FROM event WHERE price_version IS NOT NULL ORDER BY starts_at",
    )
    .fetch_all(&mut *conn)
    .await
    .unwrap();
    assert_eq!(events.len(), 4);
    for (event, _) in &events {
        let seats: Vec<(String, String, Option<String>)> = sqlx::query_as(
            "SELECT es.seat_id, es.status, es.category_id::text FROM event_seat es
             JOIN seat s ON (s.venue_id, s.layout_version, s.id) = (es.venue_id, es.layout_version, es.seat_id)
             WHERE es.event_id = $1::uuid ORDER BY s.ord",
        )
        .bind(event)
        .fetch_all(&mut *conn)
        .await
        .unwrap();
        let ids: Vec<&String> = seats.iter().map(|s| &s.0).collect();
        assert_eq!(ids, expected.iter().collect::<Vec<_>>(), "{event}");
        let blocked = seats.iter().filter(|s| s.1 == "BLOCKED").count();
        assert!(blocked > 0, "{event}: no BLOCKED seats");
        for (seat, status, category) in &seats {
            assert!(
                status == "BLOCKED" || category.is_some(),
                "{event}: {seat} unpriced"
            );
        }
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
}

#[sqlx::test]
async fn seed_refuses_a_changed_layout(pool: PgPool) {
    let mut layout: Value = serde_json::from_str(&fixture("sky-arena.layout.json")).unwrap();
    let mut conn = app(&pool).await;
    seed::run(&mut conn, &layout).await.unwrap();
    layout["name"] = "Sky Arena 2".into();
    let err = seed::run(&mut conn, &layout).await.unwrap_err();
    assert!(err.to_string().contains("immutable"), "{err}");
}
