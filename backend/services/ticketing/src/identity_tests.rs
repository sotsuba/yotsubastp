use crate::{
    auth::{SessionAuth, TEST_KEY},
    firebase::tests::{A, Fixture, claims, token},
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
use tower::ServiceExt;

pub(crate) const PHONE: &str = "+16505550123";

/// The service runs as `ticketing_app`; the allowlist is written by the owner (tests: superuser).
pub(crate) async fn setup(pool: &PgPool, allow: &[&str]) -> (Router, Fixture, PgPool) {
    for phone in allow {
        sqlx::query("INSERT INTO pilot_phone_allowlist(phone) VALUES($1)")
            .bind(phone)
            .execute(pool)
            .await
            .unwrap();
    }
    let app_pool = PgPoolOptions::new()
        .after_connect(|c, _| {
            Box::pin(async move { c.execute("SET ROLE ticketing_app").await.map(|_| ()) })
        })
        .connect_with((*pool.connect_options()).clone())
        .await
        .unwrap();
    let f = Fixture::new().await;
    let auth = SessionAuth::new(TEST_KEY.as_bytes(), false, false)
        .unwrap()
        .with_firebase(f.verifier.clone());
    let app = crate::router_with_auth(app_pool.clone(), Metrics::new(), Some(auth));
    (app, f, app_pool)
}
fn identity(sub: &str, phone: &str) -> String {
    let mut c = claims();
    c["sub"] = json!(sub);
    c["phone_number"] = json!(phone);
    c["firebase"]["identities"]["phone"] = json!([phone]);
    token(&c, A, "a")
}
async fn exchange(app: &Router, body: Value) -> (StatusCode, Value) {
    let reply = app
        .clone()
        .oneshot(
            Request::post("/api/v1/auth/session")
                .extension(axum::extract::ConnectInfo(
                    "127.0.0.2:1234".parse::<std::net::SocketAddr>().unwrap(),
                ))
                .header("content-type", "application/json")
                .body(Body::from(body.to_string()))
                .unwrap(),
        )
        .await
        .unwrap();
    let status = reply.status();
    if status == StatusCode::CREATED {
        assert_eq!(reply.headers()["cache-control"], "no-store");
    }
    let bytes = reply.into_body().collect().await.unwrap().to_bytes();
    (
        status,
        serde_json::from_slice(&bytes).unwrap_or(Value::Null),
    )
}
pub(crate) async fn sign_in(app: &Router, sub: &str, phone: &str) -> (StatusCode, Value) {
    exchange(
        app,
        json!({"idToken": identity(sub, phone), "deviceLabel": "Pixel"}),
    )
    .await
}
pub(crate) async fn counts(pool: &PgPool) -> (i64, i64, i64) {
    sqlx::query_as("SELECT (SELECT count(*) FROM account),(SELECT count(*) FROM account_identity),(SELECT count(*) FROM session)")
        .fetch_one(pool)
        .await
        .unwrap()
}
fn account_of(body: &Value) -> String {
    let auth = SessionAuth::new(TEST_KEY.as_bytes(), false, false).unwrap();
    let claims = auth.verify(body["accessToken"].as_str().unwrap()).unwrap();
    assert!(claims.ver, "phone sign-in yields a verified session");
    claims.sub
}

#[sqlx::test(migrator = "crate::MIGRATOR")]
async fn closed_by_default_and_outside_allowlist(pool: PgPool) {
    let (app, _f, _) = setup(&pool, &[]).await;
    let (status, body) = sign_in(&app, "user-1", PHONE).await;
    assert_eq!(status, StatusCode::FORBIDDEN);
    assert_eq!(body["code"], "ACCOUNT_NOT_ALLOWED");
    let (app, _f, _) = setup(&pool, &["+16505550999"]).await;
    assert_eq!(
        sign_in(&app, "user-1", PHONE).await.0,
        StatusCode::FORBIDDEN
    );
    assert_eq!(counts(&pool).await, (0, 0, 0));
}

#[sqlx::test(migrator = "crate::MIGRATOR")]
async fn creates_then_reuses_account_and_the_service_cannot_edit_the_allowlist(pool: PgPool) {
    let (app, _f, app_pool) = setup(&pool, &[PHONE]).await;
    let (status, first) = sign_in(&app, "user-1", PHONE).await;
    assert_eq!(status, StatusCode::CREATED, "{first}");
    assert_eq!(first["refreshToken"].as_str().unwrap().len(), 43);
    assert_eq!(
        (first["tokenType"].as_str(), first["expiresIn"].as_u64()),
        (Some("Bearer"), Some(900))
    );
    let (status, again) = sign_in(&app, "user-1", PHONE).await;
    assert_eq!(status, StatusCode::CREATED);
    assert_eq!(account_of(&first), account_of(&again));
    assert_ne!(first["refreshToken"], again["refreshToken"]);
    assert_eq!(counts(&pool).await, (1, 1, 2));
    let (phone, label): (String, String) = sqlx::query_as(
        "SELECT a.phone, s.device_label FROM account a JOIN session s ON s.account_id=a.id LIMIT 1",
    )
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!((phone.as_str(), label.as_str()), (PHONE, "Pixel"));
    // Least privilege: only the admin path (T4.1b.1d) may add or remove entries; no in-place edits.
    let denied = sqlx::query("UPDATE pilot_phone_allowlist SET phone='+16505550100'")
        .execute(&app_pool)
        .await;
    assert!(denied.is_err());
}

#[sqlx::test(migrator = "crate::MIGRATOR")]
async fn phone_owned_by_another_identity_is_a_conflict_not_a_link(pool: PgPool) {
    let (app, _f, _) = setup(&pool, &[PHONE, "+16505550124"]).await;
    assert_eq!(sign_in(&app, "user-1", PHONE).await.0, StatusCode::CREATED);
    let (status, body) = sign_in(&app, "user-2", PHONE).await;
    assert_eq!(status, StatusCode::CONFLICT);
    assert_eq!(body["code"], "IDENTITY_CONFLICT");
    assert_eq!(counts(&pool).await, (1, 1, 1));
    // user-2 on its own number gets a separate account; user-1 then cannot move onto it.
    assert_eq!(
        sign_in(&app, "user-2", "+16505550124").await.0,
        StatusCode::CREATED
    );
    assert_eq!(
        sign_in(&app, "user-1", "+16505550124").await.0,
        StatusCode::CONFLICT
    );
    assert_eq!(counts(&pool).await, (2, 2, 2));
}

#[sqlx::test(migrator = "crate::MIGRATOR")]
async fn changed_firebase_number_moves_to_a_free_allowlisted_number(pool: PgPool) {
    let (app, _f, _) = setup(&pool, &[PHONE, "+16505550125"]).await;
    let (_, first) = sign_in(&app, "user-1", PHONE).await;
    let (status, moved) = sign_in(&app, "user-1", "+16505550125").await;
    assert_eq!(status, StatusCode::CREATED);
    assert_eq!(account_of(&first), account_of(&moved));
    let phone: String = sqlx::query_scalar("SELECT phone FROM account")
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!(phone, "+16505550125");
    // The old number is free again for a different identity.
    assert_eq!(sign_in(&app, "user-2", PHONE).await.0, StatusCode::CREATED);
}

#[sqlx::test(migrator = "crate::MIGRATOR")]
async fn parallel_exchanges_create_one_account(pool: PgPool) {
    let (app, _f, _) = setup(&pool, &[PHONE]).await;
    let same: Vec<_> = (0..8)
        .map(|_| spawn_sign_in(&app, "user-1", PHONE))
        .collect();
    for (status, body) in futures_join(same).await {
        assert_eq!(status, StatusCode::CREATED, "{body}");
    }
    assert_eq!(counts(&pool).await, (1, 1, 8));
    // Different identities racing for one new number: exactly one wins.
    let other = "+16505550126";
    sqlx::query("INSERT INTO pilot_phone_allowlist(phone) VALUES($1)")
        .bind(other)
        .execute(&pool)
        .await
        .unwrap();
    let racers: Vec<_> = (0..6)
        .map(|i| spawn_sign_in(&app, if i % 2 == 0 { "racer-a" } else { "racer-b" }, other))
        .collect();
    let results = futures_join(racers).await;
    let won: Vec<_> = results
        .iter()
        .filter(|r| r.0 == StatusCode::CREATED)
        .collect();
    assert!(
        results
            .iter()
            .all(|r| r.0 == StatusCode::CREATED || r.1["code"] == "IDENTITY_CONFLICT")
    );
    let winners: std::collections::HashSet<_> = won.iter().map(|r| account_of(&r.1)).collect();
    assert_eq!(winners.len(), 1);
    assert_eq!(counts(&pool).await.0, 2);
}

/// ADR 051: a pending deletion can sign in during its 14-day grace (to restore), not after it.
#[sqlx::test(migrator = "crate::MIGRATOR")]
async fn pending_deletion_signs_in_only_within_the_grace(pool: PgPool) {
    let (app, _f, _) = setup(&pool, &[PHONE]).await;
    assert_eq!(sign_in(&app, "u", PHONE).await.0, StatusCode::CREATED);
    for (age, expected) in [
        ("13 days", StatusCode::CREATED),
        ("15 days", StatusCode::FORBIDDEN),
    ] {
        sqlx::query("UPDATE account SET status='DELETION_PENDING', deletion_requested_at=clock_timestamp()-$1::interval")
            .bind(age)
            .execute(&pool)
            .await
            .unwrap();
        assert_eq!(sign_in(&app, "u", PHONE).await.0, expected, "{age}");
    }
}

#[sqlx::test(migrator = "crate::MIGRATOR")]
async fn rejects_bad_tokens_inactive_accounts_and_provider_outage(pool: PgPool) {
    let (app, f, _) = setup(&pool, &[PHONE]).await;
    let (status, body) = exchange(&app, json!({"idToken": "broken"})).await;
    assert_eq!(
        (status, body["code"].as_str()),
        (StatusCode::UNAUTHORIZED, Some("UNAUTHENTICATED"))
    );
    for label in ["", "x\ny", &"x".repeat(65)] {
        let body = json!({"idToken": identity("user-1", PHONE), "deviceLabel": label});
        assert_eq!(exchange(&app, body).await.0, StatusCode::BAD_REQUEST);
    }
    assert_eq!(
        exchange(&app, json!({"idToken": "x", "extra": 1}))
            .await
            .0
            .as_u16()
            / 100,
        4
    );
    assert_eq!(counts(&pool).await, (0, 0, 0));

    assert_eq!(
        exchange(&app, json!({"idToken": identity("user-1", PHONE)}))
            .await
            .0,
        StatusCode::CREATED
    );
    sqlx::query("UPDATE account SET status='DELETION_PENDING'")
        .execute(&pool)
        .await
        .unwrap();
    let (status, body) = sign_in(&app, "user-1", PHONE).await;
    assert_eq!(
        (status, body["code"].as_str()),
        (StatusCode::FORBIDDEN, Some("ACCOUNT_INACTIVE"))
    );
    assert_eq!(counts(&pool).await.2, 1);

    // Keys expired and Google down: fail closed with a retryable 503, nothing written.
    f.respond(503, "max-age=3600", b"down".to_vec());
    f.expire().await;
    let (status, body) = sign_in(&app, "user-3", PHONE).await;
    assert_eq!(
        (status, body["code"].as_str()),
        (StatusCode::SERVICE_UNAVAILABLE, Some("UNAVAILABLE"))
    );
    assert_eq!(counts(&pool).await, (1, 1, 1));
}

#[tokio::test]
async fn route_is_absent_without_a_firebase_project() {
    let pool = PgPoolOptions::new()
        .connect_lazy("postgres://unused@127.0.0.1:1/unused")
        .unwrap();
    let auth = SessionAuth::new(TEST_KEY.as_bytes(), false, false).unwrap();
    let app = crate::router_with_auth(pool, Metrics::new(), Some(auth));
    assert_eq!(
        exchange(&app, json!({"idToken": "x"})).await.0,
        StatusCode::NOT_FOUND
    );
}

pub(crate) fn spawn_sign_in(
    app: &Router,
    sub: &'static str,
    phone: &'static str,
) -> impl std::future::Future<Output = (StatusCode, Value)> + Send + 'static {
    let app = app.clone();
    async move { sign_in(&app, sub, phone).await }
}
pub(crate) async fn futures_join<
    F: std::future::Future<Output = (StatusCode, Value)> + Send + 'static,
>(
    futures: Vec<F>,
) -> Vec<(StatusCode, Value)> {
    let tasks: Vec<_> = futures.into_iter().map(tokio::spawn).collect();
    let mut out = Vec::new();
    for t in tasks {
        out.push(t.await.unwrap());
    }
    out
}
