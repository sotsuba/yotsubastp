//! T4.1b.3: the identity-provider boundary. The provider is only needed at sign-in; once the service has
//! issued its own session, holds, releases and refresh must not call it. Uses the Firebase verifier
//! fixture (a local JWKS server); "offline" = the fixture answers 503 and its cached keys are expired.
use crate::{
    auth::{SessionAuth, TEST_KEY},
    firebase::tests::{A, B, Fixture, claims, token},
};
use axum::{
    Router,
    body::Body,
    http::{Request, StatusCode},
};
use http_body_util::BodyExt;
use platform::metrics::Metrics;
use serde_json::{Value, json};
use sqlx::{Executor, PgPool, postgres::PgPoolOptions};
use std::path::Path;
use tower::ServiceExt;

const PHONE: &str = "+16505550123";
/// Seeded Sky Arena event with the NORMAL sale mode (no waiting room, no admission).
const EVENT: u128 = 0x0194d000_0000_7000_8000_000000000002;

async fn setup(pool: &PgPool) -> (Router, Fixture, PgPool) {
    sqlx::query("INSERT INTO pilot_phone_allowlist(phone) VALUES($1)")
        .bind(PHONE)
        .execute(pool)
        .await
        .unwrap();
    let app_pool = PgPoolOptions::new()
        .after_connect(|c, _| {
            Box::pin(async move { c.execute("SET ROLE ticketing_app").await.map(|_| ()) })
        })
        .connect_with((*pool.connect_options()).clone())
        .await
        .unwrap();
    let root = Path::new(env!("CARGO_MANIFEST_DIR")).join("../../..");
    let mut seeds = crate::seed::load(
        &root.join("backend/services/ticketing/seed"),
        &root.join("contracts/fixtures"),
    )
    .unwrap();
    seeds.retain(|s| s.dataset.venue.id == "sky-arena");
    let mut conn = app_pool.acquire().await.unwrap();
    crate::seed::run(&mut conn, &seeds).await.unwrap();
    drop(conn);
    let f = Fixture::new().await;
    let auth = SessionAuth::new(TEST_KEY.as_bytes(), false, false)
        .unwrap()
        .with_firebase(f.verifier.clone());
    (
        crate::router_with_auth(app_pool.clone(), Metrics::new(), Some(auth)),
        f,
        app_pool,
    )
}

async fn call(
    app: &Router,
    method: &str,
    path: &str,
    bearer: Option<&str>,
    key: Option<&str>,
    body: Value,
) -> (StatusCode, Value) {
    let mut req = Request::builder()
        .method(method)
        .uri(path)
        .extension(axum::extract::ConnectInfo(
            "127.0.0.2:1234".parse::<std::net::SocketAddr>().unwrap(),
        ))
        .header("content-type", "application/json");
    if let Some(b) = bearer {
        req = req.header("authorization", format!("Bearer {b}"));
    }
    if let Some(k) = key {
        req = req.header("idempotency-key", k);
    }
    let reply = app
        .clone()
        .oneshot(req.body(Body::from(body.to_string())).unwrap())
        .await
        .unwrap();
    let status = reply.status();
    let bytes = reply.into_body().collect().await.unwrap().to_bytes();
    (
        status,
        serde_json::from_slice(&bytes).unwrap_or(Value::Null),
    )
}

fn id_token(kid_pem: (&[u8], &str)) -> String {
    token(&claims(), kid_pem.0, kid_pem.1)
}
async fn sign_in(app: &Router, id_token: &str) -> (StatusCode, Value) {
    call(
        app,
        "POST",
        "/api/v1/auth/session",
        None,
        None,
        json!({"idToken": id_token}),
    )
    .await
}
async fn counts(pool: &PgPool) -> (i64, i64, i64) {
    sqlx::query_as("SELECT (SELECT count(*) FROM account),(SELECT count(*) FROM account_identity),(SELECT count(*) FROM session)")
        .fetch_one(pool)
        .await
        .unwrap()
}
async fn go_offline(f: &Fixture) {
    f.respond(503, "max-age=3600", b"down".to_vec());
    f.expire().await;
}

#[sqlx::test(migrator = "crate::MIGRATOR")]
async fn local_session_keeps_holding_and_releasing_while_the_provider_is_offline(pool: PgPool) {
    let (app, f, db) = setup(&pool).await;
    let (status, session) = sign_in(&app, &id_token((A, "a"))).await;
    assert_eq!(status, StatusCode::CREATED, "{session}");
    let access = session["accessToken"].as_str().unwrap().to_owned();
    let refresh = session["refreshToken"].as_str().unwrap().to_owned();

    go_offline(&f).await;
    // A fresh sign-in is refused (nothing to verify it with) ...
    let (status, body) = sign_in(&app, &id_token((A, "a"))).await;
    assert_eq!(
        (status, body["code"].as_str()),
        (StatusCode::SERVICE_UNAVAILABLE, Some("UNAVAILABLE"))
    );

    // ... but the existing local session still holds and releases on a NORMAL event.
    let sale: String = sqlx::query_scalar("SELECT sale_mode FROM event WHERE id=$1")
        .bind(uuid::Uuid::from_u128(EVENT))
        .fetch_one(&db)
        .await
        .unwrap();
    assert_eq!(sale, "NORMAL");
    let seat: String = sqlx::query_scalar(
        "SELECT seat_id FROM event_seat WHERE event_id=$1 AND status='AVAILABLE' ORDER BY seat_id LIMIT 1",
    )
    .bind(uuid::Uuid::from_u128(EVENT))
    .fetch_one(&db)
    .await
    .unwrap();
    let (status, held) = call(
        &app,
        "POST",
        "/api/v1/reservations",
        Some(&access),
        Some("boundary_hold_key_1"),
        json!({"eventId": platform::id::typeid("evt", EVENT), "seatIds": [seat]}),
    )
    .await;
    assert_eq!(status, StatusCode::CREATED, "{held}");
    assert_eq!(held["status"], "HELD");
    let path = format!(
        "/api/v1/reservations/{}",
        held["reservationId"].as_str().unwrap()
    );
    let (status, released) = call(&app, "DELETE", &path, Some(&access), None, Value::Null).await;
    assert_eq!(status, StatusCode::OK, "{released}");
    assert_eq!(released["status"], "RELEASED");
    let seat_status: String =
        sqlx::query_scalar("SELECT status FROM event_seat WHERE event_id=$1 AND seat_id=$2")
            .bind(uuid::Uuid::from_u128(EVENT))
            .bind(&seat)
            .fetch_one(&db)
            .await
            .unwrap();
    assert_eq!(seat_status, "AVAILABLE");

    // Refresh is the service's own, so a lapsed access token is renewable offline too.
    let (status, renewed) = call(
        &app,
        "POST",
        "/api/v1/auth/refresh",
        None,
        None,
        json!({"refreshToken": refresh}),
    )
    .await;
    assert_eq!(status, StatusCode::OK, "{renewed}");
    assert_eq!(counts(&pool).await, (1, 1, 1));
}

#[sqlx::test(migrator = "crate::MIGRATOR")]
async fn exchange_needing_an_unavailable_signing_key_creates_nothing(pool: PgPool) {
    let (app, f, _) = setup(&pool).await;
    // Cold start, provider down: the very first exchange cannot fetch any key.
    go_offline(&f).await;
    let (status, body) = sign_in(&app, &id_token((A, "a"))).await;
    assert_eq!(
        (status, body["code"].as_str()),
        (StatusCode::SERVICE_UNAVAILABLE, Some("UNAVAILABLE"))
    );
    assert_eq!(counts(&pool).await, (0, 0, 0));

    // Provider back, but the token is signed by a key it does not publish: rejected, nothing written.
    f.respond(
        200,
        "max-age=3600",
        crate::firebase::tests::keys(A, "a")
            .to_string()
            .into_bytes(),
    );
    f.expire().await;
    let (status, body) = sign_in(&app, &id_token((B, "b"))).await;
    assert_eq!(
        (status, body["code"].as_str()),
        (StatusCode::UNAUTHORIZED, Some("UNAUTHENTICATED"))
    );
    assert_eq!(counts(&pool).await, (0, 0, 0));

    // Recovery needs no restart: the same request succeeds once the keys are reachable.
    let (status, _) = sign_in(&app, &id_token((A, "a"))).await;
    assert_eq!(status, StatusCode::CREATED);
    assert_eq!(counts(&pool).await, (1, 1, 1));
}
