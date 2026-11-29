//! `ticketing` service: HTTP wiring. Business logic lives in the `ticketing-*` crates.

use axum::http::header;
use axum::response::IntoResponse;
use axum::{Json, Router, extract::State, routing::get};
use platform::metrics::Metrics;
use serde::Serialize;
use sqlx::PgPool;

pub mod admin;
mod allowlist;
pub mod auth;
mod availability;
pub mod booking;
mod deletion;
mod devices;
mod events;
pub mod expiry;
pub mod firebase;
mod identity;
mod layouts;
mod me;
mod params;
mod pricing;
mod reservations;
pub mod seed;
pub mod session;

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

/// The service with the shared HTTP edge: request ids, limits, the error envelope (T3.2.1), access logs and
/// request metrics (T3.4.1). `/health` stays outside `/api/v1` and never touches the database (liveness).
pub fn router(pool: PgPool, metrics: Metrics) -> Router {
    router_with_auth(pool, metrics, None)
}

/// Explicit auth configuration; no implicit signing key or dev identity.
pub fn router_with_auth(pool: PgPool, metrics: Metrics, auth: Option<auth::SessionAuth>) -> Router {
    let sessions = auth
        .clone()
        .map(|a| auth::routes(pool.clone(), a))
        .unwrap_or_default();
    let app = Router::new()
        .route("/health", get(health))
        .nest("/api/v1", api())
        .with_state(pool)
        .merge(sessions);
    let app = if let Some(auth) = auth {
        app.layer(axum::Extension(auth))
    } else {
        app
    };
    platform::http::layers(app, platform::http::Limits::default(), metrics)
        .layer(axum::middleware::from_fn(reservations::no_store))
}

/// `/metrics` for the Prometheus scraper, served on its own listener (`METRICS_ADDR`), never on the public
/// port.
pub fn metrics_router(metrics: Metrics) -> Router {
    async fn scrape(State(metrics): State<Metrics>) -> impl IntoResponse {
        (
            [(header::CONTENT_TYPE, platform::metrics::CONTENT_TYPE)],
            metrics.render(),
        )
    }
    Router::new()
        .route("/metrics", get(scrape))
        .with_state(metrics)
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
mod boundary_tests;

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
        let response = router(pool(), Metrics::new())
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

    #[tokio::test]
    async fn metrics_are_scraped_on_their_own_router() {
        let metrics = Metrics::new();
        metrics.register_pool(pool());
        let app = router(pool(), metrics.clone());
        for path in ["/health", "/api/v1/events/not-an-id", "/api/v1/nope"] {
            let request = Request::get(path).body(Body::empty()).unwrap();
            app.clone().oneshot(request).await.unwrap();
        }
        // The public router has no /metrics.
        let (status, _) = get_path("/metrics").await;
        assert_eq!(status, StatusCode::NOT_FOUND);

        let response = metrics_router(metrics)
            .oneshot(Request::get("/metrics").body(Body::empty()).unwrap())
            .await
            .unwrap();
        assert_eq!(response.status(), StatusCode::OK);
        assert!(
            response.headers()[header::CONTENT_TYPE]
                .to_str()
                .unwrap()
                .starts_with("application/openmetrics-text")
        );
        let body = response.into_body().collect().await.unwrap().to_bytes();
        let text = std::str::from_utf8(&body).unwrap();
        for line in [
            r#"http_requests_total{method="GET",route="/health",status="200"} 1"#,
            r#"http_requests_total{method="GET",route="/api/v1/events/{event_id}",status="400"} 1"#,
            r#"http_requests_total{method="GET",route="unmatched",status="404"} 1"#,
            r#"http_request_duration_seconds_count{method="GET",route="/health"} 1"#,
            "db_pool_max_connections 10",
        ] {
            assert!(
                text.lines().any(|l| l == line),
                "missing `{line}` in\n{text}"
            );
        }
    }
}
