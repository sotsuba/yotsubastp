//! `GET /api/v1/events/{eventId}/pricing/{priceVersion}` (contracts/openapi.yaml, T3.2.4).

use axum::Json;
use axum::extract::{Path, State};
use axum::http::header;
use axum::response::IntoResponse;
use platform::http::ApiError;
use sqlx::PgPool;
use ticketing_catalog::pricing;

use crate::params::{self, CACHE_IMMUTABLE};

pub async fn get(
    State(pool): State<PgPool>,
    Path((event_id, raw_version)): Path<(String, String)>,
) -> Result<impl IntoResponse, ApiError> {
    let id = params::event_id(&event_id)?;
    let version = params::version("priceVersion", &raw_version)?;
    let pricing = pricing::get(&pool, id, version)
        .await?
        .ok_or_else(ApiError::not_found)?;
    Ok(([(header::CACHE_CONTROL, CACHE_IMMUTABLE)], Json(pricing)))
}
