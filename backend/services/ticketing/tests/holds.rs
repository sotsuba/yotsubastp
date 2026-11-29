//! T4.2.3 transaction tests as ticketing_app; HTTP exposure follows durable retries in T4.2.4.
mod common;
use common::seeded;
use platform::error::ErrorCode;
use sqlx::{Executor, PgPool};
use ticketing::{
    auth::{AccessSession, Claims},
    booking,
};
use uuid::Uuid;

fn event(n: u128) -> Uuid {
    Uuid::from_u128(0x0194d000_0000_7000_8000_000000000000 + n)
}
async fn buyer(pool: &PgPool) -> AccessSession {
    let account = Uuid::now_v7();
    let session = Uuid::now_v7();
    sqlx::query("INSERT INTO account(id,phone_verified) VALUES($1,true)")
        .bind(account)
        .execute(pool)
        .await
        .unwrap();
    sqlx::query(
        "INSERT INTO session(id,account_id,refresh_hash,device_label) VALUES($1,$2,$3,'hold test')",
    )
    .bind(session)
    .bind(account)
    .bind([session.as_bytes().as_slice(), session.as_bytes().as_slice()].concat())
    .execute(pool)
    .await
    .unwrap();
    AccessSession(Claims::new(account, session, true))
}
fn account(buyer: &AccessSession) -> Uuid {
    Uuid::from_u128(platform::id::parse_typeid("acc", &buyer.0.sub).unwrap())
}
async fn seats(pool: &PgPool, event: Uuid) -> Vec<String> {
    sqlx::query_scalar("SELECT seat_id FROM event_seat WHERE event_id=$1 AND status='AVAILABLE' ORDER BY seat_id COLLATE \"C\" LIMIT 5")
        .bind(event).fetch_all(pool).await.unwrap()
}
async fn counts(pool: &PgPool) -> (i64, i64, i64) {
    sqlx::query_as("SELECT (SELECT count(*) FROM reservation),(SELECT count(*) FROM reservation_item),(SELECT coalesce(sum(held),0)::bigint FROM event_account)")
        .fetch_one(pool).await.unwrap()
}

#[sqlx::test]
async fn holds_snapshot_prices_versions_and_rollback_every_partial_failure(pool: PgPool) {
    let app = seeded(&pool).await;
    let owner = buyer(&app).await;
    let other = buyer(&app).await;
    let e = event(2);
    let s = seats(&app, e).await;
    let expected: i64 = sqlx::query_scalar("SELECT p.price_vnd FROM event_seat es JOIN price_category p ON (p.event_id,p.price_version,p.id)=(es.event_id,es.price_version,es.category_id) WHERE es.event_id=$1 AND es.seat_id=$2")
        .bind(e).bind(&s[1]).fetch_one(&app).await.unwrap();
    let hold = booking::create(&app, &owner, e, &[s[1].clone()])
        .await
        .unwrap();
    common::assert_valid("Reservation", &serde_json::to_value(&hold).unwrap());
    assert_eq!(hold.total_vnd, expected);
    assert_eq!(hold.items[0].price_vnd, expected);
    let saved: (bool,bool) = sqlx::query_as("SELECT es.version=1 AND es.expires_at=r.expires_at AND es.hold_id=r.id,
        r.expires_at-r.created_at BETWEEN interval '299 seconds' AND interval '301 seconds'
        FROM event_seat es JOIN reservation r ON r.id=es.hold_id WHERE es.event_id=$1 AND es.seat_id=$2")
        .bind(e).bind(&s[1]).fetch_one(&app).await.unwrap();
    assert_eq!(saved, (true, true));
    let before = counts(&app).await;
    for (requested, code) in [
        (vec![s[0].clone(), s[1].clone()], ErrorCode::SeatUnavailable),
        (vec![s[0].clone(), "missing".into()], ErrorCode::NotFound),
        (
            vec![s[0].clone(), s[0].clone()],
            ErrorCode::ValidationFailed,
        ),
    ] {
        assert_eq!(
            booking::create(&app, &other, e, &requested)
                .await
                .unwrap_err()
                .code(),
            code
        );
        assert_eq!(counts(&app).await, before);
    }
    let untouched: (String, i64) =
        sqlx::query_as("SELECT status,version FROM event_seat WHERE event_id=$1 AND seat_id=$2")
            .bind(e)
            .bind(&s[0])
            .fetch_one(&app)
            .await
            .unwrap();
    assert_eq!(untouched, ("AVAILABLE".into(), 0));
    // Confirmed seats still consume quota; releasing capacity is not implicit in confirmation.
    sqlx::query("INSERT INTO event_account(event_id,account_id,confirmed) VALUES($1,$2,4)")
        .bind(e)
        .bind(account(&other))
        .execute(&app)
        .await
        .unwrap();
    assert_eq!(
        booking::create(&app, &other, e, &s[..1])
            .await
            .unwrap_err()
            .code(),
        ErrorCode::Limit
    );
    assert_eq!(counts(&app).await, before);
    let mut reverse = vec![s[3].clone(), s[2].clone()];
    let sorted = booking::create(&app, &owner, e, &reverse).await.unwrap();
    reverse.sort();
    assert_eq!(
        sorted
            .items
            .iter()
            .map(|i| i.seat_id.clone())
            .collect::<Vec<_>>(),
        reverse
    );
}

#[sqlx::test]
async fn session_phone_sale_and_admission_are_checked_in_database(pool: PgPool) {
    let app = seeded(&pool).await;
    let b = buyer(&app).await;
    let normal = event(2);
    let hot = event(1);
    let n = seats(&app, normal).await;
    let h = seats(&app, hot).await;
    sqlx::query("UPDATE account SET phone_verified=false WHERE id=$1")
        .bind(account(&b))
        .execute(&app)
        .await
        .unwrap();
    // JWT ver=true cannot override the current database phone status, even at NORMAL events.
    for (e, s) in [(normal, &n), (hot, &h)] {
        assert_eq!(
            booking::create(&app, &b, e, &s[..1])
                .await
                .unwrap_err()
                .code(),
            ErrorCode::PhoneVerificationRequired
        );
    }
    sqlx::query("UPDATE account SET phone_verified=true WHERE id=$1")
        .bind(account(&b))
        .execute(&app)
        .await
        .unwrap();
    assert_eq!(
        booking::create(&app, &b, hot, &h[..1])
            .await
            .unwrap_err()
            .code(),
        ErrorCode::AdmissionRequired
    );
    for change in [
        "status='PAUSED'",
        "status='ON_SALE',sale_opens_at=clock_timestamp()+interval '1 day'",
        "sale_opens_at=clock_timestamp()-interval '2 days',sale_closes_at=clock_timestamp()-interval '1 day'",
    ] {
        app.execute(sqlx::AssertSqlSafe(format!(
            "UPDATE event SET {change} WHERE id='{}'",
            normal
        )))
        .await
        .unwrap();
        assert_eq!(
            booking::create(&app, &b, normal, &n[..1])
                .await
                .unwrap_err()
                .code(),
            ErrorCode::SaleNotOpen
        );
    }
    assert_eq!(counts(&app).await, (0, 0, 0));
    sqlx::query("INSERT INTO admission(event_id,account_id,expires_at) VALUES($1,$2,clock_timestamp()+interval '10 minutes')")
        .bind(hot).bind(account(&b)).execute(&app).await.unwrap();
    booking::create(&app, &b, hot, &h[..1]).await.unwrap();
    // The same now-verified account can also hold at a NORMAL event.
    sqlx::query("UPDATE event SET sale_opens_at=clock_timestamp()-interval '1 day', sale_closes_at=clock_timestamp()+interval '1 day' WHERE id=$1")
        .bind(normal).execute(&app).await.unwrap();
    booking::create(&app, &b, normal, &n[..1]).await.unwrap();
    sqlx::query("UPDATE session SET revoked_at=clock_timestamp() WHERE account_id=$1")
        .bind(account(&b))
        .execute(&app)
        .await
        .unwrap();
    assert_eq!(
        booking::create(&app, &b, hot, &h[1..2])
            .await
            .unwrap_err()
            .code(),
        ErrorCode::Unauthenticated
    );
    assert_eq!(counts(&app).await, (2, 2, 2));
}

#[sqlx::test]
async fn occupied_lock_fails_before_unlocking_and_rolls_back_quota(pool: PgPool) {
    let app = seeded(&pool).await;
    let b = buyer(&app).await;
    let e = event(2);
    let s = seats(&app, e).await;
    let mut blocker = app.begin().await.unwrap();
    sqlx::query("SELECT seat_id FROM event_seat WHERE event_id=$1 AND seat_id=$2 FOR UPDATE")
        .bind(e)
        .bind(&s[1])
        .execute(&mut *blocker)
        .await
        .unwrap();
    let result = tokio::time::timeout(
        std::time::Duration::from_secs(2),
        booking::create(&app, &b, e, &s[..2]),
    )
    .await
    .unwrap();
    assert_eq!(result.unwrap_err().code(), ErrorCode::SeatUnavailable);
    assert_eq!(counts(&app).await, (0, 0, 0));
    blocker.rollback().await.unwrap();
    booking::create(&app, &b, e, &s[..2]).await.unwrap();
    assert_eq!(counts(&app).await, (1, 2, 2));
}
