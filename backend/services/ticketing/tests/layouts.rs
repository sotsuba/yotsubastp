//! `GET /api/v1/venues/{venueId}/layouts/{layoutVersion}` (T3.2.3) on a fresh, migrated database holding
//! both layout fixtures (`contracts/fixtures/`), served as `ticketing_app`.

mod common;

use axum::http::StatusCode;
use common::{app_pool, assert_valid, get, repo};
use serde_json::Value;
use sqlx::PgPool;

const FIXTURES: [&str; 2] = ["sky-arena", "stadium-40k"];

fn fixture(venue: &str) -> Value {
    let path = repo(&format!("contracts/fixtures/{venue}.layout.json"));
    serde_json::from_str(&std::fs::read_to_string(path).unwrap()).unwrap()
}

/// Stores each fixture as version 1 of its venue (the insert also expands the seats), as the app role.
async fn with_fixtures(pool: &PgPool) -> PgPool {
    let app = app_pool(pool).await;
    for venue in FIXTURES {
        let layout = fixture(venue);
        sqlx::query("INSERT INTO venue (id, name, city, timezone) VALUES ($1, $2, 'Test', $3)")
            .bind(venue)
            .bind(layout["name"].as_str())
            .bind(layout["timezone"].as_str())
            .execute(&app)
            .await
            .unwrap();
        sqlx::query("INSERT INTO layout (venue_id, version, spec) VALUES ($1, $2, $3)")
            .bind(venue)
            .bind(i32::try_from(layout["version"].as_i64().unwrap()).unwrap())
            .bind(&layout)
            .execute(&app)
            .await
            .unwrap();
    }
    app
}

#[sqlx::test]
async fn serves_each_fixture_unchanged_and_immutable(pool: PgPool) {
    let app = with_fixtures(&pool).await;
    for venue in FIXTURES {
        let expected = fixture(venue);
        let path = format!("/api/v1/venues/{venue}/layouts/{}", expected["version"]);
        let r = get(&app, &path).await;
        assert_eq!(r.status, StatusCode::OK, "{path}: {}", r.body);
        assert_eq!(
            r.cache.as_deref(),
            Some("public, max-age=31536000, immutable")
        );
        assert_eq!(r.content_type.as_deref(), Some("application/json"));
        assert_valid("Layout", &r.body);
        // Equal as JSON values: jsonb keeps neither key order nor whitespace, and clients must not
        // depend on either.
        assert_eq!(r.body, expected, "{path}");
    }
}

#[sqlx::test]
async fn unknown_version_or_venue_is_404(pool: PgPool) {
    let app = with_fixtures(&pool).await;
    for path in [
        "/api/v1/venues/sky-arena/layouts/2",
        "/api/v1/venues/sky-arena/layouts/2147483647",
        "/api/v1/venues/orbit-dome/layouts/1",
    ] {
        let r = get(&app, path).await;
        assert_eq!(r.status, StatusCode::NOT_FOUND, "{path}: {}", r.body);
        assert_valid("Error", &r.body);
        assert_eq!(r.body["code"], "NOT_FOUND");
        assert_eq!(
            r.cache, None,
            "{path}: an error must not be cached as immutable"
        );
    }
}

#[sqlx::test]
async fn bad_parameters_are_400_naming_the_field(pool: PgPool) {
    let app = with_fixtures(&pool).await;
    let long = "x".repeat(41);
    let cases = [
        ("/api/v1/venues/sky_arena/layouts/1".to_owned(), "venueId"),
        ("/api/v1/venues/sky--arena/layouts/1".to_owned(), "venueId"),
        ("/api/v1/venues/s%C3%A2n/layouts/1".to_owned(), "venueId"),
        (format!("/api/v1/venues/{long}/layouts/1"), "venueId"),
        (
            "/api/v1/venues/sky-arena/layouts/0".to_owned(),
            "layoutVersion",
        ),
        (
            "/api/v1/venues/sky-arena/layouts/01".to_owned(),
            "layoutVersion",
        ),
        (
            "/api/v1/venues/sky-arena/layouts/-1".to_owned(),
            "layoutVersion",
        ),
        (
            "/api/v1/venues/sky-arena/layouts/v1".to_owned(),
            "layoutVersion",
        ),
        (
            "/api/v1/venues/sky-arena/layouts/2147483648".to_owned(),
            "layoutVersion",
        ),
    ];
    for (path, field) in cases {
        let r = get(&app, &path).await;
        assert_eq!(r.status, StatusCode::BAD_REQUEST, "{path}: {}", r.body);
        assert_valid("Error", &r.body);
        assert_eq!(r.body["code"], "VALIDATION_FAILED", "{path}");
        assert_eq!(r.body["details"]["fields"][0]["name"], field, "{path}");
    }
}

/// Guards the `Layout` check above against passing vacuously.
#[test]
fn the_contract_validator_rejects_bad_layouts() {
    let good = fixture("sky-arena");
    assert!(common::contract("Layout").is_valid(&good));

    let mut missing = good.clone();
    missing.as_object_mut().unwrap().remove("seatCount");
    let mut extra = good.clone();
    extra["prices"] = Value::Array(vec![]);
    let mut bad_version = good.clone();
    bad_version["version"] = Value::from(0);
    for bad in [missing, extra, bad_version] {
        assert!(!common::contract("Layout").is_valid(&bad), "{bad}");
    }
}
