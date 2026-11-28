//! Path parameters shared by several handlers, each checked so a bad value gets a field-specific 400.

use platform::http::ApiError;
use ticketing_catalog::events::EVENT_PREFIX;
use uuid::Uuid;

/// A versioned resource never changes once published (a change is a new version), so its URL is immutable.
pub const CACHE_IMMUTABLE: &str = "public, max-age=31536000, immutable";

/// A canonical version number: decimal digits without sign or leading zero, 1..=i32::MAX. Spellings such
/// as `01` or `+1` are refused rather than served, so one resource has exactly one immutable URL.
pub fn version(field: &str, raw: &str) -> Result<i32, ApiError> {
    Some(raw)
        .filter(|r| !r.starts_with('0') && r.bytes().all(|b| b.is_ascii_digit()))
        .and_then(|r| r.parse().ok())
        .ok_or_else(|| {
            ApiError::invalid_field(field, "must be an integer from 1, without leading zeros")
        })
}

/// An `evt_` TypeID (field `eventId`).
pub fn event_id(raw: &str) -> Result<Uuid, ApiError> {
    platform::id::parse_typeid(EVENT_PREFIX, raw)
        .map(Uuid::from_u128)
        .ok_or_else(|| {
            ApiError::invalid_field(
                "eventId",
                "must be an event id (evt_ + 26 base32 characters)",
            )
        })
}

#[cfg(test)]
mod tests {
    use super::version;

    #[test]
    fn versions_are_canonical() {
        assert_eq!(version("v", "1").ok(), Some(1));
        assert_eq!(version("v", "2147483647").ok(), Some(i32::MAX));
        for bad in ["", "0", "01", "+1", "-1", "1.0", " 1", "2147483648", "x"] {
            assert!(version("v", bad).is_err(), "{bad:?}");
        }
    }
}
