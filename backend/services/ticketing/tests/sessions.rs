mod common;
use axum::{
    Json, Router,
    body::Body,
    http::{Request, StatusCode, header},
    routing::get,
};
use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD};
use http_body_util::BodyExt;
use platform::metrics::Metrics;
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use sqlx::PgPool;
use ticketing::auth::{AccessSession, Claims, SessionAuth, TEST_KEY};
use tower::ServiceExt;
use uuid::Uuid;

fn ephemeral_key() -> String {
    use p256::pkcs8::EncodePrivateKey;
    let mut bytes = [0u8; 32];
    getrandom::fill(&mut bytes).unwrap();
    p256::SecretKey::from_slice(&bytes)
        .unwrap()
        .to_pkcs8_pem(Default::default())
        .unwrap()
        .to_string()
}

fn auth() -> SessionAuth {
    SessionAuth::new(TEST_KEY.as_bytes(), true, false).unwrap()
}
fn app(pool: PgPool, auth: SessionAuth) -> Router {
    // Exercise the production extractor through a test-only protected route; /me belongs to T4.1b.1.
    let protected = Router::new()
        .route(
            "/protected",
            get(|AccessSession(c): AccessSession| async move { Json(c) }),
        )
        .layer(axum::Extension(auth.clone()));
    platform::http::layers(
        protected.merge(ticketing::router_with_auth(
            pool,
            Metrics::new(),
            Some(auth),
        )),
        Default::default(),
        Metrics::new(),
    )
}
async fn request(
    app: Router,
    method: &str,
    path: &str,
    token: Option<&str>,
    body: Value,
) -> (StatusCode, Value, axum::http::HeaderMap) {
    let mut req = Request::builder()
        .method(method)
        .uri(path)
        .header(header::CONTENT_TYPE, "application/json");
    if let Some(token) = token {
        req = req.header(header::AUTHORIZATION, format!("Bearer {token}"));
    }
    let reply = app
        .oneshot(req.body(Body::from(body.to_string())).unwrap())
        .await
        .unwrap();
    let status = reply.status();
    let headers = reply.headers().clone();
    let body = reply.into_body().collect().await.unwrap().to_bytes();
    (status, serde_json::from_slice(&body).unwrap(), headers)
}
fn lazy_pool() -> PgPool {
    sqlx::postgres::PgPoolOptions::new()
        .connect_lazy("postgres://unused@127.0.0.1:1/unused")
        .unwrap()
}

#[tokio::test]
async fn tokens_and_jwks_and_401_envelopes() {
    let auth = auth();
    let app = app(lazy_pool(), auth.clone());
    let claims = Claims::new(Uuid::now_v7(), Uuid::now_v7(), true);
    let token = auth.sign(&claims).unwrap();
    let payload: Value = serde_json::from_slice(
        &URL_SAFE_NO_PAD
            .decode(token.split('.').nth(1).unwrap())
            .unwrap(),
    )
    .unwrap();
    let mut fields: Vec<_> = payload
        .as_object()
        .unwrap()
        .keys()
        .map(String::as_str)
        .collect();
    fields.sort();
    assert_eq!(fields, ["aud", "exp", "iat", "iss", "sid", "sub", "ver"]);
    let (status, _, _) = request(app.clone(), "GET", "/protected", Some(&token), Value::Null).await;
    assert_eq!(status, StatusCode::OK);
    let (status, keys, _) = request(
        app.clone(),
        "GET",
        "/.well-known/jwks.json",
        None,
        Value::Null,
    )
    .await;
    assert_eq!(status, StatusCode::OK);
    let jwk: jsonwebtoken::jwk::Jwk = serde_json::from_value(keys["keys"][0].clone()).unwrap();
    assert_eq!(keys["keys"][0]["alg"], "ES256");
    assert!(keys["keys"][0].get("d").is_none());
    let mut validation = jsonwebtoken::Validation::new(jsonwebtoken::Algorithm::ES256);
    validation.set_audience(&["yotsubastp-api"]);
    jsonwebtoken::decode::<Claims>(
        &token,
        &jsonwebtoken::DecodingKey::from_jwk(&jwk).unwrap(),
        &validation,
    )
    .unwrap();
    assert_eq!(
        jsonwebtoken::decode_header(&token).unwrap().kid.as_deref(),
        keys["keys"][0]["kid"].as_str()
    );
    let mut wrong_aud = claims.clone();
    wrong_aud.aud = "other-service".into();
    let mut wrong_issuer = claims.clone();
    wrong_issuer.iss = "other-issuer".into();
    let mut expired = claims.clone();
    expired.iat = 1;
    expired.exp = 2;
    let mut future = claims.clone();
    future.iat += 60;
    future.exp += 60;
    // Same kid and claims, actually signed by an independent key: signature verification must fail.
    let mut known_header = jsonwebtoken::Header::new(jsonwebtoken::Algorithm::ES256);
    known_header.kid = jsonwebtoken::decode_header(&token).unwrap().kid;
    let wrong_key = jsonwebtoken::encode(
        &known_header,
        &claims,
        &jsonwebtoken::EncodingKey::from_ec_pem(ephemeral_key().as_bytes()).unwrap(),
    )
    .unwrap();
    let wrong_algorithm = jsonwebtoken::encode(
        &jsonwebtoken::Header::default(),
        &claims,
        &jsonwebtoken::EncodingKey::from_secret(b"independent-hmac-key").unwrap(),
    )
    .unwrap();
    let mut header = jsonwebtoken::Header::new(jsonwebtoken::Algorithm::ES256);
    header.kid = Some("unknown".into());
    let unknown_kid = jsonwebtoken::encode(
        &header,
        &claims,
        &jsonwebtoken::EncodingKey::from_ec_pem(TEST_KEY.as_bytes()).unwrap(),
    )
    .unwrap();
    for bad in [
        None,
        Some("broken".into()),
        Some(auth.sign(&wrong_aud).unwrap()),
        Some(auth.sign(&wrong_issuer).unwrap()),
        Some(auth.sign(&expired).unwrap()),
        Some(auth.sign(&future).unwrap()),
        Some(wrong_key),
        Some(unknown_kid),
        Some(wrong_algorithm),
    ] {
        let (status, body, headers) = request(
            app.clone(),
            "GET",
            "/protected",
            bad.as_deref(),
            Value::Null,
        )
        .await;
        assert_eq!(status, StatusCode::UNAUTHORIZED, "{body}");
        common::assert_valid("Error", &body);
        assert_eq!(body["code"], "UNAUTHENTICATED");
        assert_eq!(body["requestId"], headers["x-request-id"].to_str().unwrap());
    }
}

#[test]
fn production_rejects_development_configuration() {
    let fresh_key = ephemeral_key();
    assert!(SessionAuth::new(fresh_key.as_bytes(), false, true).is_ok());
    assert!(SessionAuth::new(fresh_key.as_bytes(), true, true).is_err());
    assert!(SessionAuth::from_lookup(|_| None).is_err());
    assert!(SessionAuth::new(TEST_KEY.as_bytes(), false, true).is_err());
    assert!(SessionAuth::new(TEST_KEY.as_bytes(), true, true).is_err());
    assert!(SessionAuth::from_lookup(|name| (name == "APP_ENV").then(|| "typo".into())).is_err());
    assert!(
        SessionAuth::from_lookup(|name| (name == "APP_ENV").then(|| "development".into())).is_ok()
    );
}

#[sqlx::test(migrator = "ticketing::MIGRATOR")]
async fn dev_sessions_persist_as_app_role(pool: PgPool) {
    let pool = common::app_pool(&pool).await;
    let auth = auth();
    let router = app(pool.clone(), auth.clone());
    let body = json!({"subject": "load-buyer-1"});
    let (a, b) = tokio::join!(
        request(router.clone(), "POST", "/dev/session", None, body.clone()),
        request(router.clone(), "POST", "/dev/session", None, body)
    );
    let mut subjects = Vec::new();
    for (status, body, headers) in [a, b] {
        assert_eq!(status, StatusCode::CREATED, "{body}");
        common::assert_valid("SessionTokens", &body);
        assert_eq!(headers[header::CACHE_CONTROL], "no-store");
        let c = auth.verify(body["accessToken"].as_str().unwrap()).unwrap();
        subjects.push(c.sub);
        let refresh = body["refreshToken"].as_str().unwrap();
        assert_eq!(URL_SAFE_NO_PAD.decode(refresh).unwrap().len(), 32);
        let exists: bool = sqlx::query_scalar("SELECT EXISTS(SELECT 1 FROM session WHERE refresh_hash = $1 AND revoked_at IS NULL AND expires_at > clock_timestamp())")
            .bind(Sha256::digest(refresh.as_bytes()).to_vec()).fetch_one(&pool).await.unwrap();
        assert!(exists);
    }
    assert_eq!(subjects[0], subjects[1]);
    let count: i64 = sqlx::query_scalar("SELECT count(*) FROM account")
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!(count, 1);
    let count: i64 = sqlx::query_scalar("SELECT count(*) FROM account_identity")
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!(count, 1);
    let count: i64 = sqlx::query_scalar("SELECT count(*) FROM session")
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!(count, 2);
    let (status, _, _) = request(
        router,
        "POST",
        "/dev/session",
        None,
        json!({"subject": "personal@email"}),
    )
    .await;
    assert_eq!(status, StatusCode::BAD_REQUEST);
    let disabled = SessionAuth::new(TEST_KEY.as_bytes(), false, false).unwrap();
    let (status, _, _) = request(
        app(pool, disabled),
        "POST",
        "/dev/session",
        None,
        json!({"subject": "buyer"}),
    )
    .await;
    assert_eq!(status, StatusCode::NOT_FOUND);
}
