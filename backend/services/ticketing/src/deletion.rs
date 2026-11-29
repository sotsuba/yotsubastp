//! `DELETE /me` and `POST /me/restore` (ADR 051). A request needs a sign-in from the last
//! `RECENT_MINUTES`, is refused while the account owns SOLD seats for events that have not ended, and
//! otherwise releases open holds, revokes every session and marks the account DELETION_PENDING in one
//! transaction. Signing in within the 14-day grace lets the owner restore. Erasure on day 14 and the
//! provider cleanup are T4.1b.2b.
use crate::{
    auth::{AccessSession, SessionAuth},
    devices::ids,
};
use axum::{Json, extract::State, http::StatusCode};
use platform::{error::ErrorCode, http::ApiError};
use serde_json::{Value, json};
use sqlx::PgPool;
use uuid::Uuid;

const RECENT_MINUTES: i32 = 10;

fn busy(e: sqlx::Error) -> ApiError {
    match e.as_database_error().and_then(|d| d.code()).as_deref() {
        Some("55P03" | "40P01") => ApiError::new(ErrorCode::QuotaBusy),
        _ => e.into(),
    }
}

pub(crate) async fn request(
    State((pool, _)): State<(PgPool, SessionAuth)>,
    AccessSession(c): AccessSession,
) -> Result<(StatusCode, Json<Value>), ApiError> {
    let (account, session) = ids(&c)?;
    crate::session::limit(&pool, &format!("account:{account}"), 30).await?;
    let mut tx = pool.begin().await?;
    sqlx::query("SET LOCAL lock_timeout='1s'")
        .execute(&mut *tx)
        .await?;
    // Exclusive account lock: no hold, confirm or new session can pass while this runs.
    sqlx::query("SELECT id FROM account WHERE id=$1 FOR UPDATE")
        .bind(account)
        .execute(&mut *tx)
        .await
        .map_err(busy)?;
    let (status, recent): (String, bool) = sqlx::query_as(
        "SELECT a.status, s.created_at>clock_timestamp()-make_interval(mins=>$3) FROM account a JOIN session s ON s.account_id=a.id \
         WHERE a.id=$1 AND s.id=$2 AND a.status<>'DELETED' AND s.revoked_at IS NULL AND s.expires_at>clock_timestamp()",
    )
    .bind(account)
    .bind(session)
    .bind(RECENT_MINUTES)
    .fetch_optional(&mut *tx)
    .await?
    .ok_or_else(|| ApiError::new(ErrorCode::Unauthenticated))?;
    if status != "ACTIVE" {
        return Err(ApiError::new(ErrorCode::AccountInactive));
    }
    if !recent {
        return Err(ApiError::new(ErrorCode::RecentSignInRequired));
    }
    let until: Option<String> = sqlx::query_scalar(
        "SELECT to_char(max(e.ends_at) AT TIME ZONE 'UTC','YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') \
         FROM event_seat es JOIN reservation r ON r.id=es.hold_id JOIN event e ON e.id=es.event_id \
         WHERE r.account_id=$1 AND es.status='SOLD' AND e.ends_at>clock_timestamp()",
    )
    .bind(account)
    .fetch_one(&mut *tx)
    .await?;
    if let Some(until) = until {
        let details = json!({ "blockedUntil": until });
        return Err(ApiError::new(ErrorCode::DeletionBlocked)
            .with_details(details.as_object().cloned().unwrap_or_default()));
    }
    // Release open holds. Quota row first, then seats, as holds do (events in id order).
    let held: Vec<(Uuid, Uuid)> = sqlx::query_as("SELECT event_id, id FROM reservation WHERE account_id=$1 AND status='HELD' ORDER BY event_id, id")
        .bind(account).fetch_all(&mut *tx).await?;
    for (event, id) in held {
        sqlx::query(
            "SELECT held FROM event_account WHERE event_id=$1 AND account_id=$2 FOR UPDATE",
        )
        .bind(event)
        .bind(account)
        .fetch_one(&mut *tx)
        .await
        .map_err(busy)?;
        // Recheck under the quota lock: the sweeper (T4.3.1) may have expired it since the list was read.
        let open: bool =
            sqlx::query_scalar("SELECT status='HELD' FROM reservation WHERE id=$1 FOR UPDATE")
                .bind(id)
                .fetch_one(&mut *tx)
                .await
                .map_err(busy)?;
        if !open {
            continue;
        }
        let n = sqlx::query("UPDATE event_seat SET status='AVAILABLE',hold_id=NULL,expires_at=NULL,version=version+1 WHERE hold_id=$1 AND status='HELD'")
            .bind(id).execute(&mut *tx).await.map_err(busy)?.rows_affected();
        let quota = sqlx::query(
            "UPDATE event_account SET held=held-$3 WHERE event_id=$1 AND account_id=$2 AND held>=$3",
        )
        .bind(event)
        .bind(account)
        .bind(n as i16)
        .execute(&mut *tx)
        .await?;
        if quota.rows_affected() != 1 {
            return Err(ApiError::internal("deletion quota mismatch"));
        }
        // An overdue hold ends as EXPIRED, as the sweeper would record it.
        sqlx::query("UPDATE reservation SET status=CASE WHEN expires_at<=clock_timestamp() THEN 'EXPIRED' ELSE 'RELEASED' END WHERE id=$1 AND status='HELD'")
            .bind(id)
            .execute(&mut *tx)
            .await?;
    }
    sqlx::query("UPDATE session SET revoked_at=clock_timestamp() WHERE account_id=$1 AND revoked_at IS NULL")
        .bind(account).execute(&mut *tx).await?;
    let (requested, erase_after): (String, String) = sqlx::query_as(
        "UPDATE account SET status='DELETION_PENDING', deletion_requested_at=clock_timestamp() WHERE id=$1 \
         RETURNING to_char(deletion_requested_at AT TIME ZONE 'UTC','YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"'), \
         to_char((deletion_requested_at+interval '14 days') AT TIME ZONE 'UTC','YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"')",
    )
    .bind(account)
    .fetch_one(&mut *tx)
    .await?;
    tx.commit().await?;
    Ok((
        StatusCode::ACCEPTED,
        Json(
            json!({"status": "DELETION_PENDING", "deletionRequestedAt": requested, "eraseAfter": erase_after}),
        ),
    ))
}

/// Cancels a pending deletion within the grace period. Released holds stay released.
pub(crate) async fn restore(
    State((pool, _)): State<(PgPool, SessionAuth)>,
    AccessSession(c): AccessSession,
) -> Result<StatusCode, ApiError> {
    let (account, session) = ids(&c)?;
    crate::session::limit(&pool, &format!("account:{account}"), 30).await?;
    let mut tx = pool.begin().await?;
    sqlx::query("SELECT id FROM account WHERE id=$1 FOR UPDATE")
        .bind(account)
        .execute(&mut *tx)
        .await?;
    let (status, in_grace): (String, bool) = sqlx::query_as(
        "SELECT a.status, COALESCE(a.deletion_requested_at>clock_timestamp()-interval '14 days',false) FROM account a JOIN session s ON s.account_id=a.id \
         WHERE a.id=$1 AND s.id=$2 AND a.status<>'DELETED' AND s.revoked_at IS NULL AND s.expires_at>clock_timestamp()",
    )
    .bind(account)
    .bind(session)
    .fetch_optional(&mut *tx)
    .await?
    .ok_or_else(|| ApiError::new(ErrorCode::Unauthenticated))?;
    if status == "DELETION_PENDING" {
        if !in_grace {
            return Err(ApiError::new(ErrorCode::AccountInactive));
        }
        sqlx::query("UPDATE account SET status='ACTIVE', deletion_requested_at=NULL WHERE id=$1")
            .bind(account)
            .execute(&mut *tx)
            .await?;
    }
    tx.commit().await?;
    Ok(StatusCode::NO_CONTENT)
}
