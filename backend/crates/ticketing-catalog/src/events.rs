//! Buyer-visible events (`GET /events`, `GET /events/{id}`): every status but DRAFT (a DRAFT event does not
//! exist for buyers, threat model B3). The schema guarantees a visible event is priced.
//! Times leave PostgreSQL as RFC 3339 UTC text (`…Z`, whole seconds); clients show them in `venue.timezone`.

use serde::Serialize;
use sqlx::PgPool;
use uuid::Uuid;

/// TypeID prefix of event ids (docs/API.md).
pub const EVENT_PREFIX: &str = "evt";

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Event {
    pub id: String,
    pub title: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub subtitle: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub description: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub genre: Option<String>,
    pub status: String,
    pub starts_at: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub doors_open_at: Option<String>,
    pub venue: EventVenue,
    pub layout_version: i32,
    pub price_version: i32,
    pub sale_window: SaleWindow,
    pub purchase_limit: i16,
    pub sale_mode: String,
    pub price_range_vnd: PriceRange,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub colors: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct EventVenue {
    pub id: String,
    pub name: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub city: Option<String>,
    pub timezone: String,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SaleWindow {
    pub opens_at: String,
    pub closes_at: String,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct PriceRange {
    pub min: i64,
    pub max: i64,
}

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct EventPage {
    pub items: Vec<Event>,
    /// Always serialized: `null` on the last page.
    pub next_cursor: Option<String>,
}

/// Position after an event in listing order `(starts_at, id)`.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Cursor {
    starts_at_us: i64,
    id: Uuid,
}

impl Cursor {
    /// Opaque to clients: `{microseconds since epoch}.{id in base32}`.
    pub fn encode(&self) -> String {
        format!(
            "{}.{}",
            self.starts_at_us,
            platform::id::base32(self.id.as_u128())
        )
    }

    /// `None` for anything [`Cursor::encode`] cannot produce.
    pub fn decode(text: &str) -> Option<Self> {
        let (us, id) = text.split_once('.')?;
        if us.is_empty() || !us.bytes().all(|b| b.is_ascii_digit() || b == b'-') {
            return None;
        }
        Some(Self {
            starts_at_us: us.parse().ok()?,
            id: Uuid::from_u128(platform::id::parse_base32(id)?),
        })
    }
}

/// One row of the event queries (both select the same columns).
struct Row {
    id: Uuid,
    title: String,
    subtitle: Option<String>,
    description: Option<String>,
    genre: Option<String>,
    status: String,
    starts_at: String,
    starts_at_us: i64,
    doors_open_at: Option<String>,
    sale_opens_at: String,
    sale_closes_at: String,
    layout_version: i32,
    price_version: i32,
    purchase_limit: i16,
    sale_mode: String,
    colors: Vec<String>,
    venue_id: String,
    venue_name: String,
    venue_city: Option<String>,
    venue_timezone: String,
    price_min: i64,
    price_max: i64,
}

impl Row {
    fn cursor(&self) -> Cursor {
        Cursor {
            starts_at_us: self.starts_at_us,
            id: self.id,
        }
    }

    fn into_event(self) -> Event {
        Event {
            id: platform::id::typeid(EVENT_PREFIX, self.id.as_u128()),
            title: self.title,
            subtitle: self.subtitle,
            description: self.description,
            genre: self.genre,
            status: self.status,
            starts_at: self.starts_at,
            doors_open_at: self.doors_open_at,
            venue: EventVenue {
                id: self.venue_id,
                name: self.venue_name,
                city: self.venue_city,
                timezone: self.venue_timezone,
            },
            layout_version: self.layout_version,
            price_version: self.price_version,
            sale_window: SaleWindow {
                opens_at: self.sale_opens_at,
                closes_at: self.sale_closes_at,
            },
            purchase_limit: self.purchase_limit,
            sale_mode: self.sale_mode,
            price_range_vnd: PriceRange {
                min: self.price_min,
                max: self.price_max,
            },
            colors: self.colors,
        }
    }
}

// The two queries share their select list (sqlx macros need literal SQL, so it is repeated). The price range
// is over the current price version's categories; 0 if it has none (every seat BLOCKED).
/// A page of visible events after `after`, in `(starts_at, id)` order (index `event_listing`).
pub async fn list(
    pool: &PgPool,
    after: Option<Cursor>,
    limit: u16,
) -> Result<EventPage, sqlx::Error> {
    let fetch = i64::from(limit) + 1;
    let mut rows = sqlx::query_as!(
        Row,
        r#"SELECT e.id, e.title, e.subtitle, e.description, e.genre, e.status,
                  to_char(e.starts_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"') AS "starts_at!",
                  (extract(epoch FROM e.starts_at) * 1000000)::bigint AS "starts_at_us!",
                  to_char(e.doors_open_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"') AS doors_open_at,
                  to_char(e.sale_opens_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"') AS "sale_opens_at!",
                  to_char(e.sale_closes_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"') AS "sale_closes_at!",
                  e.layout_version, e.price_version AS "price_version!", e.purchase_limit, e.sale_mode, e.colors,
                  v.id AS "venue_id!", v.name AS venue_name, v.city AS venue_city, v.timezone AS venue_timezone,
                  coalesce(p.min, 0) AS "price_min!", coalesce(p.max, 0) AS "price_max!"
           FROM event e
           JOIN venue v ON v.id = e.venue_id
           CROSS JOIN LATERAL (SELECT min(c.price_vnd) AS min, max(c.price_vnd) AS max FROM price_category c
                               WHERE c.event_id = e.id AND c.price_version = e.price_version) p
           WHERE e.status <> 'DRAFT'
             AND ($1::bigint IS NULL
                  OR (e.starts_at, e.id) > ('epoch'::timestamptz + $1::bigint * interval '1 microsecond', $2::uuid))
           ORDER BY e.starts_at, e.id
           LIMIT $3"#,
        after.map(|c| c.starts_at_us),
        after.map(|c| c.id),
        fetch,
    )
    .fetch_all(pool)
    .await?;

    let next_cursor = if rows.len() > usize::from(limit) {
        rows.truncate(usize::from(limit));
        rows.last().map(|r| r.cursor().encode())
    } else {
        None
    };
    Ok(EventPage {
        items: rows.into_iter().map(Row::into_event).collect(),
        next_cursor,
    })
}

/// The visible event `id`; `None` if it does not exist or is DRAFT.
pub async fn get(pool: &PgPool, id: Uuid) -> Result<Option<Event>, sqlx::Error> {
    let row = sqlx::query_as!(
        Row,
        r#"SELECT e.id, e.title, e.subtitle, e.description, e.genre, e.status,
                  to_char(e.starts_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"') AS "starts_at!",
                  (extract(epoch FROM e.starts_at) * 1000000)::bigint AS "starts_at_us!",
                  to_char(e.doors_open_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"') AS doors_open_at,
                  to_char(e.sale_opens_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"') AS "sale_opens_at!",
                  to_char(e.sale_closes_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"') AS "sale_closes_at!",
                  e.layout_version, e.price_version AS "price_version!", e.purchase_limit, e.sale_mode, e.colors,
                  v.id AS "venue_id!", v.name AS venue_name, v.city AS venue_city, v.timezone AS venue_timezone,
                  coalesce(p.min, 0) AS "price_min!", coalesce(p.max, 0) AS "price_max!"
           FROM event e
           JOIN venue v ON v.id = e.venue_id
           CROSS JOIN LATERAL (SELECT min(c.price_vnd) AS min, max(c.price_vnd) AS max FROM price_category c
                               WHERE c.event_id = e.id AND c.price_version = e.price_version) p
           WHERE e.status <> 'DRAFT' AND e.id = $1"#,
        id,
    )
    .fetch_optional(pool)
    .await?;
    Ok(row.map(Row::into_event))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cursor_round_trips_and_rejects_garbage() {
        let c = Cursor {
            starts_at_us: 1_766_235_600_000_000,
            id: Uuid::from_u128(0x0194d000_0000_7000_8000_000000000001),
        };
        assert_eq!(Cursor::decode(&c.encode()), Some(c));
        for bad in [
            "",
            ".",
            "1.",
            ".00000000000000000000000000",
            "x.00000000000000000000000000",
            "1+2.00000000000000000000000000",
            "1",
        ] {
            assert_eq!(Cursor::decode(bad), None, "{bad}");
        }
    }
}
