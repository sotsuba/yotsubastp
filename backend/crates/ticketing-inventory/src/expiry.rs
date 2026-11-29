//! Reclaim overdue holds (T4.3.1): inline when a buyer or owner meets one, and by the batched sweeper.
//! The reservation's `expires_at`, compared with the DB clock after the locks are taken, is the only
//! deadline; `event_seat.expires_at` is an index copy.
use crate::reservation::{Outcome, busy, settle};
use platform::{error::ErrorCode, http::ApiError};
use sqlx::{PgPool, Postgres, Transaction};
use uuid::Uuid;

/// Expire one hold if it is still HELD and overdue. Returns `false` (no change) otherwise.
///
/// Locks in the owner-transition order (quota, reservation, seats), each `NOWAIT`, so reclaiming never
/// waits inside another request's transaction and cannot join a wait cycle. A lock conflict becomes
/// `busy` and, like every error here, aborts the caller's transaction.
pub async fn expire(
    tx: &mut Transaction<'_, Postgres>,
    id: Uuid,
    busy_code: ErrorCode,
) -> Result<bool, ApiError> {
    let Some((event, account)): Option<(Uuid, Uuid)> =
        sqlx::query_as("SELECT event_id,account_id FROM reservation WHERE id=$1")
            .bind(id)
            .fetch_optional(&mut **tx)
            .await?
    else {
        return Ok(false);
    };
    sqlx::query(
        "SELECT held FROM event_account WHERE event_id=$1 AND account_id=$2 FOR UPDATE NOWAIT",
    )
    .bind(event)
    .bind(account)
    .fetch_one(&mut **tx)
    .await
    .map_err(|e| busy(e, busy_code))?;
    let due: bool = sqlx::query_scalar("SELECT status='HELD' AND expires_at<=clock_timestamp() FROM reservation WHERE id=$1 FOR UPDATE NOWAIT")
        .bind(id)
        .fetch_one(&mut **tx)
        .await
        .map_err(|e| busy(e, busy_code))?;
    if !due {
        return Ok(false);
    }
    let seats: Vec<String> = sqlx::query_scalar("SELECT seat_id FROM event_seat WHERE hold_id=$1 AND status='HELD' ORDER BY seat_id COLLATE \"C\" FOR UPDATE NOWAIT")
        .bind(id)
        .fetch_all(&mut **tx)
        .await
        .map_err(|e| busy(e, busy_code))?;
    // Overdue stays overdue (the DB clock only moves forward), so no recheck after the seat locks.
    settle(tx, id, event, account, seats.len(), Outcome::Expired).await?;
    Ok(true)
}

/// Expire the account's own overdue holds on an event before its quota is checked. The caller holds
/// the account's quota row lock.
pub async fn expire_own(
    tx: &mut Transaction<'_, Postgres>,
    account: Uuid,
    event: Uuid,
) -> Result<(), ApiError> {
    let due: Vec<Uuid> = sqlx::query_scalar("SELECT id FROM reservation WHERE account_id=$1 AND event_id=$2 AND status='HELD' AND expires_at<=clock_timestamp() ORDER BY id")
        .bind(account)
        .bind(event)
        .fetch_all(&mut **tx)
        .await?;
    for id in due {
        expire(tx, id, ErrorCode::QuotaBusy).await?;
    }
    Ok(())
}

/// One sweep over at most `batch` overdue holds, oldest deadline first, each in its own short
/// transaction. A hold whose locks are busy is skipped until the next sweep. Returns the number expired.
pub async fn sweep(pool: &PgPool, batch: i64) -> Result<u64, ApiError> {
    let due: Vec<Uuid> = sqlx::query_scalar("SELECT id FROM reservation WHERE status='HELD' AND expires_at<=clock_timestamp() ORDER BY expires_at,id LIMIT $1")
        .bind(batch)
        .fetch_all(pool)
        .await?;
    let mut expired = 0;
    for id in due {
        let mut tx = pool.begin().await?;
        match expire(&mut tx, id, ErrorCode::QuotaBusy).await {
            Ok(true) => {
                tx.commit().await?;
                expired += 1;
            }
            Ok(false) => {}
            Err(e) if e.code() == ErrorCode::QuotaBusy => {}
            Err(e) => return Err(e),
        }
    }
    Ok(expired)
}
