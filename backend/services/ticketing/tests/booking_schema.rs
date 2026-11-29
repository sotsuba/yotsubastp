//! T4.2.2: seeded P03 upgrade and booking constraints/grants on real PostgreSQL.
mod common;

use common::{app_pool, seeded};
use serde_json::Value;
use sqlx::{Executor, PgPool, migrate::Migrator};
use ticketing_catalog::pricing;
use ticketing_inventory::availability;
use uuid::Uuid;

async fn public_snapshots(pool: &PgPool) -> Vec<Value> {
    let versions: Vec<(Uuid, i32)> = sqlx::query_as(
        "SELECT p.event_id, p.version FROM price_version p JOIN event e ON e.id = p.event_id
         WHERE e.status <> 'DRAFT' ORDER BY p.event_id, p.version",
    )
    .fetch_all(pool)
    .await
    .unwrap();
    let mut snapshots = Vec::new();
    for (event, version) in versions {
        snapshots
            .push(serde_json::to_value(availability::get(pool, event).await.unwrap()).unwrap());
        snapshots
            .push(serde_json::to_value(pricing::get(pool, event, version).await.unwrap()).unwrap());
    }
    assert!(!snapshots.is_empty());
    snapshots
}

#[sqlx::test(migrations = false)]
async fn seeded_p03_upgrade_preserves_public_inventory(pool: PgPool) {
    // Real migrator role, not the test database's superuser.
    pool.execute("GRANT CREATE ON SCHEMA public TO ticketing_owner")
        .await
        .unwrap();
    let mut owner = pool.acquire().await.unwrap();
    owner.execute("SET ROLE ticketing_owner").await.unwrap();
    let p03 = Migrator {
        migrations: ticketing::MIGRATOR
            .iter()
            .filter(|m| m.version <= 2)
            .cloned()
            .collect(),
        ..Migrator::DEFAULT
    };
    p03.run(&mut *owner).await.unwrap();
    let app = seeded(&pool).await;
    let before = public_snapshots(&app).await;
    ticketing::MIGRATOR.run(&mut *owner).await.unwrap();
    assert_eq!(public_snapshots(&app).await, before);
    ticketing::MIGRATOR.run(&mut *owner).await.unwrap();
    assert_eq!(public_snapshots(&app).await, before);
    let count: i64 = sqlx::query_scalar("SELECT count(*) FROM reservation")
        .fetch_one(&app)
        .await
        .unwrap();
    assert_eq!(count, 0); // no fabricated buyers/bookings
}

async fn fails(pool: &PgPool, sql: &str, code: &str) {
    let err = sqlx::raw_sql(sqlx::AssertSqlSafe(sql.to_owned()))
        .execute(pool)
        .await
        .unwrap_err();
    assert_eq!(
        err.as_database_error().unwrap().code().as_deref(),
        Some(code),
        "{err}"
    );
}

const SETUP: &str = "
INSERT INTO account (id, phone_verified) VALUES ('00000000-0000-4000-8000-000000000001', true);
INSERT INTO reservation (id, event_id, account_id, expires_at, total_vnd)
SELECT '00000000-0000-4000-8000-000000000002', event_id,
       '00000000-0000-4000-8000-000000000001', clock_timestamp() + interval '5 minutes', 1000000
FROM event_seat WHERE status = 'AVAILABLE' ORDER BY event_id, seat_id LIMIT 1;
INSERT INTO reservation_item (reservation_id, event_id, seat_id, price_vnd)
SELECT r.id, r.event_id, min(es.seat_id), 1000000 FROM reservation r
JOIN event_seat es ON es.event_id = r.event_id AND es.status = 'AVAILABLE' GROUP BY r.id, r.event_id;
INSERT INTO event_account (event_id, account_id, held) SELECT event_id, account_id, 1 FROM reservation;";

#[sqlx::test]
async fn app_can_write_booking_but_cannot_rewrite_snapshots(pool: PgPool) {
    let app = seeded(&pool).await;
    sqlx::raw_sql(SETUP).execute(&app).await.unwrap();
    sqlx::raw_sql(
        "UPDATE event_seat es SET status = 'HELD', hold_id = r.id, expires_at = r.expires_at,
             version = version + 1 FROM reservation r JOIN reservation_item i ON i.reservation_id = r.id
         WHERE es.event_id = i.event_id AND es.seat_id = i.seat_id;
         UPDATE event_account SET held = held - 1, confirmed = confirmed + 1;
         UPDATE reservation SET status = 'CONFIRMED';
         UPDATE event_seat SET status = 'SOLD', expires_at = NULL, version = version + 1 WHERE hold_id IS NOT NULL;",
    ).execute(&app).await.unwrap();
    let state: (String, i16, i16, i64) = sqlx::query_as(
        "SELECT r.status, q.held, q.confirmed, i.price_vnd FROM reservation r
         JOIN event_account q ON (q.event_id,q.account_id) = (r.event_id,r.account_id)
         JOIN reservation_item i ON i.reservation_id = r.id",
    )
    .fetch_one(&app)
    .await
    .unwrap();
    assert_eq!(state, ("CONFIRMED".into(), 0, 1, 1000000));
    for sql in [
        "UPDATE reservation_item SET price_vnd = 1",
        "DELETE FROM reservation_item",
        "UPDATE reservation SET total_vnd = 1",
        "UPDATE event_seat SET price_version = 99",
        "ALTER TABLE reservation ADD COLUMN bypass bool",
    ] {
        fails(&app, sql, "42501").await;
    }
    for sql in [
        "UPDATE event_account SET held = -1",
        "UPDATE event_account SET held = 20",
        "UPDATE event_seat SET status = 'HELD' WHERE hold_id IS NOT NULL",
        "UPDATE event_seat SET status = 'AVAILABLE' WHERE hold_id IS NOT NULL",
        "UPDATE event_seat SET hold_id = NULL WHERE hold_id IS NOT NULL",
        "UPDATE event_seat SET status = 'HELD' WHERE status = 'AVAILABLE'",
        "INSERT INTO reservation_item SELECT reservation_id, event_id, 'negative', -1 FROM reservation_item",
    ] {
        fails(&app, sql, "23514").await;
    }
    fails(
        &app,
        "INSERT INTO reservation_item SELECT id, event_id, 'missing', 1 FROM reservation",
        "23503",
    )
    .await;
    fails(
        &app,
        "INSERT INTO reservation_item SELECT r.id, es.event_id, es.seat_id, 1 FROM reservation r
        CROSS JOIN event_seat es WHERE es.event_id <> r.event_id LIMIT 1",
        "23503",
    )
    .await;
    fails(
        &app,
        "UPDATE event_seat SET status = 'HELD',
        hold_id = '00000000-0000-4000-8000-000000000002', expires_at = clock_timestamp()
        WHERE status = 'AVAILABLE'",
        "23503",
    )
    .await;
    fails(&app, "INSERT INTO reservation_item SELECT reservation_id, event_id, seat_id, price_vnd FROM reservation_item", "23505").await;
}

#[sqlx::test]
async fn idempotency_scopes_keys_and_retains_only_complete_successes(pool: PgPool) {
    let app = app_pool(&pool).await;
    app.execute(
        "INSERT INTO account (id) VALUES ('00000000-0000-4000-8000-000000000001'),
        ('00000000-0000-4000-8000-000000000002')",
    )
    .await
    .unwrap();
    let claim = "INSERT INTO booking_idempotency (account_id, operation, key, request_hash)
        SELECT id, 'createReservation', 'random_action_key_1', decode(repeat('ab',32),'hex') FROM account";
    app.execute(claim).await.unwrap(); // same key, separate actors
    fails(&app, claim, "23505").await;
    app.execute(
        "INSERT INTO booking_idempotency (account_id, operation, key, request_hash)
        SELECT account_id, 'confirmReservation', key, request_hash FROM booking_idempotency",
    )
    .await
    .unwrap(); // same actor/key, separate operations
    for sql in [
        "UPDATE booking_idempotency SET response_status = 201",
        "UPDATE booking_idempotency SET request_hash = decode('ab','hex')",
        "UPDATE booking_idempotency SET key = 'short'",
        "UPDATE booking_idempotency SET response_status = 409, response_body = '{}',
            completed_at = clock_timestamp(), expires_at = clock_timestamp() + interval '25 hours'",
        "UPDATE booking_idempotency SET response_status = 201, response_body = '{}',
            completed_at = clock_timestamp(), expires_at = clock_timestamp() + interval '1 hour'",
    ] {
        fails(&app, sql, "23514").await;
    }
    app.execute("UPDATE booking_idempotency SET response_status = 201, response_body = '{\"status\":\"HELD\"}',
        completed_at = statement_timestamp(), expires_at = statement_timestamp() + interval '24 hours'")
        .await.unwrap();
    let count: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM booking_idempotency WHERE response_body ->> 'status' = 'HELD'",
    )
    .fetch_one(&app)
    .await
    .unwrap();
    assert_eq!(count, 4);
    app.execute("DELETE FROM booking_idempotency")
        .await
        .unwrap();
}
