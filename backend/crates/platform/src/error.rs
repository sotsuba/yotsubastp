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
    Unauthenticated,
    NotFound,
    PhoneVerificationRequired,
    AdmissionRequired,
    /// Phone sign-in outside the pilot allowlist (closed by default).
    AccountNotAllowed,
    /// Account is not ACTIVE (deletion pending).
    AccountInactive,
    /// The verified phone already belongs to another account; never auto-linked.
    IdentityConflict,
    /// Deletion refused: SOLD seats for events that have not ended (`details.blockedUntil`).
    DeletionBlocked,
    /// A sensitive action needs a recent sign-in on this session.
    RecentSignInRequired,
    /// Authenticated, but the account lacks the role this resource requires.
    Forbidden,
    /// `If-Match` names a version that is no longer current (re-read, then retry).
    PreconditionFailed,
    /// A versioned write arrived without `If-Match`.
    PreconditionRequired,
    SaleNotOpen,
    SeatUnavailable,
    Limit,
    QuotaBusy,
    IdempotencyConflict,
    RequestInProgress,
    ReservationState,
    ReservationExpired,
    MethodNotAllowed,
    PayloadTooLarge,
    RateLimited,
    Internal,
    /// A dependency (database or identity provider keys) is temporarily unavailable.
    Unavailable,
    /// The request did not finish within the server's time limit.
    Timeout,
}

impl ErrorCode {
    pub fn http_status(self) -> u16 {
        match self {
            Self::ValidationFailed => 400,
            Self::Unauthenticated => 401,
            Self::NotFound => 404,
            Self::PreconditionFailed => 412,
            Self::PreconditionRequired => 428,
            Self::PhoneVerificationRequired
            | Self::AdmissionRequired
            | Self::AccountNotAllowed
            | Self::AccountInactive
            | Self::RecentSignInRequired
            | Self::Forbidden => 403,
            Self::SaleNotOpen
            | Self::SeatUnavailable
            | Self::Limit
            | Self::QuotaBusy
            | Self::IdempotencyConflict
            | Self::RequestInProgress => 409,
            Self::ReservationState | Self::IdentityConflict | Self::DeletionBlocked => 409,
            Self::ReservationExpired => 410,
            Self::MethodNotAllowed => 405,
            Self::PayloadTooLarge => 413,
            Self::RateLimited => 429,
            Self::Internal => 500,
            Self::Unavailable | Self::Timeout => 503,
        }
    }

    pub fn message(self) -> &'static str {
        match self {
            Self::ValidationFailed => "Invalid request parameters.",
            Self::Unauthenticated => "Authentication required.",
            Self::NotFound => "Resource not found.",
            Self::PhoneVerificationRequired => "Phone verification required.",
            Self::AdmissionRequired => "Live admission required.",
            Self::AccountNotAllowed => "This phone number is not enabled yet.",
            Self::AccountInactive => "Account is not active.",
            Self::IdentityConflict => "This phone number belongs to another account.",
            Self::RecentSignInRequired => "Sign in again to confirm this action.",
            Self::DeletionBlocked => "Account has tickets for upcoming events.",
            Self::Forbidden => "Not allowed for this account.",
            Self::PreconditionFailed => "The resource changed. Reload it and retry.",
            Self::PreconditionRequired => "Send If-Match with the version you read.",
            Self::SaleNotOpen => "Sale is not open.",
            Self::SeatUnavailable => "Seat unavailable.",
            Self::Limit => "Purchase limit reached.",
            Self::QuotaBusy => "Account quota is busy. Retry this action.",
            Self::IdempotencyConflict => "Key already used for a different action.",
            Self::RequestInProgress => "Retry this action with the same key.",
            Self::ReservationState => "Reservation state does not allow this action.",
            Self::ReservationExpired => "Reservation expired.",
            Self::MethodNotAllowed => "Method not allowed.",
            Self::PayloadTooLarge => "Request body too large.",
            Self::RateLimited => "Too many requests.",
            Self::Internal => "Internal error.",
            Self::Unavailable => "Service temporarily unavailable. Retry shortly.",
            Self::Timeout => "Request timed out.",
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
        assert_eq!(ErrorCode::Forbidden.http_status(), 403);
        assert_eq!(ErrorCode::MethodNotAllowed.http_status(), 405);
        assert_eq!(ErrorCode::PayloadTooLarge.http_status(), 413);
        assert_eq!(ErrorCode::RateLimited.http_status(), 429);
        assert_eq!(ErrorCode::Internal.http_status(), 500);
        assert_eq!(ErrorCode::Timeout.http_status(), 503);
        assert_eq!(ErrorCode::Unavailable.http_status(), 503);
        assert_eq!(ErrorCode::AccountNotAllowed.http_status(), 403);
        assert_eq!(ErrorCode::IdentityConflict.http_status(), 409);
    }
}
