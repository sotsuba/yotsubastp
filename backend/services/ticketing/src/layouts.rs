//! `GET /api/v1/venues/{venueId}/layouts/{layoutVersion}` (contracts/openapi.yaml, T3.2.3).

use axum::extract::{Path, State};
use axum::http::header;
use axum::response::IntoResponse;
use platform::http::ApiError;
use sqlx::PgPool;
use ticketing_catalog::layouts;

/// A layout version never changes once published (a change is a new version), so the URL is immutable.
const CACHE_IMMUTABLE: &str = "public, max-age=31536000, immutable";

/// A canonical version number: decimal digits without sign or leading zero, 1..=i32::MAX. Spellings such
/// as `01` or `+1` are refused rather than served, so one layout has exactly one immutable URL.
fn version(raw: &str) -> Option<i32> {
    if raw.starts_with('0') || !raw.bytes().all(|b| b.is_ascii_digit()) {
        return None;
    }
    raw.parse().ok()
}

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
    let version = version(&raw_version).ok_or_else(|| {
        ApiError::invalid_field(
            "layoutVersion",
            "must be an integer from 1, without leading zeros",
        )
    })?;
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

#[cfg(test)]
mod tests {
    use super::version;

    #[test]
    fn versions_are_canonical() {
        assert_eq!(version("1"), Some(1));
        assert_eq!(version("2147483647"), Some(i32::MAX));
        for bad in ["", "0", "01", "+1", "-1", "1.0", " 1", "2147483648", "x"] {
            assert_eq!(version(bad), None, "{bad:?}");
        }
    }
}
