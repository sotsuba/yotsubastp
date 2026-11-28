//! Immutable price versions of an event (`GET /events/{id}/pricing/{priceVersion}`, ADR 044): the
//! categories plus a run-length category index per seat in seat order (`seat.ord`).
//!
//! The runs come from the version's own rules (`price_rule_match`), not from `event_seat.category_id`:
//! that column holds only the current version, while the URL of an older version must keep serving the
//! same body. Rules of a published version cannot change (insert trigger; the app role has no UPDATE or
//! DELETE), and `resolve_categories` stores exactly `price_rule_match` for the current version, so both
//! sources agree where they overlap. Seat status (inventory) never enters the body: index `-1` means no
//! rule prices the seat, which the schema allows only for a seat BLOCKED when the version was resolved.

use crate::events::EVENT_PREFIX;
use serde::Serialize;
use sqlx::PgPool;
use std::collections::HashMap;
use uuid::Uuid;

/// TypeID prefix of price category ids (docs/API.md).
pub const CATEGORY_PREFIX: &str = "pcat";

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Pricing {
    pub event_id: String,
    pub price_version: i32,
    pub layout_version: i32,
    pub currency: &'static str,
    pub categories: Vec<Category>,
    pub seat_count: usize,
    /// `[index into categories or -1, run length]` pairs.
    pub runs: Vec<[i64; 2]>,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Category {
    pub id: String,
    pub name: String,
    pub color: String,
    pub price_vnd: i64,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub note: Option<String>,
}

/// Run-length encodes per-seat category indexes (`None` = not for sale, encoded as `-1`).
pub fn runs(indexes: impl IntoIterator<Item = Option<usize>>) -> Vec<[i64; 2]> {
    let mut runs: Vec<[i64; 2]> = Vec::new();
    for index in indexes {
        let index = index.map_or(-1, |i| i as i64);
        match runs.last_mut() {
            Some(last) if last[0] == index => last[1] += 1,
            _ => runs.push([index, 1]),
        }
    }
    runs
}

/// Price version `version` of the visible event `event_id`; `None` if the event does not exist, is DRAFT,
/// or the version is not published yet (newer than the event's current version, so still mutable).
pub async fn get(
    pool: &PgPool,
    event_id: Uuid,
    version: i32,
) -> Result<Option<Pricing>, sqlx::Error> {
    let Some(event) = sqlx::query!(
        r#"SELECT venue_id AS "venue_id!", layout_version, price_version AS "price_version!"
           FROM event WHERE id = $1 AND status <> 'DRAFT'"#,
        event_id,
    )
    .fetch_optional(pool)
    .await?
    else {
        return Ok(None);
    };
    if version > event.price_version {
        return Ok(None);
    }

    let categories = sqlx::query!(
        r#"SELECT id, name, color, price_vnd, note FROM price_category
           WHERE event_id = $1 AND price_version = $2 ORDER BY position"#,
        event_id,
        version,
    )
    .fetch_all(pool)
    .await?;
    if categories.is_empty() {
        // Every price version up to the current one has categories (the seed and the P04 import create
        // them with the version), so this is a version number that was never used.
        return Ok(None);
    }

    // Two plain queries joined here rather than one SQL join: the planner estimates a single row for
    // `price_rule_match` (it joins seat to event on the layout key), picks a nested loop and re-runs the
    // match for every seat, which times out at stadium size (40k × 40k). Seats are filtered by constants
    // so their own statistics apply.
    let seats = sqlx::query_scalar!(
        r#"SELECT array_agg(id ORDER BY ord) AS "ids!" FROM seat WHERE venue_id = $1 AND layout_version = $2"#,
        event.venue_id,
        event.layout_version,
    )
    .fetch_one(pool)
    .await?;
    let matches = sqlx::query!(
        r#"SELECT seat_id AS "seat_id!", category_id AS "category_id!" FROM price_rule_match($1, $2)"#,
        event_id,
        version,
    )
    .fetch_all(pool)
    .await?;

    let index: HashMap<Uuid, usize> = categories
        .iter()
        .enumerate()
        .map(|(i, c)| (c.id, i))
        .collect();
    let category_of: HashMap<&str, usize> = matches
        .iter()
        .filter_map(|m| Some((m.seat_id.as_str(), *index.get(&m.category_id)?)))
        .collect();
    Ok(Some(Pricing {
        event_id: platform::id::typeid(EVENT_PREFIX, event_id.as_u128()),
        price_version: version,
        layout_version: event.layout_version,
        currency: "VND",
        seat_count: seats.len(),
        runs: runs(seats.iter().map(|id| category_of.get(id.as_str()).copied())),
        categories: categories
            .into_iter()
            .map(|c| Category {
                id: platform::id::typeid(CATEGORY_PREFIX, c.id.as_u128()),
                name: c.name,
                color: c.color,
                price_vnd: c.price_vnd,
                note: c.note,
            })
            .collect(),
    }))
}

#[cfg(test)]
mod tests {
    use super::runs;

    #[test]
    fn run_length_encodes_in_order() {
        assert_eq!(runs([]), Vec::<[i64; 2]>::new());
        assert_eq!(runs([Some(0)]), vec![[0, 1]]);
        assert_eq!(
            runs([Some(0), Some(0), Some(1), None, None, Some(0)]),
            vec![[0, 2], [1, 1], [-1, 2], [0, 1]]
        );
    }

    #[test]
    fn lengths_sum_to_the_seat_count() {
        let seats: Vec<Option<usize>> =
            (0..1000).map(|i| (i % 7 != 3).then_some(i / 100)).collect();
        let total: i64 = runs(seats.iter().copied()).iter().map(|r| r[1]).sum();
        assert_eq!(total, 1000);
    }
}
