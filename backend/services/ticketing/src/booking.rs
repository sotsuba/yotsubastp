//! Hold orchestration and durable, account-scoped create-response replay.
use crate::{auth::AccessSession, session};
use platform::{error::ErrorCode, http::ApiError, id::parse_typeid};
use serde_json::Value;
use sha2::{Digest, Sha256};
use sqlx::{PgPool, Postgres, Transaction};
use ticketing_inventory::hold::{self, Hold};
use uuid::Uuid;

/// Call only with the verified extractor's AccessSession; DB liveness and phone status are rechecked.
pub async fn create(
    pool: &PgPool,
    session: &AccessSession,
    event: Uuid,
    seats: &[String],
) -> Result<Hold, ApiError> {
    let mut tx = pool.begin().await?;
    let account = authorize(&mut tx, session).await?;
    let hold = hold::reserve(&mut tx, account, event, seats).await?;
    tx.commit().await?;
    Ok(hold)
}

async fn authorize(
    tx: &mut Transaction<'_, Postgres>,
    AccessSession(claims): &AccessSession,
) -> Result<Uuid, ApiError> {
    if !session::check(tx, claims).await? {
        return Err(ApiError::new(ErrorCode::PhoneVerificationRequired));
    }
    parse_typeid("acc", &claims.sub)
        .map(Uuid::from_u128)
        .ok_or_else(|| ApiError::new(ErrorCode::Unauthenticated))
}

/// Bounded, indexed cleanup; concurrent callers skip each other's rows.
pub async fn cleanup_keys(pool: &PgPool) -> Result<u64, sqlx::Error> {
    Ok(sqlx::query("DELETE FROM booking_idempotency WHERE (account_id,operation,key) IN (SELECT account_id,operation,key FROM booking_idempotency WHERE expires_at<=clock_timestamp() ORDER BY expires_at LIMIT 1000 FOR UPDATE SKIP LOCKED)")
        .execute(pool).await?.rows_affected())
}
fn in_progress(e: sqlx::Error) -> ApiError {
    if e.as_database_error().and_then(|e| e.code()).as_deref() == Some("55P03") {
        ApiError::new(ErrorCode::RequestInProgress)
    } else {
        e.into()
    }
}
/// Claim, mutation and response share one commit. Errors roll the entire claim back.
pub async fn create_keyed(
    pool: &PgPool,
    session: &AccessSession,
    event: Uuid,
    seats: &[String],
    key: &str,
) -> Result<Value, ApiError> {
    if !(16..=128).contains(&key.len())
        || !key
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'_' | b'-'))
    {
        return Err(ApiError::invalid_field(
            "Idempotency-Key",
            "must be 16..128 letters, digits, underscores or hyphens",
        ));
    }
    let seats = hold::validate(seats)?;
    let canonical = serde_json::to_vec(&(event.to_string(), &seats)).map_err(ApiError::internal)?;
    let fingerprint = Sha256::digest(canonical).to_vec();
    cleanup_keys(pool).await?;
    let mut tx = pool.begin().await?;
    let account = authorize(&mut tx, session).await?;
    sqlx::query("SET LOCAL lock_timeout='1s'")
        .execute(&mut *tx)
        .await?;
    // Expired keys may be reused even if no previous request has run cleanup.
    sqlx::query("DELETE FROM booking_idempotency WHERE account_id=$1 AND operation='createReservation' AND key=$2 AND expires_at<=clock_timestamp()")
        .bind(account).bind(key).execute(&mut *tx).await.map_err(in_progress)?;
    let claim = sqlx::query("INSERT INTO booking_idempotency(account_id,operation,key,request_hash) VALUES($1,'createReservation',$2,$3) ON CONFLICT DO NOTHING")
        .bind(account).bind(key).bind(&fingerprint).execute(&mut *tx).await.map_err(in_progress)?;
    if claim.rows_affected() == 0 {
        let (stored, body): (Vec<u8>,Option<Value>) = sqlx::query_as("SELECT request_hash,response_body FROM booking_idempotency WHERE account_id=$1 AND operation='createReservation' AND key=$2 FOR UPDATE")
            .bind(account).bind(key).fetch_optional(&mut *tx).await.map_err(in_progress)?.ok_or_else(||ApiError::new(ErrorCode::RequestInProgress))?;
        if stored != fingerprint {
            return Err(ApiError::new(ErrorCode::IdempotencyConflict));
        }
        let body = body.ok_or_else(|| ApiError::new(ErrorCode::RequestInProgress))?;
        tx.commit().await?;
        return Ok(body);
    }
    let hold = hold::reserve(&mut tx, account, event, &seats).await?;
    let body = serde_json::to_value(hold).map_err(ApiError::internal)?;
    // 25 h gives a margin beyond the contract's >=24 h across the short commit boundary.
    sqlx::query("WITH stamp AS MATERIALIZED (SELECT clock_timestamp() AS at) UPDATE booking_idempotency SET response_status=201,response_body=$3,completed_at=stamp.at,expires_at=stamp.at+interval '25 hours' FROM stamp WHERE account_id=$1 AND operation='createReservation' AND key=$2")
        .bind(account).bind(key).bind(&body).execute(&mut *tx).await?;
    tx.commit().await?;
    Ok(body)
}
