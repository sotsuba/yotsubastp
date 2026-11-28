//! Error envelope `{code, message, requestId, details}` shared by every non-2xx response
//! (`contracts/openapi.yaml#/components/schemas/Error`). Messages are fixed per code and never
//! carry internals; the request id links a response to its log lines (threat model B3, B9).

use serde::Serialize;
use serde_json::{Map, Value};

/// Stable machine-readable codes. Clients branch on these, never on `message`.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum ErrorCode {
    ValidationFailed,
    NotFound,
    RateLimited,
    Internal,
}

impl ErrorCode {
    pub fn http_status(self) -> u16 {
        match self {
            Self::ValidationFailed => 400,
            Self::NotFound => 404,
            Self::RateLimited => 429,
            Self::Internal => 500,
        }
    }

    pub fn message(self) -> &'static str {
        match self {
            Self::ValidationFailed => "Invalid request parameters.",
            Self::NotFound => "Resource not found.",
            Self::RateLimited => "Too many requests.",
            Self::Internal => "Internal error.",
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ErrorBody {
    pub code: ErrorCode,
    pub message: &'static str,
    pub request_id: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub details: Option<Map<String, Value>>,
}

impl ErrorBody {
    pub fn new(code: ErrorCode, request_id: impl Into<String>) -> Self {
        Self {
            code,
            message: code.message(),
            request_id: request_id.into(),
            details: None,
        }
    }

    pub fn with_details(mut self, details: Map<String, Value>) -> Self {
        self.details = Some(details);
        self
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn serializes_like_the_contract() {
        let body = ErrorBody::new(ErrorCode::NotFound, "01jdx9q5m0f7c2k8r3t6v4w1yz");
        assert_eq!(
            serde_json::to_value(&body).unwrap(),
            json!({
                "code": "NOT_FOUND",
                "message": "Resource not found.",
                "requestId": "01jdx9q5m0f7c2k8r3t6v4w1yz"
            })
        );
    }

    #[test]
    fn includes_details_when_set() {
        let details = json!({"fields": [{"name": "limit", "reason": "must be between 1 and 100"}]});
        let body = ErrorBody::new(ErrorCode::ValidationFailed, "r1")
            .with_details(details.as_object().unwrap().clone());
        let value = serde_json::to_value(&body).unwrap();
        assert_eq!(value["code"], "VALIDATION_FAILED");
        assert_eq!(value["details"], details);
    }

    #[test]
    fn statuses() {
        assert_eq!(ErrorCode::ValidationFailed.http_status(), 400);
        assert_eq!(ErrorCode::NotFound.http_status(), 404);
        assert_eq!(ErrorCode::RateLimited.http_status(), 429);
        assert_eq!(ErrorCode::Internal.http_status(), 500);
    }
}
