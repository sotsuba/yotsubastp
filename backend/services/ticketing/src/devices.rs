//! Signed-in devices: list the account's live sessions and revoke one (T4.1b.2). A session of
//! another account is indistinguishable from an unknown one (404). Reads work for DELETION_PENDING.
use crate::auth::{AccessSession, SessionAuth};
use axum::{
    Json,
    extract::{Path, State},
    http::StatusCode,
};
use platform::{
    error::ErrorCode,
    http::ApiError,
    id::{parse_typeid, typeid},
};
use serde::Serialize;
use sqlx::PgPool;
use uuid::Uuid;

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct Device {
    id: String,
    device_label: String,
    created_at: String,
    last_used_at: String,
    current: bool,
}
#[derive(Serialize)]
pub(crate) struct Devices {
    items: Vec<Device>,
}

pub(crate) fn ids(c: &crate::auth::Claims) -> Result<(Uuid, Uuid), ApiError> {
    let bad = || ApiError::new(ErrorCode::Unauthenticated);
    Ok((
        Uuid::from_u128(parse_typeid("acc", &c.sub).ok_or_else(bad)?),
        Uuid::from_u128(parse_typeid("ses", &c.sid).ok_or_else(bad)?),
    ))
}

pub(crate) async fn list(
    State((pool, _)): State<(PgPool, SessionAuth)>,
    AccessSession(c): AccessSession,
) -> Result<Json<Devices>, ApiError> {
    let (account, session) = ids(&c)?;
    let rows: Vec<(Uuid, String, String, String)> = sqlx::query_as(
        "SELECT id, device_label, to_char(created_at AT TIME ZONE 'UTC','YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"'), to_char(last_used_at AT TIME ZONE 'UTC','YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"') \
         FROM session WHERE account_id=$1 AND revoked_at IS NULL AND expires_at>clock_timestamp() \
         AND EXISTS (SELECT 1 FROM session c JOIN account a ON a.id=c.account_id WHERE c.id=$2 AND c.account_id=$1 \
           AND c.revoked_at IS NULL AND c.expires_at>clock_timestamp() AND a.status<>'DELETED') \
         ORDER BY last_used_at DESC, id",
    )
    .bind(account)
    .bind(session)
    .fetch_all(&pool)
    .await?;
    if !rows.iter().any(|r| r.0 == session) {
        return Err(ApiError::new(ErrorCode::Unauthenticated));
    }
    Ok(Json(Devices {
        items: rows
            .into_iter()
            .map(|(id, device_label, created_at, last_used_at)| Device {
                id: typeid("ses", id.as_u128()),
                device_label,
                created_at,
                last_used_at,
                current: id == session,
            })
            .collect(),
    }))
}

pub(crate) async fn revoke(
    State((pool, _)): State<(PgPool, SessionAuth)>,
    AccessSession(c): AccessSession,
    Path(raw): Path<String>,
) -> Result<StatusCode, ApiError> {
    let (account, session) = ids(&c)?;
    let target = parse_typeid("ses", &raw)
        .map(Uuid::from_u128)
        .ok_or_else(ApiError::not_found)?;
    crate::session::limit(&pool, &format!("account:{account}"), 30).await?;
    let mut tx = pool.begin().await?;
    // Same lock order as sign-out and deletion: account first, then its sessions.
    sqlx::query("SELECT id FROM account WHERE id=$1 FOR UPDATE")
        .bind(account)
        .execute(&mut *tx)
        .await?;
    let live: Option<Uuid> = sqlx::query_scalar("SELECT id FROM session WHERE id=$1 AND account_id=$2 AND revoked_at IS NULL AND expires_at>clock_timestamp()")
        .bind(session).bind(account).fetch_optional(&mut *tx).await?;
    live.ok_or_else(|| ApiError::new(ErrorCode::Unauthenticated))?;
    // Revoking an already revoked or expired session of the caller succeeds (idempotent).
    let owned: bool =
        sqlx::query_scalar("SELECT EXISTS(SELECT 1 FROM session WHERE id=$1 AND account_id=$2)")
            .bind(target)
            .bind(account)
            .fetch_one(&mut *tx)
            .await?;
    if !owned {
        return Err(ApiError::not_found());
    }
    sqlx::query(
        "UPDATE session SET revoked_at=clock_timestamp() WHERE id=$1 AND revoked_at IS NULL",
    )
    .bind(target)
    .execute(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}
