//! Availability snapshot of an event (`GET /events/{id}/availability`, ADR 036): the server status of
//! every seat as a 2-bit bitmap in seat order (`seat.ord`), base64-encoded (contracts/openapi.yaml,
//! `Availability`).
//!
//! `seq` is always 0 until P05 adds the delta stream and the in-memory projection: today the snapshot is
//! read straight from `event_seat` in one statement, so it is consistent but carries no sequence number.
//! Prices are not part of it (`/events/{id}/pricing/{priceVersion}`).

use base64::Engine;
use base64::engine::general_purpose::STANDARD;
use serde::Serialize;
use sqlx::PgPool;
use ticketing_catalog::events::EVENT_PREFIX;
use uuid::Uuid;

/// Server seat status (ADR 044), with its 2-bit code in the bitmap.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SeatStatus {
    Available = 0,
    Held = 1,
    Sold = 2,
    Blocked = 3,
}

impl SeatStatus {
    /// The `event_seat.status` value (a CHECK constraint allows only these four).
    pub fn from_db(status: &str) -> Option<Self> {
        match status {
            "AVAILABLE" => Some(Self::Available),
            "HELD" => Some(Self::Held),
            "SOLD" => Some(Self::Sold),
            "BLOCKED" => Some(Self::Blocked),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Availability {
    pub event_id: String,
    pub layout_version: i32,
    /// Delta sequence number the snapshot is exact at; 0 until P05.
    pub seq: i64,
    pub seat_count: usize,
    /// Base64 of [`bitmap`].
    pub statuses: String,
}

/// Packs statuses 4 per byte: seat `i` is bits `2*(i%4)` and `2*(i%4)+1` of byte `i/4`, low bits first;
/// the unused bits of the last byte stay 0.
pub fn bitmap(statuses: impl IntoIterator<Item = SeatStatus>) -> Vec<u8> {
    let mut bytes = Vec::new();
    for (i, status) in statuses.into_iter().enumerate() {
        if i % 4 == 0 {
            bytes.push(0);
        }
        if let Some(last) = bytes.last_mut() {
            *last |= (status as u8) << (2 * (i % 4));
        }
    }
    bytes
}

/// Snapshot of the visible event `event_id`; `None` if it does not exist or is DRAFT.
pub async fn get(pool: &PgPool, event_id: Uuid) -> Result<Option<Availability>, sqlx::Error> {
    let Some(event) = sqlx::query!(
        r#"SELECT venue_id AS "venue_id!", layout_version FROM event WHERE id = $1 AND status <> 'DRAFT'"#,
        event_id,
    )
    .fetch_optional(pool)
    .await?
    else {
        return Ok(None);
    };

    // Seats filtered by constants (their own statistics apply, see `pricing::get`). A visible event is
    // priced, and resolving creates every `event_seat` row, so a missing row (`''`) is a broken invariant.
    let statuses = sqlx::query_scalar!(
        r#"SELECT array_agg(coalesce(es.status, '') ORDER BY s.ord) AS "statuses!"
           FROM seat s
           LEFT JOIN event_seat es ON es.event_id = $1 AND es.seat_id = s.id
           WHERE s.venue_id = $2 AND s.layout_version = $3"#,
        event_id,
        event.venue_id,
        event.layout_version,
    )
    .fetch_one(pool)
    .await?;
    let statuses = statuses
        .iter()
        .map(|s| SeatStatus::from_db(s))
        .collect::<Option<Vec<_>>>()
        .ok_or_else(|| {
            sqlx::Error::Decode(format!("event {event_id}: a seat has no event_seat row").into())
        })?;

    Ok(Some(Availability {
        event_id: platform::id::typeid(EVENT_PREFIX, event_id.as_u128()),
        layout_version: event.layout_version,
        seq: 0,
        seat_count: statuses.len(),
        statuses: STANDARD.encode(bitmap(statuses)),
    }))
}

#[cfg(test)]
mod tests {
    use super::SeatStatus::{Available, Blocked, Held, Sold};
    use super::*;

    #[test]
    fn low_bits_hold_the_first_seat() {
        assert_eq!(bitmap([]), Vec::<u8>::new());
        assert_eq!(bitmap([Held]), vec![0b01]);
        assert_eq!(bitmap([Available, Sold]), vec![0b10_00]);
        assert_eq!(
            bitmap([Held, Sold, Blocked, Available]),
            vec![0b00_11_10_01]
        );
    }

    #[test]
    fn a_fifth_seat_starts_a_new_byte_with_zero_padding() {
        assert_eq!(
            bitmap([Blocked, Blocked, Blocked, Blocked, Sold]),
            vec![0xff, 0b10]
        );
    }

    #[test]
    fn length_is_seat_count_over_four_rounded_up() {
        for n in [1, 3, 4, 5, 249, 40_644] {
            assert_eq!(bitmap(std::iter::repeat_n(Held, n)).len(), n.div_ceil(4));
        }
    }

    #[test]
    fn encodes_the_contract_example() {
        // contracts/openapi.yaml `examples.Availability`: 8 seats, bytes E4 00, "5AA=".
        let bytes = bitmap([
            Available, Held, Sold, Blocked, Available, Available, Available, Available,
        ]);
        assert_eq!(bytes, vec![0xe4, 0x00]);
        assert_eq!(STANDARD.encode(bytes), "5AA=");
        // A partial last byte keeps base64 padding: 5 seats → 2 bytes → "5AM=" with seat 4 BLOCKED.
        assert_eq!(
            STANDARD.encode(bitmap([Available, Held, Sold, Blocked, Blocked])),
            "5AM="
        );
    }

    #[test]
    fn database_statuses_map_to_their_codes() {
        let codes: Vec<u8> = ["AVAILABLE", "HELD", "SOLD", "BLOCKED"]
            .iter()
            .map(|s| SeatStatus::from_db(s).unwrap() as u8)
            .collect();
        assert_eq!(codes, vec![0, 1, 2, 3]);
        assert_eq!(SeatStatus::from_db(""), None);
        assert_eq!(SeatStatus::from_db("available"), None);
    }
}
