//! Reserve quota before seats; the caller must roll back the transaction on any error.
use crate::expiry;
use platform::{error::ErrorCode, http::ApiError, id::typeid};
use serde::Serialize;
use serde_json::json;
use sqlx::{Postgres, Transaction};
use uuid::Uuid;

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Hold {
    pub reservation_id: String,
    pub event_id: String,
    pub status: String,
    pub expires_at: String,
    pub total_vnd: i64,
    pub items: Vec<Item>,
}
#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Item {
    pub seat_id: String,
    pub price_vnd: i64,
}

fn locked(e: sqlx::Error, code: ErrorCode) -> ApiError {
    if e.as_database_error().and_then(|e| e.code()).as_deref() == Some("55P03") {
        ApiError::new(code)
    } else {
        e.into()
    }
}
async fn eligible(
    tx: &mut Transaction<'_, Postgres>,
    account: Uuid,
    event: Uuid,
    hot: bool,
) -> Result<(), ApiError> {
    let open: bool = sqlx::query_scalar("SELECT status='ON_SALE' AND sale_opens_at<=clock_timestamp() AND clock_timestamp()<sale_closes_at FROM event WHERE id=$1")
        .bind(event).fetch_one(&mut **tx).await?;
    if !open {
        return Err(ApiError::new(ErrorCode::SaleNotOpen));
    }
    if hot {
        // Keep an existing claim stable against revoke/update until this transaction ends.
        sqlx::query(
            "SELECT account_id FROM admission WHERE event_id=$1 AND account_id=$2 FOR SHARE",
        )
        .bind(event)
        .bind(account)
        .execute(&mut **tx)
        .await?;
        let live: bool = sqlx::query_scalar("SELECT EXISTS(SELECT 1 FROM admission WHERE event_id=$1 AND account_id=$2 AND claimed_at<=clock_timestamp() AND expires_at>clock_timestamp())")
            .bind(event).bind(account).fetch_one(&mut **tx).await?;
        if !live {
            return Err(ApiError::new(ErrorCode::AdmissionRequired));
        }
    }
    Ok(())
}

/// Canonicalize before claiming an idempotency key; malformed input must never bind a key.
pub fn validate(requested: &[String]) -> Result<Vec<String>, ApiError> {
    let mut seats = requested.to_vec();
    seats.sort();
    if seats.is_empty()
        || seats.len() > 20
        || seats.windows(2).any(|s| s[0] == s[1])
        || seats.iter().any(|s| {
            s.len() > 40
                || s.split('-')
                    .any(|part| part.is_empty() || !part.bytes().all(|b| b.is_ascii_alphanumeric()))
        })
    {
        return Err(ApiError::invalid_field(
            "seatIds",
            "must contain 1..20 distinct natural seat ids",
        ));
    }
    Ok(seats)
}

pub async fn reserve(
    tx: &mut Transaction<'_, Postgres>,
    account: Uuid,
    event: Uuid,
    requested: &[String],
) -> Result<Hold, ApiError> {
    let seats = validate(requested)?;
    // A shared event lock serializes pause/repricing against the complete write, not just a cache read.
    let (limit, mode): (i16, String) = sqlx::query_as(
        "SELECT purchase_limit, sale_mode FROM event WHERE id=$1 AND status<>'DRAFT' FOR SHARE",
    )
    .bind(event)
    .fetch_optional(&mut **tx)
    .await?
    .ok_or_else(ApiError::not_found)?;
    eligible(tx, account, event, mode == "HIGH_DEMAND").await?;
    // Also bounds the initial INSERT conflict on a not-yet-committed quota row (NOWAIT cannot lock it).
    sqlx::query("SET LOCAL lock_timeout='50ms'")
        .execute(&mut **tx)
        .await?;
    sqlx::query(
        "INSERT INTO event_account(event_id,account_id) VALUES($1,$2) ON CONFLICT DO NOTHING",
    )
    .bind(event)
    .bind(account)
    .execute(&mut **tx)
    .await
    .map_err(|e| locked(e, ErrorCode::QuotaBusy))?;
    sqlx::query(
        "SELECT held FROM event_account WHERE event_id=$1 AND account_id=$2 FOR UPDATE NOWAIT",
    )
    .bind(event)
    .bind(account)
    .fetch_one(&mut **tx)
    .await
    .map_err(|e| locked(e, ErrorCode::QuotaBusy))?;
    // An overdue hold must not count against the limit, even before the sweeper reaches it.
    expiry::expire_own(tx, account, event).await?;
    let (held, confirmed): (i16, i16) = sqlx::query_as(
        "SELECT held,confirmed FROM event_account WHERE event_id=$1 AND account_id=$2",
    )
    .bind(event)
    .bind(account)
    .fetch_one(&mut **tx)
    .await?;
    let count = seats.len() as i16; // validated <=20
    let charged = sqlx::query("UPDATE event_account SET held=held+$3 WHERE event_id=$1 AND account_id=$2 AND held+confirmed+$3<=$4")
        .bind(event).bind(account).bind(count).bind(limit).execute(&mut **tx).await?;
    if charged.rows_affected() != 1 {
        return Err(ApiError::new(ErrorCode::Limit).with_details(
            json!({"purchaseLimit":limit,"held":held,"confirmed":confirmed,"requested":count})
                .as_object()
                .unwrap()
                .clone(),
        ));
    }
    // Lock individually in canonical byte order so a NOWAIT error can name only its actual seat.
    let mut rows: Vec<(String, String, Option<i64>)> = Vec::with_capacity(seats.len());
    for seat in &seats {
        let named = |e: ApiError| {
            if e.code() == ErrorCode::SeatUnavailable {
                e.with_details(json!({"seatIds":[seat]}).as_object().unwrap().clone())
            } else {
                e
            }
        };
        let (seat_id, mut status, price, hold, due): (String, String, Option<i64>, Option<Uuid>, bool) = sqlx::query_as("SELECT es.seat_id,es.status,p.price_vnd,es.hold_id,coalesce((SELECT r.status='HELD' AND r.expires_at<=clock_timestamp() FROM reservation r WHERE r.id=es.hold_id),false) FROM event_seat es LEFT JOIN price_category p ON (p.event_id,p.price_version,p.id)=(es.event_id,es.price_version,es.category_id) WHERE es.event_id=$1 AND es.seat_id=$2 FOR UPDATE OF es NOWAIT")
            .bind(event).bind(seat).fetch_optional(&mut **tx).await
            .map_err(|e| named(locked(e, ErrorCode::SeatUnavailable)))?.ok_or_else(ApiError::not_found)?;
        // Reclaim the whole overdue hold (all its seats and its owner's quota) in this transaction.
        if let (true, Some(hold)) = (due && status == "HELD", hold)
            && expiry::expire(tx, hold, ErrorCode::SeatUnavailable)
                .await
                .map_err(named)?
        {
            status = "AVAILABLE".into();
        }
        rows.push((seat_id, status, price));
    }
    let unavailable: Vec<&str> = rows
        .iter()
        .filter(|r| r.1 != "AVAILABLE")
        .map(|r| r.0.as_str())
        .collect();
    if !unavailable.is_empty() {
        return Err(ApiError::new(ErrorCode::SeatUnavailable)
            .with_details(json!({"seatIds":unavailable}).as_object().unwrap().clone()));
    }
    // Recheck DB time after acquiring locks: waiting must never extend a sale or admission.
    eligible(tx, account, event, mode == "HIGH_DEMAND").await?;
    let mut items = Vec::with_capacity(rows.len());
    for (seat_id, _, price) in rows {
        items.push(Item {
            seat_id,
            price_vnd: price.ok_or_else(|| ApiError::internal("available seat has no price"))?,
        });
    }
    let total_vnd = items.iter().map(|i| i.price_vnd).sum::<i64>();
    let (id,expires): (Uuid,String) = sqlx::query_as("INSERT INTO reservation(event_id,account_id,total_vnd,expires_at) VALUES($1,$2,$3,clock_timestamp()+interval '5 minutes') RETURNING id,to_char(expires_at AT TIME ZONE 'UTC','YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"')")
        .bind(event).bind(account).bind(total_vnd).fetch_one(&mut **tx).await?;
    for item in &items {
        sqlx::query("INSERT INTO reservation_item(reservation_id,event_id,seat_id,price_vnd) VALUES($1,$2,$3,$4)")
            .bind(id).bind(event).bind(&item.seat_id).bind(item.price_vnd).execute(&mut **tx).await?;
    }
    sqlx::query("UPDATE event_seat es SET status='HELD',hold_id=r.id,expires_at=r.expires_at,version=es.version+1 FROM reservation r WHERE r.id=$1 AND es.event_id=r.event_id AND es.seat_id=ANY($2)")
        .bind(id).bind(&seats).execute(&mut **tx).await?;
    Ok(Hold {
        reservation_id: typeid("res", id.as_u128()),
        event_id: typeid("evt", event.as_u128()),
        status: "HELD".into(),
        expires_at: expires,
        total_vnd,
        items,
    })
}
