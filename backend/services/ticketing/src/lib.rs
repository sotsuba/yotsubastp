//! `ticketing` service: HTTP wiring. Business logic lives in the `ticketing-*` crates.

use axum::{Json, Router, routing::get};
use serde::Serialize;
use sqlx::PgPool;

mod availability;
mod events;
mod layouts;
mod params;
mod pricing;
pub mod seed;

/// Schema migrations (`migrations/`), embedded in the binary.
pub static MIGRATOR: sqlx::migrate::Migrator = sqlx::migrate!();

#[derive(Serialize)]
struct Health {
    status: &'static str,
}

/// Liveness: the process is up and serving HTTP. Database readiness is added with the schema.
async fn health() -> Json<Health> {
    Json(Health { status: "ok" })
}

/// Public read API, under `/api/v1` (contract `servers`).
fn api() -> Router<PgPool> {
    Router::new()
        .route("/events", get(events::list))
        .route("/events/{event_id}", get(events::get))
        .route(
            "/venues/{venue_id}/layouts/{layout_version}",
            get(layouts::get),
        )
        .route(
            "/events/{event_id}/pricing/{price_version}",
            get(pricing::get),
        )
        .route("/events/{event_id}/availability", get(availability::get))
}

/// The service with the shared HTTP edge: request ids, limits and the error envelope (T3.2.1). `/health`
/// stays outside `/api/v1` and never touches the database (liveness).
pub fn router(pool: PgPool) -> Router {
    let app = Router::new()
        .route("/health", get(health))
        .nest("/api/v1", api())
        .with_state(pool);
    platform::http::layers(app, platform::http::Limits::default())
}

/// Resolves on Ctrl-C or SIGTERM (what `docker stop` sends), so in-flight requests can finish.
pub async fn shutdown_signal() {
    let ctrl_c = async {
        if let Err(e) = tokio::signal::ctrl_c().await {
            tracing::error!(error = %e, "cannot listen for Ctrl-C");
            std::future::pending::<()>().await;
        }
    };
    #[cfg(unix)]
    let terminate = async {
        match tokio::signal::unix::signal(tokio::signal::unix::SignalKind::terminate()) {
            Ok(mut s) => {
                s.recv().await;
            }
            Err(e) => {
                tracing::error!(error = %e, "cannot listen for SIGTERM");
                std::future::pending::<()>().await;
            }
        }
    };
    #[cfg(not(unix))]
    let terminate = std::future::pending::<()>();

    tokio::select! {
        () = ctrl_c => {},
        () = terminate => {},
    }
    tracing::info!("shutdown signal received, draining connections");
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::body::Body;
    use axum::http::{Request, StatusCode};
    use http_body_util::BodyExt;
    use tower::ServiceExt;

    /// A pool that never connects: these routes do not use the database.
    fn pool() -> PgPool {
        sqlx::postgres::PgPoolOptions::new()
            .connect_lazy("postgres://unused@127.0.0.1:1/unused")
            .unwrap()
    }

    async fn get_path(path: &str) -> (StatusCode, Vec<u8>) {
        let response = router(pool())
            .oneshot(Request::get(path).body(Body::empty()).unwrap())
            .await
            .unwrap();
        let status = response.status();
        let body = response.into_body().collect().await.unwrap().to_bytes();
        (status, body.to_vec())
    }

    #[tokio::test]
    async fn health_is_ok() {
        let (status, body) = get_path("/health").await;
        assert_eq!(status, StatusCode::OK);
        let json: serde_json::Value = serde_json::from_slice(&body).unwrap();
        assert_eq!(json, serde_json::json!({"status": "ok"}));
    }

    #[tokio::test]
    async fn unknown_path_is_a_404_envelope() {
        let (status, body) = get_path("/api/v1/nope").await;
        assert_eq!(status, StatusCode::NOT_FOUND);
        let json: serde_json::Value = serde_json::from_slice(&body).unwrap();
        assert_eq!(json["code"], "NOT_FOUND");
        assert_eq!(json["requestId"].as_str().unwrap().len(), 26);
    }
}
