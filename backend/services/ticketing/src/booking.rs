//! Atomic hold entry point. The public route waits for T4.2.4's durable retry handling.
use crate::{auth::AccessSession, session};
use platform::{error::ErrorCode, http::ApiError, id::parse_typeid};
use sqlx::PgPool;
use ticketing_inventory::hold::{self, Hold};
use uuid::Uuid;

/// Call only with the verified extractor's AccessSession; DB liveness and phone status are rechecked.
pub async fn create(
    pool: &PgPool,
    AccessSession(claims): &AccessSession,
    event: Uuid,
    seats: &[String],
) -> Result<Hold, ApiError> {
    let mut tx = pool.begin().await?;
    if !session::check(&mut tx, claims).await? {
        return Err(ApiError::new(ErrorCode::PhoneVerificationRequired));
    }
    let account = Uuid::from_u128(
        parse_typeid("acc", &claims.sub)
            .ok_or_else(|| ApiError::new(ErrorCode::Unauthenticated))?,
    );
    let hold = hold::reserve(&mut tx, account, event, seats).await?;
    tx.commit().await?;
    Ok(hold)
}
