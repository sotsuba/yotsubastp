//! Shared helpers of the HTTP integration tests: repo paths, a `ticketing_app` pool, contract validation
//! against `contracts/openapi.yaml` and one-shot requests through the router.

#![allow(dead_code)] // each test binary uses its own subset

use axum::body::Body;
use axum::http::{Request, StatusCode, header};
use http_body_util::BodyExt;
use serde_json::{Value, json};
use sqlx::postgres::PgPoolOptions;
use sqlx::{Executor, PgPool};
use std::path::PathBuf;
use tower::ServiceExt;

pub fn repo(path: &str) -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR"))
        .join("../../..")
        .join(path)
}

/// A pool on the same test database whose connections act as `ticketing_app` (the service's role), so a
/// missing grant fails the test.
pub async fn app_pool(pool: &PgPool) -> PgPool {
    PgPoolOptions::new()
        .after_connect(|conn, _| {
            Box::pin(async move {
                conn.execute("SET ROLE ticketing_app").await?;
                Ok(())
            })
        })
        .connect_with((*pool.connect_options()).clone())
        .await
        .unwrap()
}

/// [`app_pool`] with the Sky Arena seed (4 visible events, 1 DRAFT).
pub async fn seeded(pool: &PgPool) -> PgPool {
    seeded_venue(pool, "sky-arena").await
}

/// [`app_pool`] with the seed dataset of one venue.
pub async fn seeded_venue(pool: &PgPool, venue: &str) -> PgPool {
    let app = app_pool(pool).await;
    let mut seeds = ticketing::seed::load(
        &repo("backend/services/ticketing/seed"),
        &repo("contracts/fixtures"),
    )
    .unwrap();
    seeds.retain(|s| s.dataset.venue.id == venue);
    assert_eq!(seeds.len(), 1, "no seed dataset for {venue}");
    let mut conn = app.acquire().await.unwrap();
    ticketing::seed::run(&mut conn, &seeds).await.unwrap();
    drop(conn);
    app
}

/// Validator for one schema of the contract (`#/components/schemas/{name}`), formats checked.
pub fn contract(name: &str) -> jsonschema::Validator {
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

pub fn assert_valid(name: &str, body: &Value) {
    let errors: Vec<String> = contract(name)
        .iter_errors(body)
        .map(|e| format!("{} at {}", e, e.instance_path()))
        .collect();
    assert!(errors.is_empty(), "{name}: {errors:#?}\n{body:#}");
}

pub struct Reply {
    pub status: StatusCode,
    pub cache: Option<String>,
    pub content_type: Option<String>,
    pub body: Value,
}

pub async fn get(pool: &PgPool, path: &str) -> Reply {
    let response = ticketing::router(pool.clone(), platform::metrics::Metrics::new())
        .oneshot(Request::get(path).body(Body::empty()).unwrap())
        .await
        .unwrap();
    let status = response.status();
    let header = |name| {
        response
            .headers()
            .get(name)
            .map(|v: &axum::http::HeaderValue| v.to_str().unwrap().to_owned())
    };
    let cache = header(header::CACHE_CONTROL);
    let content_type = header(header::CONTENT_TYPE);
    let bytes = response.into_body().collect().await.unwrap().to_bytes();
    Reply {
        status,
        cache,
        content_type,
        body: serde_json::from_slice(&bytes).unwrap(),
    }
}
