//! `GET /api/v1/venues/{venueId}/layouts/{layoutVersion}` (contracts/openapi.yaml, T3.2.3).

use axum::extract::{Path, State};
use axum::http::header;
use axum::response::IntoResponse;
use platform::http::ApiError;
use sqlx::PgPool;
use ticketing_catalog::layouts;

use crate::params::{self, CACHE_IMMUTABLE};

pub async fn get(
    State(pool): State<PgPool>,
    Path((venue_id, raw_version)): Path<(String, String)>,
) -> Result<impl IntoResponse, ApiError> {
    if !platform::id::is_natural_id(&venue_id) {
        return Err(ApiError::invalid_field(
            "venueId",
            "must be a venue id (letters, digits and single dashes, at most 40 characters)",
        ));
    }
    let version = params::version("layoutVersion", &raw_version)?;
    let spec = layouts::get(&pool, &venue_id, version)
        .await?
        .ok_or_else(ApiError::not_found)?;
    Ok((
        [
            (header::CONTENT_TYPE, "application/json"),
            (header::CACHE_CONTROL, CACHE_IMMUTABLE),
        ],
        spec,
    ))
}
