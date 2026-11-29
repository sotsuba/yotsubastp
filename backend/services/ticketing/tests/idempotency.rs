//! Durable create-hold retries through the real router and app-role PostgreSQL connections.
mod common;
use axum::{
    Router,
    body::Body,
    extract::ConnectInfo,
    http::{HeaderMap, Request, StatusCode, header},
};
use http_body_util::BodyExt;
use platform::metrics::Metrics;
use serde_json::{Value, json};
use sqlx::{Executor, PgPool};
use ticketing::auth::{SessionAuth, TEST_KEY};
use tower::ServiceExt;
use uuid::Uuid;
const KEY: &str = "random_booking_key_1";
fn event() -> Uuid {
    Uuid::from_u128(0x0194d000_0000_7000_8000_000000000002)
}
fn input(seats: &[String]) -> Value {
    json!({"eventId":platform::id::typeid("evt",event().as_u128()),"seatIds":seats})
}
fn request(
    path: &str,
    token: Option<&str>,
    key: Option<&str>,
    body: Value,
    id: &str,
) -> Request<Body> {
    let mut req = Request::post(path)
        .extension(ConnectInfo(
            "127.0.0.2:1234".parse::<std::net::SocketAddr>().unwrap(),
        ))
        .header(header::CONTENT_TYPE, "application/json")
        .header("X-Request-Id", id);
    if let Some(token) = token {
        req = req.header(header::AUTHORIZATION, format!("Bearer {token}"));
    }
    if let Some(key) = key {
        req = req.header("Idempotency-Key", key);
    }
    req.body(Body::from(body.to_string())).unwrap()
}
struct Reply {
    status: StatusCode,
    body: Value,
    headers: HeaderMap,
}
async fn post(
    app: &Router,
    path: &str,
    token: Option<&str>,
    key: Option<&str>,
    body: Value,
    id: &str,
) -> Reply {
    let r = app
        .clone()
        .oneshot(request(path, token, key, body, id))
        .await
        .unwrap();
    let status = r.status();
    let headers = r.headers().clone();
    let bytes = r.into_body().collect().await.unwrap().to_bytes();
    Reply {
        status,
        headers,
        body: serde_json::from_slice(&bytes).unwrap(),
    }
}
async fn token(app: &Router, subject: &str) -> String {
    let r = post(
        app,
        "/dev/session",
        None,
        None,
        json!({"subject":subject}),
        "issue",
    )
    .await;
    assert_eq!(r.status, StatusCode::CREATED, "{}", r.body);
    r.body["accessToken"].as_str().unwrap().to_owned()
}
async fn setup(pool: &PgPool) -> (PgPool, Router, String, Vec<String>) {
    let pool = common::seeded(pool).await;
    let auth = SessionAuth::new(TEST_KEY.as_bytes(), true, false).unwrap();
    let app = ticketing::router_with_auth(pool.clone(), Metrics::new(), Some(auth));
    let token = token(&app, "retry-buyer").await;
    let seats=sqlx::query_scalar("SELECT seat_id FROM event_seat WHERE event_id=$1 AND status='AVAILABLE' ORDER BY seat_id LIMIT 3")
        .bind(event()).fetch_all(&pool).await.unwrap();
    (pool, app, token, seats)
}
async fn counts(pool: &PgPool) -> (i64, i64, i64) {
    sqlx::query_as("SELECT (SELECT count(*) FROM reservation),(SELECT coalesce(sum(held),0)::bigint FROM event_account),(SELECT count(*) FROM booking_idempotency)")
        .fetch_one(pool).await.unwrap()
}
#[sqlx::test]
async fn concurrent_identical_requests_and_lost_response_replay_one_commit(pool: PgPool) {
    let (pool, app, t, seats) = setup(&pool).await;
    let body = input(&seats[..2]);
    let (a, b) = tokio::join!(
        post(
            &app,
            "/api/v1/reservations",
            Some(&t),
            Some(KEY),
            body.clone(),
            "first"
        ),
        post(
            &app,
            "/api/v1/reservations",
            Some(&t),
            Some(KEY),
            body.clone(),
            "parallel"
        )
    );
    for r in [&a, &b] {
        assert_eq!(r.status, StatusCode::CREATED, "{}", r.body);
        assert_eq!(r.headers[header::CACHE_CONTROL], "no-store");
        common::assert_valid("Reservation", &r.body);
    }
    assert_eq!(a.body, b.body);
    assert_eq!(a.headers["X-Request-Id"], "first");
    assert_eq!(b.headers["X-Request-Id"], "parallel");
    assert_eq!(counts(&pool).await, (1, 2, 1));
    // Discard an entire committed HTTP response without consuming its body, then retry.
    let lost = app
        .clone()
        .oneshot(request(
            "/api/v1/reservations",
            Some(&t),
            Some("random_booking_key_2"),
            input(&seats[2..3]),
            "lost",
        ))
        .await
        .unwrap();
    assert_eq!(lost.status(), StatusCode::CREATED);
    drop(lost);
    let saved: Value = sqlx::query_scalar(
        "SELECT response_body FROM booking_idempotency WHERE key='random_booking_key_2'",
    )
    .fetch_one(&pool)
    .await
    .unwrap();
    let retry = post(
        &app,
        "/api/v1/reservations",
        Some(&t),
        Some("random_booking_key_2"),
        input(&seats[2..3]),
        "retry",
    )
    .await;
    assert_eq!(retry.status, StatusCode::CREATED);
    assert_eq!(retry.body, saved);
    assert_eq!(counts(&pool).await, (2, 3, 2));
    let mut reverse = seats[..2].to_vec();
    reverse.reverse();
    let next_session = token(&app, "retry-buyer").await;
    pool.execute("UPDATE event SET status='PAUSED' WHERE status='ON_SALE'")
        .await
        .unwrap();
    let replay = post(
        &app,
        "/api/v1/reservations",
        Some(&next_session),
        Some(KEY),
        input(&reverse),
        "reordered",
    )
    .await;
    assert_eq!(replay.status, StatusCode::CREATED);
    assert_eq!(replay.body, a.body); // original expiry and prices, despite changed sale state
    let changed = post(
        &app,
        "/api/v1/reservations",
        Some(&t),
        Some(KEY),
        input(&seats[2..3]),
        "changed",
    )
    .await;
    assert_eq!(changed.status, StatusCode::CONFLICT);
    assert_eq!(changed.body["code"], "IDEMPOTENCY_CONFLICT");
    assert_eq!(counts(&pool).await, (2, 3, 2));
}
#[sqlx::test]
async fn failed_requests_do_not_bind_keys_and_replays_recheck_authorization(pool: PgPool) {
    let (pool, app, t, seats) = setup(&pool).await;
    for (key, body, expected) in [
        (None, input(&seats[..1]), StatusCode::BAD_REQUEST),
        (Some("short"), input(&seats[..1]), StatusCode::BAD_REQUEST),
        (
            Some(KEY),
            input(&[seats[0].clone(), seats[0].clone()]),
            StatusCode::BAD_REQUEST,
        ),
        (
            Some(KEY),
            json!({"eventId":"invalid","seatIds":seats[..1]}),
            StatusCode::BAD_REQUEST,
        ),
        (
            Some(KEY),
            json!({"eventId":input(&seats[..1])["eventId"],"seatIds":seats[..1],"priceVnd":1}),
            StatusCode::BAD_REQUEST,
        ),
        (Some(KEY), input(&["missing".into()]), StatusCode::NOT_FOUND),
        (
            Some(KEY),
            json!({"padding":"x".repeat(70_000)}),
            StatusCode::PAYLOAD_TOO_LARGE,
        ),
    ] {
        let r = post(&app, "/api/v1/reservations", Some(&t), key, body, "invalid").await;
        assert_eq!(r.status, expected, "{}", r.body);
        assert_eq!(r.headers[header::CACHE_CONTROL], "no-store");
        common::assert_valid("Error", &r.body);
        assert_eq!(counts(&pool).await, (0, 0, 0));
    }
    let r = post(
        &app,
        "/api/v1/reservations",
        None,
        Some(KEY),
        input(&seats[..1]),
        "anonymous",
    )
    .await;
    assert_eq!(r.status, StatusCode::UNAUTHORIZED);
    let success = post(
        &app,
        "/api/v1/reservations",
        Some(&t),
        Some(KEY),
        input(&seats[..1]),
        "success",
    )
    .await;
    assert_eq!(success.status, StatusCode::CREATED);
    let other = token(&app, "other-buyer").await;
    let separate = post(
        &app,
        "/api/v1/reservations",
        Some(&other),
        Some(KEY),
        input(&seats[1..2]),
        "other",
    )
    .await;
    assert_eq!(separate.status, StatusCode::CREATED); // keys are scoped by actor
    pool.execute("UPDATE account SET phone_verified=false")
        .await
        .unwrap();
    let r = post(
        &app,
        "/api/v1/reservations",
        Some(&t),
        Some(KEY),
        input(&seats[..1]),
        "unverified",
    )
    .await;
    assert_eq!(r.body["code"], "PHONE_VERIFICATION_REQUIRED");
    assert_eq!(r.status, StatusCode::FORBIDDEN);
    pool.execute(
        "UPDATE account SET phone_verified=true; UPDATE session SET revoked_at=clock_timestamp()",
    )
    .await
    .unwrap();
    let r = post(
        &app,
        "/api/v1/reservations",
        Some(&t),
        Some(KEY),
        input(&seats[..1]),
        "revoked",
    )
    .await;
    assert_eq!(r.status, StatusCode::UNAUTHORIZED);
    assert_eq!(counts(&pool).await, (2, 2, 2));
}
#[sqlx::test]
async fn busy_claim_returns_retry_hint_and_cleanup_preserves_retained_results(pool: PgPool) {
    let (pool, app, t, seats) = setup(&pool).await;
    let mut blocker = pool.begin().await.unwrap();
    sqlx::query("INSERT INTO booking_idempotency(account_id,operation,key,request_hash) SELECT id,'createReservation',$1,decode(repeat('ab',32),'hex') FROM account")
        .bind(KEY).execute(&mut *blocker).await.unwrap();
    let busy = tokio::time::timeout(
        std::time::Duration::from_secs(3),
        post(
            &app,
            "/api/v1/reservations",
            Some(&t),
            Some(KEY),
            input(&seats[..1]),
            "busy",
        ),
    )
    .await
    .unwrap();
    assert_eq!(busy.status, StatusCode::CONFLICT);
    assert_eq!(busy.body["code"], "REQUEST_IN_PROGRESS");
    assert_eq!(busy.headers[header::RETRY_AFTER], "1");
    assert_eq!(busy.headers[header::CACHE_CONTROL], "no-store");
    blocker.rollback().await.unwrap();
    let success = post(
        &app,
        "/api/v1/reservations",
        Some(&t),
        Some(KEY),
        input(&seats[..1]),
        "committed",
    )
    .await;
    assert_eq!(success.status, StatusCode::CREATED);
    assert_eq!(ticketing::booking::cleanup_keys(&pool).await.unwrap(), 0);
    let retained: bool = sqlx::query_scalar(
        "SELECT expires_at-completed_at>=interval '24 hours' FROM booking_idempotency",
    )
    .fetch_one(&pool)
    .await
    .unwrap();
    assert!(retained);
    pool.execute("UPDATE booking_idempotency SET completed_at=completed_at-interval '26 hours',expires_at=expires_at-interval '26 hours'").await.unwrap();
    assert_eq!(ticketing::booking::cleanup_keys(&pool).await.unwrap(), 1);
    assert_eq!(counts(&pool).await, (1, 1, 0)); // cleanup never mutates inventory
    let new_action = post(
        &app,
        "/api/v1/reservations",
        Some(&t),
        Some(KEY),
        input(&seats[1..2]),
        "after-retention",
    )
    .await;
    assert_eq!(new_action.status, StatusCode::CREATED);
    assert_ne!(
        new_action.body["reservationId"],
        success.body["reservationId"]
    );
    // At 30, the IP budget still permits this request; the account budget rejects it.
    pool.execute("UPDATE auth_rate SET used=30").await.unwrap();
    let account_limited = post(
        &app,
        "/api/v1/reservations",
        Some(&t),
        Some(KEY),
        input(&seats[1..2]),
        "account-limit",
    )
    .await;
    assert_eq!(account_limited.status, StatusCode::TOO_MANY_REQUESTS);
    assert_eq!(account_limited.headers[header::RETRY_AFTER], "60");
    pool.execute("UPDATE auth_rate SET used=60").await.unwrap();
    let limited = post(
        &app,
        "/api/v1/reservations",
        Some(&t),
        Some(KEY),
        input(&seats[1..2]),
        "limited",
    )
    .await;
    assert_eq!(limited.status, StatusCode::TOO_MANY_REQUESTS);
    assert_eq!(limited.headers[header::RETRY_AFTER], "60");
    assert_eq!(limited.headers[header::CACHE_CONTROL], "no-store");
}
