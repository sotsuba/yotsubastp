//! `GET /api/v1/events/{eventId}/availability` (contracts/openapi.yaml, T3.2.5).

use axum::Json;
use axum::extract::{Path, State};
use axum::http::header;
use axum::response::IntoResponse;
use platform::http::ApiError;
use sqlx::PgPool;
use ticketing_inventory::availability;

use crate::params;

/// Unversioned and changing with every hold: shared caches (the edge, ADR 036) may serve it for 1 s.
const CACHE_SNAPSHOT: &str = "public, max-age=1";

pub async fn get(
    State(pool): State<PgPool>,
    Path(event_id): Path<String>,
) -> Result<impl IntoResponse, ApiError> {
    let id = params::event_id(&event_id)?;
    let snapshot = availability::get(&pool, id)
        .await?
        .ok_or_else(ApiError::not_found)?;
    Ok(([(header::CACHE_CONTROL, CACHE_SNAPSHOT)], Json(snapshot)))
}
