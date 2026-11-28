//! JSON request logs (threat model B9): every line of a request carries its id; paths' query strings,
//! headers, bodies and panic payloads are never logged.
//!
//! Its own test binary with one test: it installs the global subscriber, which a parallel test in the same
//! binary could not share reliably.

use axum::Router;
use axum::body::{Body, Bytes};
use axum::http::{Request, header};
use axum::routing::{get, post};
use platform::http::{ApiError, Limits, REQUEST_ID, layers};
use platform::metrics::Metrics;
use serde_json::Value;
use std::sync::{Arc, Mutex};
use tower::ServiceExt;

#[derive(Clone, Default)]
struct Captured(Arc<Mutex<Vec<u8>>>);

impl std::io::Write for Captured {
    fn write(&mut self, buf: &[u8]) -> std::io::Result<usize> {
        self.0.lock().unwrap().extend_from_slice(buf);
        Ok(buf.len())
    }
    fn flush(&mut self) -> std::io::Result<()> {
        Ok(())
    }
}

impl<'a> tracing_subscriber::fmt::MakeWriter<'a> for Captured {
    type Writer = Self;
    fn make_writer(&'a self) -> Self {
        self.clone()
    }
}

fn app() -> Router {
    let router = Router::new()
        .route("/echo", post(|body: Bytes| async move { body }))
        .route(
            "/events/{event_id}",
            get(|| async { Err::<(), _>(ApiError::internal("connection refused")) }),
        )
        .route("/panic", get(|| async { panic!("panic-s3cret") }));
    layers(router, Limits::default(), Metrics::new())
}

#[tokio::test]
async fn logs_carry_the_request_id_but_no_queries_headers_bodies_or_panic_payloads() {
    let captured = Captured::default();
    let filter = tracing_subscriber::EnvFilter::new("info");
    tracing::subscriber::set_global_default(platform::logging::json(filter, captured.clone()))
        .unwrap();

    let cases = [
        ("POST", "/echo", "/echo", 200),
        (
            "GET",
            "/events/evt_query-path-id",
            "/events/{event_id}",
            500,
        ),
        ("GET", "/panic", "/panic", 500),
        ("GET", "/nope", "unmatched", 404),
    ];
    let mut ids = Vec::new();
    for (method, path, _, _) in cases {
        let request = Request::builder()
            .method(method)
            .uri(format!("{path}?token=query-s3cret"))
            .header(header::AUTHORIZATION, "Bearer header-s3cret")
            .header(header::COOKIE, "session=cookie-s3cret")
            .body(Body::from("body-s3cret"))
            .unwrap();
        let response = app().oneshot(request).await.unwrap();
        ids.push(response.headers()[REQUEST_ID].to_str().unwrap().to_owned());
    }

    let text = String::from_utf8(captured.0.lock().unwrap().clone()).unwrap();
    let lines: Vec<Value> = text
        .lines()
        .map(|l| serde_json::from_str(l).unwrap())
        .collect();
    let access: Vec<&Value> = lines.iter().filter(|l| l["message"] == "request").collect();
    assert_eq!(access.len(), cases.len(), "{text}");
    for ((line, id), (method, _, route, status)) in access.iter().zip(&ids).zip(cases) {
        assert_eq!(line["level"], "INFO", "{line}");
        assert_eq!(line["span"]["request_id"], id.as_str(), "{line}");
        assert_eq!(line["span"]["method"], method, "{line}");
        assert_eq!(line["route"], route, "{line}");
        assert_eq!(line["status"], status, "{line}");
        assert!(line["latency_ms"].is_f64(), "{line}");
    }
    // Error lines are inside the same request span, so they carry the id too.
    let error_ids: Vec<&Value> = lines
        .iter()
        .filter(|l| l["level"] == "ERROR")
        .map(|l| &l["span"]["request_id"])
        .collect();
    assert_eq!(error_ids, [ids[1].as_str(), ids[2].as_str()], "{text}");

    for secret in ["s3cret", "query-path-id"] {
        assert!(!text.contains(secret), "`{secret}` logged:\n{text}");
    }
}
