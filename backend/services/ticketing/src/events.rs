//! `GET /api/v1/events`, `GET /api/v1/events/{eventId}` (contracts/openapi.yaml, T3.2.2).

use axum::Json;
use axum::extract::{Path, Query, State};
use axum::http::header;
use axum::response::IntoResponse;
use platform::http::ApiError;
use serde::Deserialize;
use sqlx::PgPool;
use ticketing_catalog::events::{self, Cursor, EVENT_PREFIX};
use uuid::Uuid;

/// Catalog data changes rarely and is not inventory: a short shared cache is fine.
const CACHE_SHORT: &str = "public, max-age=5";
const DEFAULT_LIMIT: u16 = 20;
const MAX_LIMIT: u16 = 100;

/// Raw strings, checked below, so a bad value gets a field-specific 400.
#[derive(Deserialize)]
pub struct ListParams {
    cursor: Option<String>,
    limit: Option<String>,
}

fn limit(raw: Option<&str>) -> Result<u16, ApiError> {
    let Some(raw) = raw else {
        return Ok(DEFAULT_LIMIT);
    };
    raw.parse::<u16>()
        .ok()
        .filter(|n| (1..=MAX_LIMIT).contains(n))
        .ok_or_else(|| ApiError::invalid_field("limit", "must be an integer between 1 and 100"))
}

fn cursor(raw: Option<&str>) -> Result<Option<Cursor>, ApiError> {
    raw.map(|raw| {
        Some(raw)
            .filter(|r| (1..=200).contains(&r.len()))
            .and_then(Cursor::decode)
            .ok_or_else(|| {
                ApiError::invalid_field("cursor", "must be a nextCursor from a previous page")
            })
    })
    .transpose()
}

pub async fn list(
    State(pool): State<PgPool>,
    Query(params): Query<ListParams>,
) -> Result<impl IntoResponse, ApiError> {
    let limit = limit(params.limit.as_deref())?;
    let after = cursor(params.cursor.as_deref())?;
    let page = events::list(&pool, after, limit).await?;
    Ok(([(header::CACHE_CONTROL, CACHE_SHORT)], Json(page)))
}

pub async fn get(
    State(pool): State<PgPool>,
    Path(event_id): Path<String>,
) -> Result<impl IntoResponse, ApiError> {
    let id = platform::id::parse_typeid(EVENT_PREFIX, &event_id).ok_or_else(|| {
        ApiError::invalid_field(
            "eventId",
            "must be an event id (evt_ + 26 base32 characters)",
        )
    })?;
    let event = events::get(&pool, Uuid::from_u128(id))
        .await?
        .ok_or_else(ApiError::not_found)?;
    Ok(([(header::CACHE_CONTROL, CACHE_SHORT)], Json(event)))
}
