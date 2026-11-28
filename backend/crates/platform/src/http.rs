//! HTTP edge shared by services (threat model B3, B9): request ids, the error envelope on every non-2xx
//! response, a request body cap, a request timeout and panic catching.
//!
//! One outer middleware renders every error, whatever produced it (a handler's [`ApiError`], an axum
//! extractor rejection, the 404 fallback, 405, the body cap, the timeout or a panic): the original body is
//! dropped and replaced by `{code, message, requestId, details}`, so rejection texts and error sources never
//! reach a client. Internal errors are logged with the request id instead.

use crate::error::{ErrorBody, ErrorCode};
use axum::Router;
use axum::extract::Request;
use axum::http::{HeaderName, HeaderValue, StatusCode, header};
use axum::middleware::{self, Next};
use axum::response::{IntoResponse, Response};
use serde_json::{Map, Value, json};
use std::time::Duration;
use tower_http::catch_panic::CatchPanicLayer;
use tower_http::limit::RequestBodyLimitLayer;
use tower_http::timeout::TimeoutLayer;

pub const REQUEST_ID: HeaderName = HeaderName::from_static("x-request-id");

/// The current request's id, as a request extension for handlers.
#[derive(Debug, Clone)]
pub struct RequestId(pub String);

/// Limits applied to every request.
#[derive(Debug, Clone, Copy)]
pub struct Limits {
    pub max_body_bytes: usize,
    pub timeout: Duration,
}

impl Default for Limits {
    /// The read API takes no bodies; 64 KiB leaves room for the small JSON bodies of P04. Streaming
    /// responses (SSE, P05) will need a route without the timeout.
    fn default() -> Self {
        Self {
            max_body_bytes: 64 * 1024,
            timeout: Duration::from_secs(10),
        }
    }
}

/// A handler error. Only `code` and `details` reach the client; an internal source is logged.
#[derive(Debug, Clone)]
pub struct ApiError {
    code: ErrorCode,
    details: Option<Map<String, Value>>,
    internal: Option<String>,
}

impl ApiError {
    pub fn new(code: ErrorCode) -> Self {
        Self {
            code,
            details: None,
            internal: None,
        }
    }

    pub fn not_found() -> Self {
        Self::new(ErrorCode::NotFound)
    }

    /// `VALIDATION_FAILED` naming one field: `details.fields = [{name, reason}]`. `reason` is shown to the
    /// client, so it must describe the rule (e.g. "must be between 1 and 100"), not echo internals.
    pub fn invalid_field(name: &str, reason: &str) -> Self {
        let details = json!({"fields": [{"name": name, "reason": reason}]});
        Self {
            details: details.as_object().cloned(),
            ..Self::new(ErrorCode::ValidationFailed)
        }
    }

    /// `INTERNAL`; `source` goes to the log with the request id, never to the client.
    pub fn internal(source: impl std::fmt::Display) -> Self {
        Self {
            internal: Some(source.to_string()),
            ..Self::new(ErrorCode::Internal)
        }
    }

    pub fn code(&self) -> ErrorCode {
        self.code
    }
}

impl From<sqlx::Error> for ApiError {
    fn from(e: sqlx::Error) -> Self {
        Self::internal(e)
    }
}

/// The envelope middleware renders the body; the error travels as a response extension.
impl IntoResponse for ApiError {
    fn into_response(self) -> Response {
        let mut response = status(self.code).into_response();
        response.extensions_mut().insert(self);
        response
    }
}

fn status(code: ErrorCode) -> StatusCode {
    StatusCode::from_u16(code.http_status()).unwrap_or(StatusCode::INTERNAL_SERVER_ERROR)
}

/// Code for an error response that did not come from an [`ApiError`].
fn code_for(status: StatusCode) -> ErrorCode {
    match status {
        StatusCode::NOT_FOUND => ErrorCode::NotFound,
        StatusCode::METHOD_NOT_ALLOWED => ErrorCode::MethodNotAllowed,
        StatusCode::PAYLOAD_TOO_LARGE => ErrorCode::PayloadTooLarge,
        StatusCode::TOO_MANY_REQUESTS => ErrorCode::RateLimited,
        StatusCode::SERVICE_UNAVAILABLE => ErrorCode::Timeout,
        s if s.is_client_error() => ErrorCode::ValidationFailed,
        _ => ErrorCode::Internal,
    }
}

/// An incoming id is echoed only if it is short and plain: 1–64 of `A-Z a-z 0-9 - _ .`.
fn valid_request_id(id: &str) -> bool {
    (1..=64).contains(&id.len())
        && id
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'.'))
}

async fn envelope(mut request: Request, next: Next) -> Response {
    let id = request
        .headers()
        .get(&REQUEST_ID)
        .and_then(|v| v.to_str().ok())
        .filter(|v| valid_request_id(v))
        .map_or_else(crate::id::new_request_id, str::to_owned);
    request.extensions_mut().insert(RequestId(id.clone()));

    let mut response = next.run(request).await;
    let s = response.status();
    if s.is_client_error() || s.is_server_error() {
        response = render(response, &id);
    }
    if let Ok(value) = HeaderValue::from_str(&id) {
        response.headers_mut().insert(REQUEST_ID, value);
    }
    response
}

fn render(response: Response, id: &str) -> Response {
    let (parts, _body) = response.into_parts();
    let error = parts.extensions.get::<ApiError>().cloned();
    let code = error
        .as_ref()
        .map_or_else(|| code_for(parts.status), |e| e.code);
    match &error {
        Some(ApiError {
            internal: Some(source),
            ..
        }) => tracing::error!(request_id = id, error = %source, "internal error"),
        None if parts.status.is_server_error() => {
            tracing::error!(
                request_id = id,
                status = parts.status.as_u16(),
                "server error"
            )
        }
        _ => {}
    }
    let mut body = ErrorBody::new(code, id);
    body.details = error.and_then(|e| e.details);

    let mut out = (status(code), axum::Json(body)).into_response();
    // Headers a client needs to act on the error; everything else is dropped with the old body.
    for name in [header::ALLOW, header::RETRY_AFTER] {
        if let Some(value) = parts.headers.get(&name) {
            out.headers_mut().insert(name, value.clone());
        }
    }
    out
}

/// Wraps a service's router: unknown paths answer 404, and every request gets the limits, a request id
/// and the error envelope.
pub fn layers(router: Router, limits: Limits) -> Router {
    router
        .fallback(|| async { ApiError::not_found() })
        .layer(CatchPanicLayer::new())
        .layer(TimeoutLayer::with_status_code(
            StatusCode::SERVICE_UNAVAILABLE,
            limits.timeout,
        ))
        .layer(RequestBodyLimitLayer::new(limits.max_body_bytes))
        .layer(middleware::from_fn(envelope))
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::body::{Body, Bytes};
    use axum::extract::Query;
    use axum::routing::{get, post};
    use http_body_util::BodyExt;
    use serde::Deserialize;
    use tower::ServiceExt;

    #[derive(Deserialize)]
    struct Page {
        limit: u32,
    }

    async fn page(Query(p): Query<Page>) -> Result<&'static str, ApiError> {
        if (1..=100).contains(&p.limit) {
            Ok("ok")
        } else {
            Err(ApiError::invalid_field(
                "limit",
                "must be between 1 and 100",
            ))
        }
    }

    fn app() -> Router {
        let router = Router::new()
            .route("/page", get(page))
            .route(
                "/db",
                get(|| async {
                    Err::<(), _>(ApiError::internal(
                        "password authentication failed for ticketing_app",
                    ))
                }),
            )
            .route("/panic", get(|| async { panic!("secret state") }))
            .route(
                "/slow",
                get(|| async { tokio::time::sleep(Duration::from_secs(5)).await }),
            )
            .route("/echo", post(|body: Bytes| async move { body }));
        layers(
            router,
            Limits {
                max_body_bytes: 16,
                timeout: Duration::from_millis(50),
            },
        )
    }

    async fn send(request: Request<Body>) -> (StatusCode, Option<String>, Option<String>, Value) {
        let response = app().oneshot(request).await.unwrap();
        let header = |n: HeaderName| {
            response
                .headers()
                .get(n)
                .map(|v| v.to_str().unwrap().to_owned())
        };
        let (status, id, allow) = (response.status(), header(REQUEST_ID), header(header::ALLOW));
        let bytes = response.into_body().collect().await.unwrap().to_bytes();
        let body = serde_json::from_slice(&bytes).unwrap_or(Value::Null);
        (status, id, allow, body)
    }

    async fn get_path(path: &str) -> (StatusCode, Option<String>, Option<String>, Value) {
        send(Request::get(path).body(Body::empty()).unwrap()).await
    }

    /// Status and code as expected, `requestId` = `X-Request-Id`, and only the contract's fields.
    fn assert_envelope(status: StatusCode, id: &Option<String>, body: &Value, code: ErrorCode) {
        assert_eq!(status.as_u16(), code.http_status(), "{body}");
        assert_eq!(body["code"], serde_json::to_value(code).unwrap());
        assert_eq!(body["message"], code.message());
        assert_eq!(body["requestId"].as_str(), id.as_deref());
        for key in body.as_object().unwrap().keys() {
            assert!(
                ["code", "message", "requestId", "details"].contains(&key.as_str()),
                "{key}"
            );
        }
    }

    #[tokio::test]
    async fn unknown_path_is_a_404_envelope_with_a_generated_id() {
        let (status, id, _, body) = get_path("/nope").await;
        assert_envelope(status, &id, &body, ErrorCode::NotFound);
        assert_eq!(id.unwrap().len(), 26);
    }

    #[tokio::test]
    async fn a_plain_incoming_request_id_is_echoed_and_others_replaced() {
        let with = |id: &str| {
            Request::get("/nope")
                .header("x-request-id", id)
                .body(Body::empty())
                .unwrap()
        };
        let (_, id, _, body) = send(with("client-42.a_b")).await;
        assert_eq!(id.as_deref(), Some("client-42.a_b"));
        assert_eq!(body["requestId"], "client-42.a_b");
        for bad in ["a b", "<script>", &"x".repeat(65)] {
            let (_, id, _, _) = send(with(bad)).await;
            assert_ne!(id.as_deref(), Some(bad));
            assert_eq!(id.unwrap().len(), 26);
        }
    }

    #[tokio::test]
    async fn success_responses_carry_the_request_id() {
        let response = app()
            .oneshot(Request::get("/page?limit=5").body(Body::empty()).unwrap())
            .await
            .unwrap();
        assert_eq!(response.status(), StatusCode::OK);
        assert!(response.headers().contains_key(REQUEST_ID));
    }

    #[tokio::test]
    async fn a_failed_check_names_the_field() {
        let (status, id, _, body) = get_path("/page?limit=500").await;
        assert_envelope(status, &id, &body, ErrorCode::ValidationFailed);
        assert_eq!(
            body["details"],
            json!({"fields": [{"name": "limit", "reason": "must be between 1 and 100"}]})
        );
    }

    #[tokio::test]
    async fn extractor_rejections_become_400_without_their_text() {
        for path in ["/page?limit=abc", "/page"] {
            let (status, id, _, body) = get_path(path).await;
            assert_envelope(status, &id, &body, ErrorCode::ValidationFailed);
            assert!(body.get("details").is_none());
            assert!(!body.to_string().contains("deserialize"), "{body}");
        }
    }

    #[tokio::test]
    async fn internal_errors_and_panics_hide_their_source() {
        for path in ["/db", "/panic"] {
            let (status, id, _, body) = get_path(path).await;
            assert_envelope(status, &id, &body, ErrorCode::Internal);
            let text = body.to_string();
            assert!(
                !text.contains("password") && !text.contains("secret"),
                "{text}"
            );
        }
    }

    #[tokio::test]
    async fn slow_requests_time_out() {
        let (status, id, _, body) = get_path("/slow").await;
        assert_envelope(status, &id, &body, ErrorCode::Timeout);
    }

    #[tokio::test]
    async fn oversized_bodies_are_rejected() {
        let post = |body: &'static str| Request::post("/echo").body(Body::from(body)).unwrap();
        let (status, id, _, body) = send(post("this body is longer than sixteen bytes")).await;
        assert_envelope(status, &id, &body, ErrorCode::PayloadTooLarge);
        let response = app().oneshot(post("short")).await.unwrap();
        assert_eq!(response.status(), StatusCode::OK);
    }

    #[tokio::test]
    async fn wrong_method_keeps_the_allow_header() {
        let (status, id, allow, body) =
            send(Request::delete("/page").body(Body::empty()).unwrap()).await;
        assert_envelope(status, &id, &body, ErrorCode::MethodNotAllowed);
        assert!(allow.unwrap().contains("GET"));
    }
}
