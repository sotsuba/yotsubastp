//! Buyer reservation HTTP boundary: create, owner read/release and mock confirmation.
use crate::{
    auth::{AccessSession, SessionAuth},
    booking, params, session,
};
use axum::{
    Json, Router,
    body::Bytes,
    extract::{Path, State, rejection::JsonRejection},
    http::{HeaderMap, StatusCode, header},
    middleware,
    response::{IntoResponse, Response},
    routing::{get, post},
};
use platform::{error::ErrorCode, http::ApiError, id::parse_typeid};
use serde::Deserialize;
use sqlx::PgPool;
use uuid::Uuid;

#[derive(Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct Create {
    event_id: String,
    seat_ids: Vec<String>,
}
async fn create(
    State((pool, _)): State<(PgPool, SessionAuth)>,
    access: AccessSession,
    headers: HeaderMap,
    input: Result<Json<Create>, JsonRejection>,
) -> Result<Response, ApiError> {
    let input = input
        .map_err(|error| {
            if error.status() == StatusCode::PAYLOAD_TOO_LARGE {
                ApiError::new(ErrorCode::PayloadTooLarge)
            } else {
                ApiError::invalid_field("body", "must contain eventId and seatIds only")
            }
        })?
        .0;
    let key = key(&headers)?;
    let account = Uuid::from_u128(
        parse_typeid("acc", &access.0.sub)
            .ok_or_else(|| ApiError::new(ErrorCode::Unauthenticated))?,
    );
    session::limit(&pool, &format!("account:{account}"), 30).await?;
    let body = booking::create_keyed(
        &pool,
        &access,
        params::event_id(&input.event_id)?,
        &input.seat_ids,
        key,
    )
    .await?;
    Ok((
        StatusCode::CREATED,
        [(header::CACHE_CONTROL, "no-store")],
        Json(body),
    )
        .into_response())
}
fn key(headers: &HeaderMap) -> Result<&str, ApiError> {
    let mut keys = headers.get_all("Idempotency-Key").iter();
    keys.next()
        .and_then(|v| v.to_str().ok())
        .filter(|_| keys.next().is_none())
        .ok_or_else(|| ApiError::invalid_field("Idempotency-Key", "exactly one key is required"))
}
fn reservation_id(raw: &str) -> Result<Uuid, ApiError> {
    parse_typeid("res", raw)
        .map(Uuid::from_u128)
        .ok_or_else(|| ApiError::invalid_field("reservationId", "must be a reservation TypeID"))
}
async fn budget(pool: &PgPool, access: &AccessSession) -> Result<(), ApiError> {
    let account = Uuid::from_u128(
        parse_typeid("acc", &access.0.sub)
            .ok_or_else(|| ApiError::new(ErrorCode::Unauthenticated))?,
    );
    session::limit(pool, &format!("account:{account}"), 30).await
}
async fn read(
    State((pool, _)): State<(PgPool, SessionAuth)>,
    Path(raw): Path<String>,
    access: AccessSession,
) -> Result<Json<ticketing_inventory::hold::Hold>, ApiError> {
    budget(&pool, &access).await?;
    Ok(Json(
        booking::read_owned(&pool, &access, reservation_id(&raw)?).await?,
    ))
}
async fn release(
    State((pool, _)): State<(PgPool, SessionAuth)>,
    Path(raw): Path<String>,
    access: AccessSession,
) -> Result<Json<ticketing_inventory::hold::Hold>, ApiError> {
    budget(&pool, &access).await?;
    Ok(Json(
        booking::release(&pool, &access, reservation_id(&raw)?).await?,
    ))
}
async fn confirm(
    State((pool, _)): State<(PgPool, SessionAuth)>,
    Path(raw): Path<String>,
    access: AccessSession,
    headers: HeaderMap,
    body: Bytes,
) -> Result<Json<serde_json::Value>, ApiError> {
    if !body.is_empty() {
        return Err(ApiError::invalid_field("body", "must be empty"));
    }
    budget(&pool, &access).await?;
    Ok(Json(
        booking::confirm(&pool, &access, reservation_id(&raw)?, key(&headers)?).await?,
    ))
}
pub(crate) fn routes(pool: PgPool, auth: SessionAuth) -> Router<(PgPool, SessionAuth)> {
    Router::new()
        .route("/api/v1/reservations", post(create))
        .route(
            "/api/v1/reservations/{reservation_id}",
            get(read).delete(release),
        )
        .route(
            "/api/v1/reservations/{reservation_id}/confirm",
            post(confirm),
        )
        .route_layer(middleware::from_fn_with_state(
            (pool, auth),
            session::ip_limit,
        ))
}

// Outside the shared edge so auth/JSON/body-limit/timeout errors also carry the resource's policy.
pub(crate) async fn no_store(
    request: axum::extract::Request,
    next: axum::middleware::Next,
) -> Response {
    let path = request.uri().path();
    let private = path == "/api/v1/reservations"
        || path.starts_with("/api/v1/reservations/")
        || path == "/api/v1/me"
        || path.starts_with("/admin/");
    let mut response = next.run(request).await;
    if private {
        response.headers_mut().insert(
            header::CACHE_CONTROL,
            axum::http::HeaderValue::from_static("no-store"),
        );
    }
    response
}
