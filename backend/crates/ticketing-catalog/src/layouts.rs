//! Immutable venue layout versions (the `Layout` schema of contracts/openapi.yaml).

use sqlx::PgPool;

/// The stored document of layout `venue_id`/`version` as JSON text; `None` if there is no such version.
///
/// The `layout.spec` column already holds the contract document (the seed stores the fixture, and the
/// table checks `venueId`, `version`, `sections` and `seatCount`), so it is served as is, without a
/// round trip through Rust types. A layout is static geometry with no inventory or prices: every stored
/// version is public, whichever events use it.
pub async fn get(
    pool: &PgPool,
    venue_id: &str,
    version: i32,
) -> Result<Option<String>, sqlx::Error> {
    sqlx::query_scalar!(
        r#"SELECT spec::text AS "spec!" FROM layout WHERE venue_id = $1 AND version = $2"#,
        venue_id,
        version,
    )
    .fetch_optional(pool)
    .await
}
