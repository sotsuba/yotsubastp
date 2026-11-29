//! Owner snapshots and transitions; callers roll back on any error.
use crate::hold::{Hold, Item};
use platform::{error::ErrorCode, http::ApiError, id::typeid};
use serde_json::json;
use sqlx::{Postgres, Transaction};
use uuid::Uuid;

pub async fn owner_event(
    tx: &mut Transaction<'_, Postgres>,
    account: Uuid,
    id: Uuid,
) -> Result<Uuid, ApiError> {
    sqlx::query_scalar("SELECT event_id FROM reservation WHERE id=$1 AND account_id=$2")
        .bind(id)
        .bind(account)
        .fetch_optional(&mut **tx)
        .await?
        .ok_or_else(ApiError::not_found)
}
pub async fn read(
    tx: &mut Transaction<'_, Postgres>,
    account: Uuid,
    id: Uuid,
) -> Result<Hold, ApiError> {
    let (event,status,expires_at,total_vnd): (Uuid,String,String,i64) = sqlx::query_as("SELECT event_id,CASE WHEN status='HELD' AND expires_at<=clock_timestamp() THEN 'EXPIRED' ELSE status END,to_char(expires_at AT TIME ZONE 'UTC','YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"'),total_vnd FROM reservation WHERE id=$1 AND account_id=$2")
        .bind(id).bind(account).fetch_optional(&mut **tx).await?.ok_or_else(ApiError::not_found)?;
    let items: Vec<(String,i64)> = sqlx::query_as("SELECT seat_id,price_vnd FROM reservation_item WHERE reservation_id=$1 ORDER BY seat_id COLLATE \"C\"")
        .bind(id).fetch_all(&mut **tx).await?;
    Ok(Hold {
        reservation_id: typeid("res", id.as_u128()),
        event_id: typeid("evt", event.as_u128()),
        status,
        expires_at,
        total_vnd,
        items: items
            .into_iter()
            .map(|(seat_id, price_vnd)| Item { seat_id, price_vnd })
            .collect(),
    })
}
#[derive(Clone, Copy)]
pub enum Action {
    Release,
    Confirm,
}
pub(crate) fn busy(error: sqlx::Error, code: ErrorCode) -> ApiError {
    if error.as_database_error().and_then(|e| e.code()).as_deref() == Some("55P03") {
        ApiError::new(code)
    } else {
        error.into()
    }
}
pub async fn transition(
    tx: &mut Transaction<'_, Postgres>,
    account: Uuid,
    id: Uuid,
    action: Action,
) -> Result<Hold, ApiError> {
    let event = owner_event(tx, account, id).await?;
    sqlx::query("SET LOCAL lock_timeout='1s'")
        .execute(&mut **tx)
        .await?;
    // Same order as holds: quota before seats. This also serializes transitions on an owner's holds.
    sqlx::query(
        "SELECT held FROM event_account WHERE event_id=$1 AND account_id=$2 FOR UPDATE NOWAIT",
    )
    .bind(event)
    .bind(account)
    .fetch_one(&mut **tx)
    .await
    .map_err(|e| busy(e, ErrorCode::QuotaBusy))?;
    let status: String = sqlx::query_scalar(
        "SELECT status FROM reservation WHERE id=$1 AND account_id=$2 FOR UPDATE",
    )
    .bind(id)
    .bind(account)
    .fetch_one(&mut **tx)
    .await?;
    if status == "RELEASED" && matches!(action, Action::Release) {
        return read(tx, account, id).await;
    }
    if status == "EXPIRED" {
        return Err(ApiError::new(ErrorCode::ReservationExpired));
    }
    if status != "HELD" {
        return Err(ApiError::new(ErrorCode::ReservationState)
            .with_details(json!({"status":status}).as_object().unwrap().clone()));
    }
    let seats: Vec<String> = sqlx::query_scalar("SELECT seat_id FROM reservation_item WHERE reservation_id=$1 ORDER BY seat_id COLLATE \"C\"")
        .bind(id).fetch_all(&mut **tx).await?;
    for seat in &seats {
        sqlx::query(
            "SELECT seat_id FROM event_seat WHERE event_id=$1 AND seat_id=$2 FOR UPDATE NOWAIT",
        )
        .bind(event)
        .bind(seat)
        .fetch_one(&mut **tx)
        .await
        .map_err(|error| {
            let error = busy(error, ErrorCode::SeatUnavailable);
            if error.code() == ErrorCode::SeatUnavailable {
                error.with_details(json!({"seatIds":[seat]}).as_object().unwrap().clone())
            } else {
                error
            }
        })?;
    }
    // The DB clock after all lock acquisitions decides expiry, not request/transaction start time.
    let expired: bool =
        sqlx::query_scalar("SELECT expires_at<=clock_timestamp() FROM reservation WHERE id=$1")
            .bind(id)
            .fetch_one(&mut **tx)
            .await?;
    if expired {
        return Err(ApiError::new(ErrorCode::ReservationExpired));
    }
    let outcome = match action {
        Action::Confirm => Outcome::Sold,
        Action::Release => Outcome::Released,
    };
    settle(tx, id, event, account, seats.len(), outcome).await?;
    read(tx, account, id).await
}

#[derive(Clone, Copy)]
pub(crate) enum Outcome {
    Sold,
    Released,
    Expired,
}
/// Shared end of confirm, release and expiry. The caller holds the quota, reservation and seat locks
/// and has checked that the hold is HELD; `seats` is its item count.
pub(crate) async fn settle(
    tx: &mut Transaction<'_, Postgres>,
    id: Uuid,
    event: Uuid,
    account: Uuid,
    seats: usize,
    outcome: Outcome,
) -> Result<(), ApiError> {
    let sold = matches!(outcome, Outcome::Sold);
    let changed=sqlx::query("UPDATE event_seat SET status=CASE WHEN $2 THEN 'SOLD' ELSE 'AVAILABLE' END,hold_id=CASE WHEN $2 THEN hold_id ELSE NULL END,expires_at=NULL,version=version+1 WHERE hold_id=$1 AND status='HELD'")
        .bind(id).bind(sold).execute(&mut **tx).await?;
    if seats == 0 || changed.rows_affected() != seats as u64 {
        return Err(ApiError::internal(
            "reservation inventory ownership mismatch",
        ));
    }
    // `held>=n` makes a second settlement of the same hold fail loudly instead of restoring quota twice.
    let quota=sqlx::query("UPDATE event_account SET held=held-$3,confirmed=confirmed+CASE WHEN $4 THEN $3 ELSE 0 END WHERE event_id=$1 AND account_id=$2 AND held>=$3")
        .bind(event).bind(account).bind(seats as i16).bind(sold).execute(&mut **tx).await?;
    if quota.rows_affected() != 1 {
        return Err(ApiError::internal("reservation quota mismatch"));
    }
    let status = match outcome {
        Outcome::Sold => "CONFIRMED",
        Outcome::Released => "RELEASED",
        Outcome::Expired => "EXPIRED",
    };
    sqlx::query("UPDATE reservation SET status=$2 WHERE id=$1 AND status='HELD'")
        .bind(id)
        .bind(status)
        .execute(&mut **tx)
        .await?;
    Ok(())
}
