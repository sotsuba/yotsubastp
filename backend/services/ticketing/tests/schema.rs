//! Migration V1 on a fresh database per test (`#[sqlx::test]`). Needs `DATABASE_URL` of a role that may
//! create databases and the roles from infra/postgres/roles.sh; locally, with the Compose `stores` profile up:
//!   DATABASE_URL=postgres://postgres:$(cat ../infra/secrets/postgres_password)@127.0.0.1:5432/ticketing cargo test
//! Each test acts as `ticketing_app`.

use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use sqlx::PgPool;
use sqlx::pool::PoolConnection;
use sqlx::postgres::Postgres;
use std::path::PathBuf;

type Conn = PoolConnection<Postgres>;

const INSUFFICIENT_PRIVILEGE: &str = "42501";
const CHECK_VIOLATION: &str = "23514";
const INTEGRITY_VIOLATION: &str = "23000";

async fn app(pool: &PgPool) -> Conn {
    let mut conn = pool.acquire().await.unwrap();
    sqlx::query("SET ROLE ticketing_app")
        .execute(&mut *conn)
        .await
        .unwrap();
    conn
}

async fn exec(conn: &mut Conn, sql: &str) -> Result<(), sqlx::Error> {
    // Test-only SQL built from constants and ids the test created.
    sqlx::raw_sql(sqlx::AssertSqlSafe(sql.to_owned()))
        .execute(&mut **conn)
        .await
        .map(|_| ())
}

/// Runs `sql` and returns the SQLSTATE it failed with; panics if it succeeds.
async fn fails(conn: &mut Conn, sql: &str) -> String {
    match exec(conn, sql).await {
        Ok(()) => panic!("expected an error from: {sql}"),
        Err(sqlx::Error::Database(e)) => e.code().expect("SQLSTATE").into_owned(),
        Err(e) => panic!("{sql}: {e}"),
    }
}

fn fixture(name: &str) -> String {
    let dir = PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../../../contracts/fixtures");
    std::fs::read_to_string(dir.join(name)).unwrap()
}

async fn insert_layout(conn: &mut Conn, spec: &Value) {
    sqlx::query(
        "INSERT INTO venue (id, name, timezone) VALUES ($1, $2, $3) ON CONFLICT DO NOTHING",
    )
    .bind(spec["venueId"].as_str())
    .bind(spec["name"].as_str())
    .bind(spec["timezone"].as_str())
    .execute(&mut **conn)
    .await
    .unwrap();
    sqlx::query("INSERT INTO layout (venue_id, version, spec) VALUES ($1, $2, $3)")
        .bind(spec["venueId"].as_str())
        .bind(spec["version"].as_i64().map(|v| v as i32))
        .bind(spec)
        .execute(&mut **conn)
        .await
        .unwrap();
}

async fn seat_ids(conn: &mut Conn, venue: &str) -> Vec<String> {
    sqlx::query_scalar("SELECT id FROM seat WHERE venue_id = $1 ORDER BY ord")
        .bind(venue)
        .fetch_all(&mut **conn)
        .await
        .unwrap()
}

#[sqlx::test]
async fn app_role_cannot_run_ddl(pool: PgPool) {
    let mut conn = app(&pool).await;
    for sql in [
        "CREATE TABLE x (i int)",
        "CREATE SCHEMA x",
        "CREATE FUNCTION x() RETURNS int LANGUAGE sql AS 'SELECT 1'",
        "CREATE INDEX ON seat (row_no)",
        "ALTER TABLE event ADD COLUMN x int",
        "DROP TABLE event_seat",
        "TRUNCATE event_seat",
        "DELETE FROM _sqlx_migrations",
    ] {
        assert_eq!(fails(&mut conn, sql).await, INSUFFICIENT_PRIVILEGE, "{sql}");
    }
}

#[sqlx::test]
async fn layouts_expand_to_the_fixture_seat_order(pool: PgPool) {
    let mut conn = app(&pool).await;
    let manifest: Value = serde_json::from_str(&fixture("manifest.json")).unwrap();
    for entry in manifest["layouts"].as_array().unwrap() {
        let spec: Value =
            serde_json::from_str(&fixture(entry["layout"].as_str().unwrap())).unwrap();
        insert_layout(&mut conn, &spec).await;
        let ids = seat_ids(&mut conn, entry["venueId"].as_str().unwrap()).await;

        assert_eq!(ids.len() as u64, entry["seatCount"].as_u64().unwrap());
        let digest = Sha256::digest(ids.join("\n").as_bytes());
        let hex: String = digest.iter().map(|b| format!("{b:02x}")).collect();
        assert_eq!(
            hex,
            entry["sha256"].as_str().unwrap(),
            "{}",
            entry["layout"]
        );
        if let Some(list) = entry["seatIds"].as_str() {
            assert_eq!(ids, fixture(list).lines().collect::<Vec<_>>());
        }
        // Expanding again changes nothing.
        let n: i32 = sqlx::query_scalar("SELECT expand_seats($1, 1)")
            .bind(entry["venueId"].as_str())
            .fetch_one(&mut *conn)
            .await
            .unwrap();
        assert_eq!(n as usize, ids.len());
    }
}

/// Venue `t` with sections A (3 rows of 3) and B (1 row of 2), one DRAFT event and price version 1 with
/// three categories (positions 0..2). Returns the event id.
async fn small_event(conn: &mut Conn) -> String {
    let grid = json!({"kind": "grid", "x": 0, "y": 0, "width": 10, "gap": 1});
    let spec = json!({
        "venueId": "t", "version": 1, "name": "T", "timezone": "Asia/Ho_Chi_Minh",
        "bounds": {"minX": 0, "minY": 0, "maxX": 10, "maxY": 10}, "center": {"x": 5, "y": 5},
        "seatRadius": 1, "tiers": [{"id": "lower", "name": "Lower", "standing": false}],
        "sections": [
            {"id": "A", "tier": "lower", "label": "A", "rowSeats": [3, 3, 3], "geometry": grid},
            {"id": "B", "tier": "lower", "label": "B", "rowSeats": [2], "geometry": grid},
        ],
        "seatCount": 11,
    });
    insert_layout(conn, &spec).await;
    let event: String = sqlx::query_scalar(
        "INSERT INTO event (venue_id, layout_version, title, starts_at, ends_at, sale_opens_at, sale_closes_at,
                            purchase_limit)
         VALUES ('t', 1, 'Test', now() + interval '30 days', now() + interval '30 days 3 hours', now(), now() + interval '29 days', 4)
         RETURNING id::text",
    )
    .fetch_one(&mut **conn)
    .await
    .unwrap();
    exec(
        conn,
        &format!(
            "INSERT INTO price_version (event_id, version) VALUES ('{event}', 1);
             INSERT INTO price_category (event_id, price_version, id, position, name, color, price_vnd)
             VALUES ('{event}', 1, '00000000-0000-7000-8000-000000000000', 0, 'Cat 0', '#000000', 100),
                    ('{event}', 1, '00000000-0000-7000-8000-000000000001', 1, 'Cat 1', '#111111', 200),
                    ('{event}', 1, '00000000-0000-7000-8000-000000000002', 2, 'Cat 2', '#222222', 300);"
        ),
    )
    .await
    .unwrap();
    event
}

/// A price rule: category position, section, optional row range, optional seat range.
type Rule<'a> = (u8, &'a str, Option<(i32, i32)>, Option<(i32, i32)>);

/// Inserts `rules` into price version 1.
async fn rules(conn: &mut Conn, event: &str, rules: &[Rule<'_>]) {
    for (cat, section, rows, seats) in rules {
        sqlx::query(
            "INSERT INTO price_rule (event_id, price_version, category_id, section_id, row_from, row_to,
                                     seat_from, seat_to)
             VALUES ($1::uuid, 1, ('00000000-0000-7000-8000-00000000000' || $2)::uuid, $3, $4, $5, $6, $7)",
        )
        .bind(event)
        .bind(cat.to_string())
        .bind(section)
        .bind(rows.map(|r| r.0))
        .bind(rows.map(|r| r.1))
        .bind(seats.map(|s| s.0))
        .bind(seats.map(|s| s.1))
        .execute(&mut **conn)
        .await
        .unwrap();
    }
}

async fn resolve(conn: &mut Conn, event: &str) -> Result<(), sqlx::Error> {
    exec(conn, &format!("SELECT resolve_categories('{event}', 1)")).await
}

#[sqlx::test]
async fn most_specific_price_rule_wins(pool: PgPool) {
    let mut conn = app(&pool).await;
    let event = small_event(&mut conn).await;
    rules(
        &mut conn,
        &event,
        &[
            (0, "A", None, None),
            (1, "A", Some((2, 3)), None),
            (2, "A", Some((3, 3)), Some((2, 3))),
            (0, "B", None, None),
        ],
    )
    .await;
    resolve(&mut conn, &event).await.unwrap();

    let got: Vec<(String, i16)> = sqlx::query_as(
        "SELECT es.seat_id, c.position FROM event_seat es
         JOIN seat s ON (s.venue_id, s.layout_version, s.id) = (es.venue_id, es.layout_version, es.seat_id)
         JOIN price_category c ON (c.event_id, c.price_version, c.id) = (es.event_id, es.price_version, es.category_id)
         WHERE es.event_id = $1::uuid ORDER BY s.ord",
    )
    .bind(&event)
    .fetch_all(&mut *conn)
    .await
    .unwrap();
    let positions: Vec<i16> = got.iter().map(|(_, p)| *p).collect();
    assert_eq!(positions, [0, 0, 0, 1, 1, 1, 1, 2, 2, 0, 0], "{got:?}");

    let current: Option<i32> =
        sqlx::query_scalar("SELECT price_version FROM event WHERE id = $1::uuid")
            .bind(&event)
            .fetch_one(&mut *conn)
            .await
            .unwrap();
    assert_eq!(current, Some(1));
    // Re-resolving the current version is allowed and changes nothing.
    resolve(&mut conn, &event).await.unwrap();
}

/// Adds price version `v` with the categories of version 1 and the given extra SQL rules (`$E` = event).
async fn add_version(conn: &mut Conn, event: &str, v: i32, rule_values: &str) {
    exec(
        conn,
        &format!(
            "INSERT INTO price_version (event_id, version) VALUES ('{event}', {v});
             INSERT INTO price_category (event_id, price_version, id, position, name, color, price_vnd)
             SELECT event_id, {v}, id, position, name, color, price_vnd FROM price_category
             WHERE event_id = '{event}' AND price_version = 1;
             INSERT INTO price_rule (event_id, price_version, category_id, section_id) VALUES {}",
            rule_values.replace("$E", event).replace("$V", &v.to_string())
        ),
    )
    .await
    .unwrap();
}

fn cat(n: u8) -> String {
    format!("'00000000-0000-7000-8000-00000000000{n}'")
}

#[sqlx::test]
async fn every_seat_that_is_not_blocked_must_resolve_to_one_category(pool: PgPool) {
    let mut conn = app(&pool).await;
    let event = small_event(&mut conn).await;
    // Section B has no rule: rejected, and the failed call leaves no rows behind.
    rules(&mut conn, &event, &[(0, "A", None, None)]).await;
    let Err(sqlx::Error::Database(e)) = resolve(&mut conn, &event).await else {
        panic!("unpriced seats were accepted");
    };
    assert_eq!(e.code().unwrap(), CHECK_VIOLATION);
    assert!(e.message().contains("B-1-1"), "{}", e.message());
    let rows: i64 = sqlx::query_scalar("SELECT count(*) FROM event_seat")
        .fetch_one(&mut *conn)
        .await
        .unwrap();
    assert_eq!(rows, 0);

    // Version 2 prices everything; then B is blocked, so version 3 may leave B unpriced.
    add_version(
        &mut conn,
        &event,
        2,
        &format!("('$E', $V, {}, 'A'), ('$E', $V, {}, 'B')", cat(0), cat(0)),
    )
    .await;
    exec(
        &mut conn,
        &format!("SELECT resolve_categories('{event}', 2)"),
    )
    .await
    .unwrap();
    exec(&mut conn, &format!("UPDATE event_seat SET status = 'BLOCKED' WHERE event_id = '{event}' AND seat_id LIKE 'B-%'"))
        .await
        .unwrap();
    add_version(
        &mut conn,
        &event,
        3,
        &format!("('$E', $V, {}, 'A')", cat(1)),
    )
    .await;
    exec(
        &mut conn,
        &format!("SELECT resolve_categories('{event}', 3)"),
    )
    .await
    .unwrap();
    // An unpriced seat cannot be released for sale.
    let sql = format!(
        "UPDATE event_seat SET status = 'AVAILABLE' WHERE event_id = '{event}' AND seat_id = 'B-1-1'"
    );
    assert_eq!(fails(&mut conn, &sql).await, CHECK_VIOLATION);

    // Two section rules of different categories for A: ambiguous.
    add_version(
        &mut conn,
        &event,
        4,
        &format!("('$E', $V, {}, 'A'), ('$E', $V, {}, 'A')", cat(0), cat(1)),
    )
    .await;
    let Err(sqlx::Error::Database(e)) = exec(
        &mut conn,
        &format!("SELECT resolve_categories('{event}', 4)"),
    )
    .await
    else {
        panic!("ambiguous rules were accepted");
    };
    assert_eq!(e.code().unwrap(), CHECK_VIOLATION);
    assert!(e.message().contains("A-1-1"), "{}", e.message());
}

#[sqlx::test]
async fn layout_seats_and_published_prices_are_immutable_for_the_app(pool: PgPool) {
    let mut conn = app(&pool).await;
    let event = small_event(&mut conn).await;
    rules(
        &mut conn,
        &event,
        &[(0, "A", None, None), (1, "B", None, None)],
    )
    .await;
    resolve(&mut conn, &event).await.unwrap();
    add_version(
        &mut conn,
        &event,
        2,
        &format!("('$E', $V, {}, 'A'), ('$E', $V, {}, 'B')", cat(2), cat(2)),
    )
    .await;
    exec(
        &mut conn,
        &format!("SELECT resolve_categories('{event}', 2)"),
    )
    .await
    .unwrap();

    for sql in [
        "UPDATE layout SET spec = spec".to_owned(),
        "DELETE FROM layout".to_owned(),
        "INSERT INTO seat VALUES ('t', 1, 'A-9-9', 'A', 9, 9, 99)".to_owned(),
        "UPDATE seat SET ord = ord".to_owned(),
        "DELETE FROM seat".to_owned(),
        "UPDATE price_category SET price_vnd = 0".to_owned(),
        "DELETE FROM price_rule".to_owned(),
        "DELETE FROM price_version".to_owned(),
        "UPDATE event SET price_version = 1".to_owned(),
        "UPDATE event SET layout_version = 1".to_owned(),
        "UPDATE event_seat SET category_id = NULL".to_owned(),
        "DELETE FROM event_seat".to_owned(),
        format!(
            "INSERT INTO event_seat (event_id, venue_id, layout_version, seat_id) VALUES ('{event}', 't', 1, 'A-1-1')"
        ),
    ] {
        assert_eq!(
            fails(&mut conn, &sql).await,
            INSUFFICIENT_PRIVILEGE,
            "{sql}"
        );
    }
    // Published versions (current or older) take no new rows; an older version cannot become current.
    for sql in [
        format!("INSERT INTO price_version (event_id, version) VALUES ('{event}', 1)"),
        format!(
            "INSERT INTO price_category (event_id, price_version, id, position, name, color, price_vnd)
             VALUES ('{event}', 2, {}, 5, 'New', '#ffffff', 1)",
            cat(5)
        ),
        format!("INSERT INTO price_rule (event_id, price_version, category_id, section_id) VALUES ('{event}', 1, {}, 'A')", cat(1)),
    ] {
        assert_eq!(fails(&mut conn, &sql).await, INTEGRITY_VIOLATION, "{sql}");
    }
    assert_eq!(
        fails(
            &mut conn,
            &format!("SELECT resolve_categories('{event}', 1)")
        )
        .await,
        CHECK_VIOLATION
    );
}
