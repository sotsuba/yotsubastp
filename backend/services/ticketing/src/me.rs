//! `GET /api/v1/me`: the caller's own account. Reads the live session in the database, so a revoked
//! session stops here at once. Not limited to ACTIVE: a DELETION_PENDING account must still see its
//! status (restore, T4.1b.2). The phone is masked; the provider subject is never returned.
use crate::auth::{AccessSession, SessionAuth};
use axum::{Json, extract::State};
use platform::{error::ErrorCode, http::ApiError, id::parse_typeid};
use serde::Serialize;
use sqlx::PgPool;
use uuid::Uuid;

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct Me {
    id: String,
    status: String,
    phone_verified: bool,
    phone_masked: Option<String>,
    methods: Vec<Method>,
    deletion_requested_at: Option<String>,
}
#[derive(Serialize)]
pub(crate) struct Method {
    kind: String,
}

/// `+84912345678` → `+••••••••678`: enough to recognise one's own number on a shared screen.
pub(crate) fn mask(phone: &str) -> String {
    let digits = phone.len() - 1;
    format!("+{}{}", "•".repeat(digits - 3), &phone[phone.len() - 3..])
}

pub(crate) async fn get(
    State((pool, _)): State<(PgPool, SessionAuth)>,
    AccessSession(c): AccessSession,
) -> Result<Json<Me>, ApiError> {
    let bad = || ApiError::new(ErrorCode::Unauthenticated);
    let account = Uuid::from_u128(parse_typeid("acc", &c.sub).ok_or_else(bad)?);
    let session = Uuid::from_u128(parse_typeid("ses", &c.sid).ok_or_else(bad)?);
    let (status, phone_verified, phone, deletion_requested_at): (String, bool, Option<String>, Option<String>) =
        sqlx::query_as(r#"SELECT a.status, a.phone_verified, a.phone, to_char(a.deletion_requested_at AT TIME ZONE 'UTC','YYYY-MM-DD"T"HH24:MI:SS.US"Z"') FROM account a JOIN session s ON s.account_id=a.id WHERE a.id=$1 AND s.id=$2 AND a.status<>'DELETED' AND s.revoked_at IS NULL AND s.expires_at>clock_timestamp()"#)
            .bind(account)
            .bind(session)
            .fetch_optional(&pool)
            .await?
            .ok_or_else(bad)?;
    let methods = sqlx::query_scalar::<_, String>(
        "SELECT kind FROM account_identity WHERE account_id=$1 ORDER BY kind",
    )
    .bind(account)
    .fetch_all(&pool)
    .await?
    .into_iter()
    .map(|kind| Method { kind })
    .collect();
    Ok(Json(Me {
        id: c.sub,
        status,
        phone_verified,
        phone_masked: phone.as_deref().map(mask),
        methods,
        deletion_requested_at,
    }))
}

#[cfg(test)]
#[path = "me_tests.rs"]
mod tests;
