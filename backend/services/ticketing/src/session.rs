//! Refresh families, revocation and the transaction guard shared by future booking writes.
use crate::auth::{AccessSession, Claims, SessionAuth, Tokens};
use axum::{
    Json, Router,
    extract::{ConnectInfo, Request, State},
    http::{StatusCode, header},
    middleware::{self, Next},
    response::{IntoResponse, Response},
    routing::post,
};
use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD};
use platform::{error::ErrorCode, http::ApiError, id::parse_typeid};
use serde::Deserialize;
use sha2::{Digest, Sha256};
use sqlx::{PgPool, Postgres, Transaction};
use std::net::SocketAddr;
use uuid::Uuid;

fn bad() -> ApiError {
    ApiError::new(ErrorCode::Unauthenticated)
}
fn hash(token: &str) -> Vec<u8> {
    Sha256::digest(token.as_bytes()).to_vec()
}

/// Account first, session second: sign-out-all and writes use this order too. Shared locks
/// stay held until the caller commits, so revocation cannot pass a live write's check.
pub async fn check(tx: &mut Transaction<'_, Postgres>, c: &Claims) -> Result<bool, ApiError> {
    let account = Uuid::from_u128(parse_typeid("acc", &c.sub).ok_or_else(bad)?);
    let session = Uuid::from_u128(parse_typeid("ses", &c.sid).ok_or_else(bad)?);
    let verified = sqlx::query_scalar(
        "SELECT phone_verified FROM account WHERE id=$1 AND status='ACTIVE' FOR SHARE",
    )
    .bind(account)
    .fetch_optional(&mut **tx)
    .await?
    .ok_or_else(bad)?;
    sqlx::query_scalar::<_, Uuid>("SELECT id FROM session WHERE id=$1 AND account_id=$2 AND revoked_at IS NULL AND expires_at>clock_timestamp() FOR SHARE")
        .bind(session).bind(account).fetch_optional(&mut **tx).await?.ok_or_else(bad)?;
    // Evaluate the database clock after any lock wait, rather than before it.
    let live: bool =
        sqlx::query_scalar("SELECT expires_at>clock_timestamp() FROM session WHERE id=$1")
            .bind(session)
            .fetch_one(&mut **tx)
            .await?;
    if !live {
        return Err(bad());
    }
    Ok(verified)
}

// Fixed one-minute windows, shared across processes/restarts. Expired IP keys are removed;
// raw client addresses are never persisted. Count rejected attempts outside mutation transactions.
pub(crate) async fn limit(pool: &PgPool, key: &str, max: i32) -> Result<(), ApiError> {
    sqlx::query("DELETE FROM auth_rate WHERE until_at <= clock_timestamp()")
        .execute(pool)
        .await?;
    let used: i32 = sqlx::query_scalar("INSERT INTO auth_rate(key,until_at,used) VALUES ($1,clock_timestamp()+interval '1 minute',1) ON CONFLICT(key) DO UPDATE SET used=CASE WHEN auth_rate.until_at<=clock_timestamp() THEN 1 ELSE LEAST(auth_rate.used+1,1000000) END, until_at=CASE WHEN auth_rate.until_at<=clock_timestamp() THEN clock_timestamp()+interval '1 minute' ELSE auth_rate.until_at END RETURNING used")
        .bind(URL_SAFE_NO_PAD.encode(Sha256::digest(key.as_bytes()))).fetch_one(pool).await?;
    if used > max {
        return Err(ApiError::new(ErrorCode::RateLimited));
    }
    Ok(())
}
pub(crate) async fn ip_limit(
    State((pool, auth)): State<(PgPool, SessionAuth)>,
    request: Request,
    next: Next,
) -> Result<Response, ApiError> {
    let peer = request
        .extensions()
        .get::<ConnectInfo<SocketAddr>>()
        .map(|p| p.0.ip());
    let ip = if peer.is_some() && peer == auth.tunnel_peer() {
        request
            .headers()
            .get("cf-connecting-ip")
            .and_then(|v| v.to_str().ok())
            .and_then(|v| v.parse().ok())
            .ok_or_else(|| {
                ApiError::invalid_field("CF-Connecting-IP", "valid tunnel client IP required")
            })?
    } else {
        peer.ok_or_else(|| ApiError::internal("missing transport peer"))?
    };
    limit(&pool, &format!("ip:{ip}"), 60).await?;
    Ok(next.run(request).await)
}
#[derive(Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct Refresh {
    refresh_token: String,
}
async fn refresh(
    State((pool, auth)): State<(PgPool, SessionAuth)>,
    Json(input): Json<Refresh>,
) -> Result<Response, ApiError> {
    let token = &input.refresh_token;
    if token.len() != 43
        || !token
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_'))
    {
        return Err(bad());
    }
    let digest = hash(token);
    let found: Option<(Uuid,Uuid)> = sqlx::query_as("SELECT id,account_id FROM session WHERE refresh_hash=$1 UNION SELECT s.id,s.account_id FROM session s JOIN session_refresh r ON r.session_id=s.id WHERE r.hash=$1")
        .bind(&digest).fetch_optional(&pool).await?;
    let (sid, aid) = found.ok_or_else(bad)?;
    limit(&pool, &format!("account:{aid}"), 30).await?;
    let mut tx = pool.begin().await?;
    let verified: bool = sqlx::query_scalar(
        "SELECT phone_verified FROM account WHERE id=$1 AND status='ACTIVE' FOR SHARE",
    )
    .bind(aid)
    .fetch_optional(&mut *tx)
    .await?
    .ok_or_else(bad)?;
    let current: Vec<u8>=sqlx::query_scalar("SELECT refresh_hash FROM session WHERE id=$1 AND revoked_at IS NULL AND expires_at>clock_timestamp() FOR UPDATE").bind(sid).fetch_optional(&mut *tx).await?.ok_or_else(bad)?;
    let live: bool =
        sqlx::query_scalar("SELECT expires_at>clock_timestamp() FROM session WHERE id=$1")
            .bind(sid)
            .fetch_one(&mut *tx)
            .await?;
    if !live {
        return Err(bad());
    }
    let successor = auth.successor(token);
    if current == digest {
        sqlx::query("INSERT INTO session_refresh(hash,session_id,successor_hash) VALUES($1,$2,$3)")
            .bind(&digest)
            .bind(sid)
            .bind(hash(&successor))
            .execute(&mut *tx)
            .await?;
        sqlx::query(
            "UPDATE session SET refresh_hash=$2,last_used_at=clock_timestamp() WHERE id=$1",
        )
        .bind(sid)
        .bind(hash(&successor))
        .execute(&mut *tx)
        .await?;
    } else {
        let grace: bool=sqlx::query_scalar("SELECT EXISTS(SELECT 1 FROM session_refresh WHERE hash=$1 AND session_id=$2 AND successor_hash=$3 AND rotated_at>clock_timestamp()-interval '30 seconds')")
            .bind(&digest).bind(sid).bind(hash(&successor)).fetch_one(&mut *tx).await?;
        if !grace {
            sqlx::query("UPDATE session SET revoked_at=clock_timestamp() WHERE id=$1")
                .bind(sid)
                .execute(&mut *tx)
                .await?;
            tx.commit().await?;
            return Err(bad());
        }
    }
    let access_token = auth.sign(&Claims::new(aid, sid, verified))?;
    tx.commit().await?;
    Ok((
        [(header::CACHE_CONTROL, "no-store")],
        Json(Tokens {
            access_token,
            refresh_token: successor,
            token_type: "Bearer",
            expires_in: 900,
        }),
    )
        .into_response())
}
#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct Signout {
    #[serde(default)]
    all: bool,
}
async fn signout(
    State((pool, _)): State<(PgPool, SessionAuth)>,
    AccessSession(c): AccessSession,
    Json(input): Json<Signout>,
) -> Result<StatusCode, ApiError> {
    let aid = Uuid::from_u128(parse_typeid("acc", &c.sub).ok_or_else(bad)?);
    limit(&pool, &format!("account:{aid}"), 30).await?;
    let mut tx = pool.begin().await?;
    // Exclusive account lock serializes all-device sign-out against session creation and writes.
    sqlx::query("SELECT id FROM account WHERE id=$1 FOR UPDATE")
        .bind(aid)
        .execute(&mut *tx)
        .await?;
    check(&mut tx, &c).await?;
    sqlx::query("UPDATE session SET revoked_at=clock_timestamp() WHERE account_id=$1 AND ($2 OR id=$3) AND revoked_at IS NULL")
        .bind(aid).bind(input.all).bind(Uuid::from_u128(parse_typeid("ses",&c.sid).ok_or_else(bad)?)).execute(&mut *tx).await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}
pub(crate) fn routes(pool: PgPool, auth: SessionAuth) -> Router<(PgPool, SessionAuth)> {
    let mut router = Router::new()
        .route("/api/v1/auth/refresh", post(refresh))
        .route("/api/v1/auth/signout", post(signout))
        .route(
            "/api/v1/me",
            axum::routing::get(crate::me::get).delete(crate::deletion::request),
        )
        .route("/api/v1/me/restore", post(crate::deletion::restore))
        .route(
            "/api/v1/me/sessions",
            axum::routing::get(crate::devices::list),
        )
        .route(
            "/api/v1/me/sessions/{session_id}",
            axum::routing::delete(crate::devices::revoke),
        );
    if auth.firebase().is_some() {
        router = router.route("/api/v1/auth/session", post(crate::identity::exchange));
    }
    router.route_layer(middleware::from_fn_with_state((pool, auth), ip_limit))
}
