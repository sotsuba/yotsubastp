//! `GET /api/v1/events` and `GET /api/v1/events/{eventId}` (T3.2.2) on a fresh, migrated database with the
//! Sky Arena seed (4 visible events, 1 DRAFT), served as `ticketing_app`. Every 200 body is validated
//! against `contracts/openapi.yaml`.

use axum::body::Body;
use axum::http::{Request, StatusCode, header};
use http_body_util::BodyExt;
use serde_json::{Value, json};
use sqlx::postgres::PgPoolOptions;
use sqlx::{Executor, PgPool};
use std::path::PathBuf;
use tower::ServiceExt;

const DRAFT_EVENT: u128 = 0x0194d000_0000_7000_8000_000000000005;

fn repo(path: &str) -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR"))
        .join("../../..")
        .join(path)
}

/// A pool of `ticketing_app` connections (the service's role), seeded with Sky Arena.
async fn seeded(pool: &PgPool) -> PgPool {
    let app = PgPoolOptions::new()
        .after_connect(|conn, _| {
            Box::pin(async move {
                conn.execute("SET ROLE ticketing_app").await?;
                Ok(())
            })
        })
        .connect_with((*pool.connect_options()).clone())
        .await
        .unwrap();
    let mut seeds = ticketing::seed::load(
        &repo("backend/services/ticketing/seed"),
        &repo("contracts/fixtures"),
    )
    .unwrap();
    seeds.retain(|s| s.dataset.venue.id == "sky-arena");
    let mut conn = app.acquire().await.unwrap();
    ticketing::seed::run(&mut conn, &seeds).await.unwrap();
    drop(conn);
    app
}

/// Validator for one schema of the contract (`#/components/schemas/{name}`), formats checked.
fn contract(name: &str) -> jsonschema::Validator {
    let text = std::fs::read_to_string(repo("contracts/openapi.yaml")).unwrap();
    let doc: Value = serde_norway::from_str(&text).unwrap();
    let schema = json!({
        "$schema": "https://json-schema.org/draft/2020-12/schema",
        "components": doc["components"],
        "$ref": format!("#/components/schemas/{name}"),
    });
    jsonschema::options()
        .should_validate_formats(true)
        .build(&schema)
        .unwrap()
}

fn assert_valid(name: &str, body: &Value) {
    let errors: Vec<String> = contract(name)
        .iter_errors(body)
        .map(|e| format!("{} at {}", e, e.instance_path()))
        .collect();
    assert!(errors.is_empty(), "{name}: {errors:#?}\n{body:#}");
}

struct Reply {
    status: StatusCode,
    cache: Option<String>,
    body: Value,
}

async fn get(pool: &PgPool, path: &str) -> Reply {
    let response = ticketing::router(pool.clone())
        .oneshot(Request::get(path).body(Body::empty()).unwrap())
        .await
        .unwrap();
    let status = response.status();
    let cache = response
        .headers()
        .get(header::CACHE_CONTROL)
        .map(|v| v.to_str().unwrap().to_owned());
    let bytes = response.into_body().collect().await.unwrap().to_bytes();
    Reply {
        status,
        cache,
        body: serde_json::from_slice(&bytes).unwrap(),
    }
}

fn event_id(n: u128) -> String {
    platform::id::typeid("evt", n)
}

#[sqlx::test]
async fn lists_visible_events_in_start_order(pool: PgPool) {
    let app = seeded(&pool).await;
    let r = get(&app, "/api/v1/events").await;
    assert_eq!(r.status, StatusCode::OK, "{}", r.body);
    assert_eq!(r.cache.as_deref(), Some("public, max-age=5"));
    assert_valid("EventPage", &r.body);

    let items = r.body["items"].as_array().unwrap();
    assert_eq!(items.len(), 4, "DRAFT must not be listed");
    assert!(items.iter().all(|e| e["id"] != event_id(DRAFT_EVENT)));
    let starts: Vec<&str> = items
        .iter()
        .map(|e| e["startsAt"].as_str().unwrap())
        .collect();
    assert!(starts.windows(2).all(|w| w[0] <= w[1]), "{starts:?}");
    assert_eq!(r.body["nextCursor"], Value::Null);

    // Seed: "Sóng Âm Live 2026" starts at 19:30 venue time (UTC+7) → 12:30Z; prices 500k–3M VND.
    let song_am = items
        .iter()
        .find(|e| e["title"] == "Sóng Âm Live 2026")
        .unwrap();
    assert!(
        song_am["startsAt"]
            .as_str()
            .unwrap()
            .ends_with("T12:30:00Z"),
        "{song_am}"
    );
    assert_eq!(song_am["venue"]["timezone"], "Asia/Ho_Chi_Minh");
    assert_eq!(
        song_am["priceRangeVnd"],
        json!({"min": 500_000, "max": 3_000_000})
    );
    assert_eq!(song_am["status"], "ON_SALE");
}

#[sqlx::test]
async fn cursor_pages_cover_the_list_once(pool: PgPool) {
    let app = seeded(&pool).await;
    let all = get(&app, "/api/v1/events").await.body["items"].clone();

    let mut seen = Vec::new();
    let mut path = "/api/v1/events?limit=1".to_owned();
    loop {
        let r = get(&app, &path).await;
        assert_eq!(r.status, StatusCode::OK, "{}", r.body);
        assert_valid("EventPage", &r.body);
        assert_eq!(r.body["items"].as_array().unwrap().len(), 1);
        seen.push(r.body["items"][0].clone());
        match r.body["nextCursor"].as_str() {
            Some(cursor) => path = format!("/api/v1/events?limit=1&cursor={cursor}"),
            None => break,
        }
    }
    assert_eq!(Value::Array(seen), all);

    let two = get(&app, "/api/v1/events?limit=2").await.body;
    assert_eq!(two["items"].as_array().unwrap().len(), 2);
    assert!(two["nextCursor"].is_string());
}

#[sqlx::test]
async fn gets_one_visible_event(pool: PgPool) {
    let app = seeded(&pool).await;
    let first = get(&app, "/api/v1/events?limit=1").await.body["items"][0].clone();
    let r = get(
        &app,
        &format!("/api/v1/events/{}", first["id"].as_str().unwrap()),
    )
    .await;
    assert_eq!(r.status, StatusCode::OK, "{}", r.body);
    assert_eq!(r.cache.as_deref(), Some("public, max-age=5"));
    assert_valid("Event", &r.body);
    assert_eq!(r.body, first);
}

#[sqlx::test]
async fn draft_and_unknown_events_are_404(pool: PgPool) {
    let app = seeded(&pool).await;
    for id in [DRAFT_EVENT, 0x0194d000_0000_7000_8000_0000000000ff] {
        let r = get(&app, &format!("/api/v1/events/{}", event_id(id))).await;
        assert_eq!(r.status, StatusCode::NOT_FOUND, "{}", r.body);
        assert_valid("Error", &r.body);
        assert_eq!(r.body["code"], "NOT_FOUND");
    }
}

#[sqlx::test]
async fn bad_parameters_are_400_naming_the_field(pool: PgPool) {
    let app = seeded(&pool).await;
    let cases = [
        ("/api/v1/events?limit=0", "limit"),
        ("/api/v1/events?limit=101", "limit"),
        ("/api/v1/events?limit=abc", "limit"),
        ("/api/v1/events?cursor=nope", "cursor"),
        ("/api/v1/events?cursor=", "cursor"),
        ("/api/v1/events/123", "eventId"),
        ("/api/v1/events/EVT_01JDX8W3K2E5R9T0B6N4C7M1QA", "eventId"),
        ("/api/v1/events/ord_01jdx8w3k2e5r9t0b6n4c7m1qa", "eventId"),
    ];
    for (path, field) in cases {
        let r = get(&app, path).await;
        assert_eq!(r.status, StatusCode::BAD_REQUEST, "{path}: {}", r.body);
        assert_valid("Error", &r.body);
        assert_eq!(r.body["code"], "VALIDATION_FAILED", "{path}");
        assert_eq!(r.body["details"]["fields"][0]["name"], field, "{path}");
    }
}

/// Guards the contract checks above against passing vacuously.
#[test]
fn the_contract_validator_rejects_bad_events() {
    let text = std::fs::read_to_string(repo("contracts/openapi.yaml")).unwrap();
    let doc: Value = serde_norway::from_str(&text).unwrap();
    let good = doc["components"]["examples"]["Event"]["value"].clone();
    assert!(contract("Event").is_valid(&good));

    let mut missing = good.clone();
    missing.as_object_mut().unwrap().remove("priceVersion");
    let mut extra = good.clone();
    extra["seats"] = json!([]);
    let mut bad_id = good.clone();
    bad_id["id"] = json!("0194d000-0000-7000-8000-000000000001");
    let mut bad_time = good.clone();
    bad_time["startsAt"] = json!("tomorrow");
    for bad in [missing, extra, bad_id, bad_time] {
        assert!(!contract("Event").is_valid(&bad), "{bad}");
    }
}
