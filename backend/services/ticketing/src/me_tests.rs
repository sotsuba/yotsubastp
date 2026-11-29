use super::mask;
use crate::auth::{Claims, SessionAuth, TEST_KEY};
use axum::{
    body::Body,
    http::{Request, StatusCode},
};
use http_body_util::BodyExt;
use platform::metrics::Metrics;
use serde_json::{Value, json};
use sqlx::{Executor, PgPool, postgres::PgPoolOptions};
use tower::ServiceExt;
use uuid::Uuid;

async fn me(pool: &PgPool, token: Option<&str>) -> (StatusCode, Value, Option<String>) {
    let app_pool = PgPoolOptions::new()
        .after_connect(|c, _| {
            Box::pin(async move { c.execute("SET ROLE ticketing_app").await.map(|_| ()) })
        })
        .connect_with((*pool.connect_options()).clone())
        .await
        .unwrap();
    let auth = SessionAuth::new(TEST_KEY.as_bytes(), false, false).unwrap();
    let app = crate::router_with_auth(app_pool, Metrics::new(), Some(auth));
    let mut req = Request::get("/api/v1/me").extension(axum::extract::ConnectInfo(
        "127.0.0.2:1234".parse::<std::net::SocketAddr>().unwrap(),
    ));
    if let Some(t) = token {
        req = req.header("authorization", format!("Bearer {t}"));
    }
    let reply = app.oneshot(req.body(Body::empty()).unwrap()).await.unwrap();
    let status = reply.status();
    let cache = reply
        .headers()
        .get("cache-control")
        .map(|v| v.to_str().unwrap().to_owned());
    let bytes = reply.into_body().collect().await.unwrap().to_bytes();
    (
        status,
        serde_json::from_slice(&bytes).unwrap_or(Value::Null),
        cache,
    )
}
/// An account with a phone identity and one live session, as /auth/session leaves it.
async fn account(pool: &PgPool, phone: Option<&str>) -> (Uuid, Uuid, String) {
    let (a, s) = (Uuid::now_v7(), Uuid::now_v7());
    sqlx::query("INSERT INTO account(id,phone_verified,phone) VALUES($1,$2,$3)")
        .bind(a)
        .bind(phone.is_some())
        .bind(phone)
        .execute(pool)
        .await
        .unwrap();
    sqlx::query("INSERT INTO account_identity(issuer,subject,kind,account_id) VALUES('https://securetoken.google.com/p',$1,'phone',$2)")
        .bind(a.to_string()).bind(a).execute(pool).await.unwrap();
    sqlx::query(
        "INSERT INTO session(id,account_id,refresh_hash,device_label) VALUES($1,$2,$3,'t')",
    )
    .bind(s)
    .bind(a)
    .bind([s.as_bytes().as_slice(), s.as_bytes().as_slice()].concat())
    .execute(pool)
    .await
    .unwrap();
    let auth = SessionAuth::new(TEST_KEY.as_bytes(), false, false).unwrap();
    (
        a,
        s,
        auth.sign(&Claims::new(a, s, phone.is_some())).unwrap(),
    )
}

#[test]
fn masks_all_but_the_last_three_digits() {
    assert_eq!(mask("+84912345678"), "+••••••••678");
    assert_eq!(mask("+1234"), "+•234");
}

#[sqlx::test(migrator = "crate::MIGRATOR")]
async fn returns_own_account_without_provider_data(pool: PgPool) {
    let (a, _, token) = account(&pool, Some("+84912345678")).await;
    let (status, body, cache) = me(&pool, Some(&token)).await;
    assert_eq!(status, StatusCode::OK, "{body}");
    assert_eq!(cache.as_deref(), Some("no-store"));
    assert_eq!(
        body,
        json!({"id": platform::id::typeid("acc", a.as_u128()), "status": "ACTIVE", "phoneVerified": true,
            "phoneMasked": "+••••••••678", "methods": [{"kind": "phone"}], "deletionRequestedAt": null})
    );
    assert!(
        !body.to_string().contains(&a.to_string()),
        "provider subject leaked"
    );
    let text = std::fs::read_to_string(concat!(
        env!("CARGO_MANIFEST_DIR"),
        "/../../../contracts/openapi.yaml"
    ))
    .unwrap();
    let doc: Value = serde_norway::from_str(&text).unwrap();
    let schema = json!({"$schema": "https://json-schema.org/draft/2020-12/schema",
        "components": doc["components"], "$ref": "#/components/schemas/Account"});
    let validator = jsonschema::options()
        .should_validate_formats(true)
        .build(&schema)
        .unwrap();
    assert!(
        validator.is_valid(&body),
        "response violates the Account contract"
    );
    let mut bad = body.clone();
    bad["phoneMasked"] = json!("+84912345678");
    assert!(
        !validator.is_valid(&bad),
        "contract must reject an unmasked phone"
    );
}

#[sqlx::test(migrator = "crate::MIGRATOR")]
async fn deletion_pending_is_visible_but_revoked_or_deleted_is_not(pool: PgPool) {
    let (a, s, token) = account(&pool, Some("+84912345678")).await;
    sqlx::query("UPDATE account SET status='DELETION_PENDING', deletion_requested_at='2026-11-29T01:02:03Z'")
        .execute(&pool)
        .await
        .unwrap();
    let (status, body, _) = me(&pool, Some(&token)).await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(body["status"], "DELETION_PENDING");
    assert_eq!(body["deletionRequestedAt"], "2026-11-29T01:02:03.000000Z");

    sqlx::query("UPDATE session SET revoked_at=clock_timestamp() WHERE id=$1")
        .bind(s)
        .execute(&pool)
        .await
        .unwrap();
    assert_eq!(me(&pool, Some(&token)).await.0, StatusCode::UNAUTHORIZED);
    let (_, _, other) = account(&pool, None).await;
    sqlx::query("UPDATE account SET status='DELETED' WHERE id<>$1")
        .bind(a)
        .execute(&pool)
        .await
        .unwrap();
    assert_eq!(me(&pool, Some(&other)).await.0, StatusCode::UNAUTHORIZED);
    assert_eq!(me(&pool, None).await.0, StatusCode::UNAUTHORIZED);
}

#[sqlx::test(migrator = "crate::MIGRATOR")]
async fn a_token_for_another_accounts_session_is_rejected(pool: PgPool) {
    let (a, _, _) = account(&pool, Some("+84912345678")).await;
    let (_, s2, _) = account(&pool, Some("+84912345679")).await;
    // Signed by us but pairing account A with account B's session: must not read A.
    let auth = SessionAuth::new(TEST_KEY.as_bytes(), false, false).unwrap();
    let forged = auth.sign(&Claims::new(a, s2, true)).unwrap();
    assert_eq!(me(&pool, Some(&forged)).await.0, StatusCode::UNAUTHORIZED);
}
