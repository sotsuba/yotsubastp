//! `POST /api/v1/auth/session`: a verified Firebase phone identity becomes a local session.
//! Accounts are found by issuer+subject only, never by phone; a phone owned by another account is
//! a conflict, not a link (ADR 051). Never log the token, phone or provider subject.
use crate::{
    auth::{Claims, SessionAuth, Tokens},
    firebase::VerifyError,
    session::limit,
};
use axum::{
    Json,
    extract::State,
    http::{StatusCode, header},
    response::{IntoResponse, Response},
};
use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD};
use platform::{error::ErrorCode, http::ApiError};
use serde::Deserialize;
use sha2::{Digest, Sha256};
use sqlx::PgPool;
use uuid::Uuid;

#[derive(Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub(crate) struct Exchange {
    id_token: String,
    #[serde(default)]
    device_label: Option<String>,
}

fn conflict(e: sqlx::Error) -> ApiError {
    // The advisory lock serializes same-phone exchanges; the unique indexes remain the backstop.
    match &e {
        sqlx::Error::Database(d) if d.code().as_deref() == Some("23505") => {
            ApiError::new(ErrorCode::IdentityConflict)
        }
        _ => e.into(),
    }
}

pub(crate) async fn exchange(
    State((pool, auth)): State<(PgPool, SessionAuth)>,
    Json(input): Json<Exchange>,
) -> Result<Response, ApiError> {
    let label = match input.device_label {
        None => "Unnamed device".to_owned(),
        Some(l) if (1..=64).contains(&l.chars().count()) && !l.chars().any(char::is_control) => l,
        Some(_) => {
            return Err(ApiError::invalid_field(
                "deviceLabel",
                "use 1–64 characters without control characters",
            ));
        }
    };
    let verifier = auth.firebase().ok_or_else(ApiError::not_found)?;
    let id = verifier
        .verify(&input.id_token)
        .await
        .map_err(|e| match e {
            VerifyError::InvalidToken => ApiError::new(ErrorCode::Unauthenticated),
            VerifyError::Unavailable | VerifyError::Configuration => {
                ApiError::new(ErrorCode::Unavailable)
            }
        })?;
    limit(&pool, &format!("phone:{}", id.phone), 30).await?;

    let mut random = [0u8; 32];
    getrandom::fill(&mut random).map_err(|_| ApiError::internal("session entropy unavailable"))?;
    let refresh_token = URL_SAFE_NO_PAD.encode(random);

    let mut tx = pool.begin().await?;
    // One phone, one exchange at a time: same-identity repeats and different identities claiming
    // the same number cannot both create an account.
    sqlx::query("SELECT pg_advisory_xact_lock(hashtextextended($1, 0))")
        .bind(format!("phone:{}", id.phone))
        .execute(&mut *tx)
        .await?;
    let allowed: bool =
        sqlx::query_scalar("SELECT EXISTS(SELECT 1 FROM pilot_phone_allowlist WHERE phone=$1)")
            .bind(&id.phone)
            .fetch_one(&mut *tx)
            .await?;
    if !allowed {
        return Err(ApiError::new(ErrorCode::AccountNotAllowed));
    }
    let owner: Option<Uuid> = sqlx::query_scalar("SELECT id FROM account WHERE phone=$1")
        .bind(&id.phone)
        .fetch_optional(&mut *tx)
        .await?;
    let mapped: Option<Uuid> = sqlx::query_scalar(
        "SELECT account_id FROM account_identity WHERE issuer=$1 AND subject=$2",
    )
    .bind(&id.issuer)
    .bind(&id.subject)
    .fetch_optional(&mut *tx)
    .await?;
    let account = match (mapped, owner) {
        (Some(a), Some(o)) if a != o => return Err(ApiError::new(ErrorCode::IdentityConflict)),
        (None, Some(_)) => return Err(ApiError::new(ErrorCode::IdentityConflict)),
        (Some(a), _) => a,
        (None, None) => {
            let a = Uuid::now_v7();
            sqlx::query("INSERT INTO account (id, phone_verified, phone) VALUES ($1, true, $2)")
                .bind(a)
                .bind(&id.phone)
                .execute(&mut *tx)
                .await
                .map_err(conflict)?;
            sqlx::query("INSERT INTO account_identity (issuer, subject, kind, account_id) VALUES ($1, $2, 'phone', $3)")
                .bind(&id.issuer).bind(&id.subject).bind(a).execute(&mut *tx).await.map_err(conflict)?;
            a
        }
    };
    // Exclusive account lock: same order as sign-out-all, so a new session cannot slip past it.
    // A pending deletion may sign in during its 14-day grace to restore the account (ADR 051); the
    // session cannot write (writes need ACTIVE) until POST /me/restore.
    let usable: bool = sqlx::query_scalar("SELECT COALESCE(status='ACTIVE' OR (status='DELETION_PENDING' AND deletion_requested_at>clock_timestamp()-interval '14 days'),false) FROM account WHERE id=$1 FOR UPDATE")
        .bind(account)
        .fetch_one(&mut *tx)
        .await?;
    if !usable {
        return Err(ApiError::new(ErrorCode::AccountInactive));
    }
    if mapped.is_some() && owner.is_none() {
        // The Firebase user changed its number; the new number is free (checked under the lock).
        sqlx::query("UPDATE account SET phone=$2, phone_verified=true WHERE id=$1")
            .bind(account)
            .bind(&id.phone)
            .execute(&mut *tx)
            .await
            .map_err(conflict)?;
    }
    let session = Uuid::now_v7();
    sqlx::query(
        "INSERT INTO session (id, account_id, refresh_hash, device_label) VALUES ($1, $2, $3, $4)",
    )
    .bind(session)
    .bind(account)
    .bind(Sha256::digest(refresh_token.as_bytes()).to_vec())
    .bind(&label)
    .execute(&mut *tx)
    .await?;
    let access_token = auth.sign(&Claims::new(account, session, true))?;
    tx.commit().await?;
    Ok((
        StatusCode::CREATED,
        [(header::CACHE_CONTROL, "no-store")],
        Json(Tokens {
            access_token,
            refresh_token,
            token_type: "Bearer",
            expires_in: 900,
        }),
    )
        .into_response())
}

#[cfg(test)]
#[path = "identity_tests.rs"]
pub(crate) mod tests;
