//! `GET /api/v1/events/{eventId}/pricing/{priceVersion}` (T3.2.4) on a fresh, migrated database with the
//! Sky Arena seed, served as `ticketing_app`. The runs must expand to exactly what `resolve_categories`
//! stored in `event_seat`, and a published version must keep its body after a newer one is resolved.

mod common;

use axum::http::StatusCode;
use common::{assert_valid, get, repo, seeded, seeded_venue};
use serde_json::{Value, json};
use sqlx::PgPool;
use uuid::Uuid;

const DRAFT_EVENT: u128 = 0x0194d000_0000_7000_8000_000000000005;
const IMMUTABLE: &str = "public, max-age=31536000, immutable";

/// Expands `runs` to one category id per seat in seat order (`None` = not for sale).
fn expand(pricing: &Value) -> Vec<Option<String>> {
    let categories = pricing["categories"].as_array().unwrap();
    let mut seats = Vec::new();
    for run in pricing["runs"].as_array().unwrap() {
        let (index, length) = (run[0].as_i64().unwrap(), run[1].as_u64().unwrap());
        let id = usize::try_from(index)
            .ok()
            .map(|i| categories[i]["id"].as_str().unwrap().to_owned());
        seats.extend(std::iter::repeat_n(id, usize::try_from(length).unwrap()));
    }
    seats
}

/// What `resolve_categories` stored: each seat's category in seat order, as `pcat_` ids.
async fn stored(app: &PgPool, event: Uuid) -> Vec<Option<String>> {
    let ids: Vec<Option<Uuid>> = sqlx::query_scalar(
        "SELECT es.category_id FROM event_seat es
         JOIN seat s ON s.venue_id = es.venue_id AND s.layout_version = es.layout_version AND s.id = es.seat_id
         WHERE es.event_id = $1 ORDER BY s.ord",
    )
    .bind(event)
    .fetch_all(app)
    .await
    .unwrap();
    ids.into_iter()
        .map(|id| id.map(|id| platform::id::typeid("pcat", id.as_u128())))
        .collect()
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
async fn runs_expand_to_the_stored_categories(pool: PgPool) {
    let app = seeded(&pool).await;
    let events = visible_events(&app).await;
    assert_eq!(events.len(), 4);
    for event in events {
        let id = event["id"].as_str().unwrap();
        let path = format!("/api/v1/events/{id}/pricing/{}", event["priceVersion"]);
        let r = get(&app, &path).await;
        assert_eq!(r.status, StatusCode::OK, "{path}: {}", r.body);
        assert_eq!(r.cache.as_deref(), Some(IMMUTABLE));
        assert_valid("Pricing", &r.body);
        assert_eq!(r.body["eventId"], id);
        assert_eq!(r.body["layoutVersion"], event["layoutVersion"]);
        assert_eq!(r.body["seatCount"], 249, "Sky Arena layout seatCount");

        let seats = expand(&r.body);
        assert_eq!(seats.len(), 249);
        assert_eq!(seats, stored(&app, uuid_of(id)).await, "{path}");
        // Adjacent runs never repeat an index (the encoding is minimal).
        let runs = r.body["runs"].as_array().unwrap();
        assert!(runs.windows(2).all(|w| w[0][0] != w[1][0]), "{path}");
        // Price range of the event = the categories of its current version.
        let prices: Vec<i64> = r.body["categories"]
            .as_array()
            .unwrap()
            .iter()
            .map(|c| c["priceVnd"].as_i64().unwrap())
            .collect();
        assert_eq!(event["priceRangeVnd"]["min"], *prices.iter().min().unwrap());
        assert_eq!(event["priceRangeVnd"]["max"], *prices.iter().max().unwrap());
    }
}

/// Stadium scale (40,644 seats): a query plan that re-runs the rule match per seat would hit the 10 s
/// request timeout here (it did, before the match was joined in Rust).
#[sqlx::test]
async fn stadium_pricing_is_served(pool: PgPool) {
    let app = seeded_venue(&pool, "stadium-40k").await;
    let event = visible_events(&app).await.remove(0);
    let id = event["id"].as_str().unwrap();
    let started = std::time::Instant::now();
    let r = get(
        &app,
        &format!("/api/v1/events/{id}/pricing/{}", event["priceVersion"]),
    )
    .await;
    let elapsed = started.elapsed();
    assert_eq!(r.status, StatusCode::OK, "{}", r.body);
    assert_valid("Pricing", &r.body);
    assert_eq!(r.body["seatCount"], 40_644);
    assert_eq!(expand(&r.body), stored(&app, uuid_of(id)).await);
    assert!(elapsed.as_secs() < 5, "took {elapsed:?}");
}

/// Section ids of the Sky Arena layout, in layout order.
fn sections() -> Vec<String> {
    let layout: Value = serde_json::from_str(
        &std::fs::read_to_string(repo("contracts/fixtures/sky-arena.layout.json")).unwrap(),
    )
    .unwrap();
    layout["sections"]
        .as_array()
        .unwrap()
        .iter()
        .map(|s| s["id"].as_str().unwrap().to_owned())
        .collect()
}

/// Adds price version 2 (not resolved): one flat category with a whole-section rule for each of
/// `sections`, as the app role.
async fn add_version_2(app: &PgPool, event: Uuid, sections: &[String]) {
    let category = Uuid::from_u128(0x0194d000_0000_7000_8000_0000000f0001);
    let mut tx = app.begin().await.unwrap();
    sqlx::query("INSERT INTO price_version (event_id, version) VALUES ($1, 2)")
        .bind(event)
        .execute(&mut *tx)
        .await
        .unwrap();
    sqlx::query(
        "INSERT INTO price_category (event_id, price_version, id, position, name, color, price_vnd)
         VALUES ($1, 2, $2, 0, 'Flat', '#3B82F6', 400000)",
    )
    .bind(event)
    .bind(category)
    .execute(&mut *tx)
    .await
    .unwrap();
    for section in sections {
        sqlx::query(
            "INSERT INTO price_rule (event_id, price_version, category_id, section_id) VALUES ($1, 2, $2, $3)",
        )
        .bind(event)
        .bind(category)
        .bind(section)
        .execute(&mut *tx)
        .await
        .unwrap();
    }
    tx.commit().await.unwrap();
}

async fn resolve_version_2(app: &PgPool, event: Uuid) {
    sqlx::query("SELECT resolve_categories($1, 2)")
        .bind(event)
        .execute(app)
        .await
        .unwrap();
}

/// A seat no rule prices (allowed only while BLOCKED) is a `-1` run, at its place in seat order.
#[sqlx::test]
async fn seats_without_a_rule_are_not_for_sale(pool: PgPool) {
    let app = seeded(&pool).await;
    let event = visible_events(&app).await.remove(0);
    let id = event["id"].as_str().unwrap();
    let event_uuid = uuid_of(id);
    let mut sections = sections();
    let unpriced = sections.remove(1);
    let blocked = sqlx::query(
        "UPDATE event_seat es SET status = 'BLOCKED' FROM seat s
         WHERE es.event_id = $1 AND s.venue_id = es.venue_id AND s.layout_version = es.layout_version
           AND s.id = es.seat_id AND s.section_id = $2",
    )
    .bind(event_uuid)
    .bind(&unpriced)
    .execute(&app)
    .await
    .unwrap()
    .rows_affected();
    assert!(blocked > 0);
    add_version_2(&app, event_uuid, &sections).await;
    resolve_version_2(&app, event_uuid).await;

    let r = get(&app, &format!("/api/v1/events/{id}/pricing/2")).await;
    assert_eq!(r.status, StatusCode::OK, "{}", r.body);
    assert_valid("Pricing", &r.body);
    let seats = expand(&r.body);
    assert_eq!(
        seats.iter().filter(|c| c.is_none()).count(),
        usize::try_from(blocked).unwrap()
    );
    assert!(
        r.body["runs"]
            .as_array()
            .unwrap()
            .iter()
            .any(|run| run[0] == -1)
    );
    assert_eq!(seats, stored(&app, event_uuid).await);
}

/// Version 2 is 404 until it is resolved (it can still change); after that, version 1 is unchanged and
/// version 2 matches the new stored categories.
#[sqlx::test]
async fn published_versions_never_change(pool: PgPool) {
    let app = seeded(&pool).await;
    let event = visible_events(&app).await.remove(0);
    let id = event["id"].as_str().unwrap();
    let event_uuid = uuid_of(id);
    assert_eq!(event["priceVersion"], 1);
    let v1_path = format!("/api/v1/events/{id}/pricing/1");
    let v2_path = format!("/api/v1/events/{id}/pricing/2");
    let v1 = get(&app, &v1_path).await.body;

    add_version_2(&app, event_uuid, &sections()).await;

    let r = get(&app, &v2_path).await;
    assert_eq!(r.status, StatusCode::NOT_FOUND, "unpublished: {}", r.body);

    resolve_version_2(&app, event_uuid).await;

    let after = get(&app, &v1_path).await;
    assert_eq!(after.status, StatusCode::OK);
    assert_eq!(after.body, v1, "a published price version must not change");

    let v2 = get(&app, &v2_path).await;
    assert_eq!(v2.status, StatusCode::OK, "{}", v2.body);
    assert_valid("Pricing", &v2.body);
    assert_eq!(v2.body["runs"], json!([[0, 249]]));
    assert_eq!(expand(&v2.body), stored(&app, event_uuid).await);
    assert_eq!(
        get(&app, &format!("/api/v1/events/{id}")).await.body["priceVersion"],
        2
    );
}

#[sqlx::test]
async fn draft_unknown_or_unused_versions_are_404(pool: PgPool) {
    let app = seeded(&pool).await;
    let id = visible_events(&app).await[0]["id"]
        .as_str()
        .unwrap()
        .to_owned();
    let draft = platform::id::typeid("evt", DRAFT_EVENT);
    let unknown = platform::id::typeid("evt", 0x0194d000_0000_7000_8000_0000000000ff);
    for path in [
        format!("/api/v1/events/{draft}/pricing/1"),
        format!("/api/v1/events/{unknown}/pricing/1"),
        format!("/api/v1/events/{id}/pricing/2"),
        format!("/api/v1/events/{id}/pricing/2147483647"),
    ] {
        let r = get(&app, &path).await;
        assert_eq!(r.status, StatusCode::NOT_FOUND, "{path}: {}", r.body);
        assert_valid("Error", &r.body);
        assert_eq!(
            r.cache, None,
            "{path}: an error must not be cached as immutable"
        );
    }
}

#[sqlx::test]
async fn bad_parameters_are_400_naming_the_field(pool: PgPool) {
    let app = seeded(&pool).await;
    let id = visible_events(&app).await[0]["id"]
        .as_str()
        .unwrap()
        .to_owned();
    let cases = [
        ("/api/v1/events/123/pricing/1".to_owned(), "eventId"),
        (
            "/api/v1/events/pcat_01jdx8w3k2e5r9t0b6n4c7m1qa/pricing/1".to_owned(),
            "eventId",
        ),
        (format!("/api/v1/events/{id}/pricing/0"), "priceVersion"),
        (format!("/api/v1/events/{id}/pricing/01"), "priceVersion"),
        (format!("/api/v1/events/{id}/pricing/v1"), "priceVersion"),
    ];
    for (path, field) in cases {
        let r = get(&app, &path).await;
        assert_eq!(r.status, StatusCode::BAD_REQUEST, "{path}: {}", r.body);
        assert_valid("Error", &r.body);
        assert_eq!(r.body["details"]["fields"][0]["name"], field, "{path}");
    }
}

/// Guards the `Pricing` checks above against passing vacuously.
#[test]
fn the_contract_validator_rejects_bad_pricing() {
    let text = std::fs::read_to_string(repo("contracts/openapi.yaml")).unwrap();
    let doc: Value = serde_norway::from_str(&text).unwrap();
    let good = doc["components"]["examples"]["Pricing"]["value"].clone();
    assert!(common::contract("Pricing").is_valid(&good));

    let mut bad_run = good.clone();
    bad_run["runs"] = json!([[0, 6, 1]]);
    let mut bad_index = good.clone();
    bad_index["runs"] = json!([[-2, 8]]);
    let mut bad_category = good.clone();
    bad_category["categories"][0]["id"] = json!("cat_1");
    let mut no_categories = good.clone();
    no_categories["categories"] = json!([]);
    for bad in [bad_run, bad_index, bad_category, no_categories] {
        assert!(!common::contract("Pricing").is_valid(&bad), "{bad}");
    }
}
