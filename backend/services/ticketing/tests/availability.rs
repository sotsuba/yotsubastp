//! `GET /api/v1/events/{eventId}/availability` (T3.2.5) on a fresh, migrated database with the seed,
//! served as `ticketing_app`. The decoded bitmap must equal `event_seat.status` in seat order.

mod common;

use axum::http::StatusCode;
use base64::Engine;
use base64::engine::general_purpose::STANDARD;
use common::{assert_valid, get, repo, seeded, seeded_venue};
use serde_json::{Value, json};
use sqlx::PgPool;
use uuid::Uuid;

const DRAFT_EVENT: u128 = 0x0194d000_0000_7000_8000_000000000005;
const SNAPSHOT: &str = "public, max-age=1";
const CODES: [&str; 4] = ["AVAILABLE", "HELD", "SOLD", "BLOCKED"];

/// Decodes `statuses` (base64, 2 bits per seat, low bits first) into one status name per seat, checking
/// the length and that the padding bits are 0.
fn decode(snapshot: &Value) -> Vec<&'static str> {
    let count = usize::try_from(snapshot["seatCount"].as_u64().unwrap()).unwrap();
    let bytes = STANDARD
        .decode(snapshot["statuses"].as_str().unwrap())
        .unwrap();
    assert_eq!(bytes.len(), count.div_ceil(4), "bitmap length");
    let seats: Vec<&str> = (0..bytes.len() * 4)
        .map(|i| CODES[usize::from((bytes[i / 4] >> (2 * (i % 4))) & 0b11)])
        .collect();
    assert!(
        seats[count..].iter().all(|s| *s == "AVAILABLE"),
        "padding bits must be 0"
    );
    seats[..count].to_vec()
}

/// `event_seat.status` of every seat in seat order.
async fn stored(app: &PgPool, event: Uuid) -> Vec<String> {
    sqlx::query_scalar(
        "SELECT es.status FROM event_seat es
         JOIN seat s ON s.venue_id = es.venue_id AND s.layout_version = es.layout_version AND s.id = es.seat_id
         WHERE es.event_id = $1 ORDER BY s.ord",
    )
    .bind(event)
    .fetch_all(app)
    .await
    .unwrap()
}

fn uuid_of(event_id: &str) -> Uuid {
    Uuid::from_u128(platform::id::parse_typeid("evt", event_id).unwrap())
}

async fn visible_events(app: &PgPool) -> Vec<Value> {
    get(app, "/api/v1/events").await.body["items"]
        .as_array()
        .unwrap()
        .clone()
}

#[sqlx::test]
async fn bitmap_decodes_to_the_stored_statuses(pool: PgPool) {
    let app = seeded(&pool).await;
    let events = visible_events(&app).await;
    assert_eq!(events.len(), 4);
    for event in events {
        let id = event["id"].as_str().unwrap();
        let path = format!("/api/v1/events/{id}/availability");
        let r = get(&app, &path).await;
        assert_eq!(r.status, StatusCode::OK, "{path}: {}", r.body);
        assert_eq!(r.cache.as_deref(), Some(SNAPSHOT));
        assert_valid("Availability", &r.body);
        assert_eq!(r.body["eventId"], id);
        assert_eq!(r.body["layoutVersion"], event["layoutVersion"]);
        assert_eq!(r.body["seq"], 0);
        assert_eq!(r.body["seatCount"], 249, "Sky Arena layout seatCount");

        let seats = decode(&r.body);
        assert_eq!(seats, stored(&app, uuid_of(id)).await, "{path}");
        assert!(seats.contains(&"BLOCKED"), "{path}: the seed blocks seats");
    }
}

/// Every status reaches the client at its place in seat order, and the snapshot is never stale on the
/// server side (only shared caches may keep it, for 1 s).
#[sqlx::test]
async fn status_changes_show_at_their_seat(pool: PgPool) {
    let app = seeded(&pool).await;
    let id = visible_events(&app).await[0]["id"]
        .as_str()
        .unwrap()
        .to_owned();
    let event = uuid_of(&id);
    let path = format!("/api/v1/events/{id}/availability");
    let before = decode(&get(&app, &path).await.body);
    // First, second and last AVAILABLE seats in seat order become HELD, SOLD, HELD.
    let available: Vec<usize> = (0..before.len())
        .filter(|&i| before[i] == "AVAILABLE")
        .collect();
    let changes = [
        (available[0], "HELD"),
        (available[1], "SOLD"),
        (*available.last().unwrap(), "HELD"),
    ];
    // Ownership is mandatory since T4.2.2; synthetic history for this read-path test.
    let account: Uuid =
        sqlx::query_scalar("INSERT INTO account (id) VALUES (uuidv7()) RETURNING id")
            .fetch_one(&app)
            .await
            .unwrap();
    for (ord, status) in changes {
        let reservation: Uuid = sqlx::query_scalar(
            "INSERT INTO reservation (event_id, account_id, status, expires_at, total_vnd)
             VALUES ($1, $2, $3, clock_timestamp() + interval '5 minutes', 0) RETURNING id",
        )
        .bind(event)
        .bind(account)
        .bind(if status == "SOLD" {
            "CONFIRMED"
        } else {
            "HELD"
        })
        .fetch_one(&app)
        .await
        .unwrap();
        sqlx::query("INSERT INTO reservation_item (reservation_id, event_id, seat_id, price_vnd)
            SELECT $1, $2, id, 0 FROM seat WHERE venue_id = (SELECT venue_id FROM event WHERE id = $2)
            AND layout_version = (SELECT layout_version FROM event WHERE id = $2) AND ord = $3")
            .bind(reservation).bind(event).bind(i32::try_from(ord).unwrap()).execute(&app).await.unwrap();
        sqlx::query(
            "UPDATE event_seat es SET status = $3, hold_id = $4,
             expires_at = CASE WHEN $3 = 'HELD' THEN r.expires_at ELSE NULL END FROM seat s, reservation r
             WHERE es.event_id = $1 AND s.venue_id = es.venue_id AND s.layout_version = es.layout_version
               AND s.id = es.seat_id AND s.ord = $2 AND r.id = $4",
        )
        .bind(event)
        .bind(i32::try_from(ord).unwrap())
        .bind(status)
        .bind(reservation)
        .execute(&app)
        .await
        .unwrap();
    }

    let after = decode(&get(&app, &path).await.body);
    let mut expected = before.clone();
    for (ord, status) in changes {
        expected[ord] = status;
    }
    assert_eq!(after, expected);
    assert_eq!(after, stored(&app, event).await);
}

/// Stadium scale: 40,644 seats → 10,161 bytes (13,548 base64 characters).
#[sqlx::test]
async fn stadium_snapshot_is_about_10_kb(pool: PgPool) {
    let app = seeded_venue(&pool, "stadium-40k").await;
    let id = visible_events(&app).await[0]["id"]
        .as_str()
        .unwrap()
        .to_owned();
    let started = std::time::Instant::now();
    let r = get(&app, &format!("/api/v1/events/{id}/availability")).await;
    let elapsed = started.elapsed();
    assert_eq!(r.status, StatusCode::OK, "{}", r.body);
    assert_valid("Availability", &r.body);
    assert_eq!(r.body["seatCount"], 40_644);
    assert_eq!(r.body["statuses"].as_str().unwrap().len(), 13_548);
    let seats = decode(&r.body);
    assert_eq!(seats, stored(&app, uuid_of(&id)).await);
    assert_eq!(seats.iter().filter(|s| **s == "BLOCKED").count(), 7);
    assert!(elapsed.as_secs() < 5, "took {elapsed:?}");
}

#[sqlx::test]
async fn draft_or_unknown_events_are_404(pool: PgPool) {
    let app = seeded(&pool).await;
    let draft = platform::id::typeid("evt", DRAFT_EVENT);
    let unknown = platform::id::typeid("evt", 0x0194d000_0000_7000_8000_0000000000ff);
    for id in [draft, unknown] {
        let path = format!("/api/v1/events/{id}/availability");
        let r = get(&app, &path).await;
        assert_eq!(r.status, StatusCode::NOT_FOUND, "{path}: {}", r.body);
        assert_valid("Error", &r.body);
        assert_eq!(r.cache, None, "{path}: an error must not be cached");
    }
}

#[sqlx::test]
async fn bad_event_ids_are_400(pool: PgPool) {
    let app = seeded(&pool).await;
    for id in [
        "123",
        "pcat_01jdx8w3k2e5r9t0b6n4c7m1qa",
        "evt_01JDX8W3K2E5R9T0B6N4C7M1QA",
    ] {
        let path = format!("/api/v1/events/{id}/availability");
        let r = get(&app, &path).await;
        assert_eq!(r.status, StatusCode::BAD_REQUEST, "{path}: {}", r.body);
        assert_valid("Error", &r.body);
        assert_eq!(r.body["details"]["fields"][0]["name"], "eventId", "{path}");
    }
}

/// Guards the `Availability` checks above against passing vacuously.
#[test]
fn the_contract_validator_rejects_bad_snapshots() {
    let text = std::fs::read_to_string(repo("contracts/openapi.yaml")).unwrap();
    let doc: Value = serde_norway::from_str(&text).unwrap();
    let good = doc["components"]["examples"]["Availability"]["value"].clone();
    assert!(common::contract("Availability").is_valid(&good));
    assert_eq!(
        decode(&good),
        [
            "AVAILABLE",
            "HELD",
            "SOLD",
            "BLOCKED",
            "AVAILABLE",
            "AVAILABLE",
            "AVAILABLE",
            "AVAILABLE"
        ]
    );

    let mut url_safe = good.clone();
    url_safe["statuses"] = json!("5A-_");
    let mut negative_seq = good.clone();
    negative_seq["seq"] = json!(-1);
    let mut no_seq = good.clone();
    no_seq.as_object_mut().unwrap().remove("seq");
    let mut extra = good.clone();
    extra["prices"] = json!([]);
    for bad in [url_safe, negative_seq, no_seq, extra] {
        assert!(!common::contract("Availability").is_valid(&bad), "{bad}");
    }
}
