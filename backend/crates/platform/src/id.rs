//! Identifier text forms (docs/API.md): 128-bit ids as 26 lowercase Crockford base32 characters, the
//! TypeID suffix form (`evt_` ids in T3.2.2) and the generated request id.

const ALPHABET: &[u8; 32] = b"0123456789abcdefghjkmnpqrstvwxyz";

/// Encodes `n` as 26 lowercase Crockford base32 characters, most significant bits first (the first
/// character carries the top 3 bits, so it is `0`–`7`), as in the TypeID spec. Order-preserving.
pub fn base32(n: u128) -> String {
    (0..26)
        .map(|i| ALPHABET[((n >> (125 - 5 * i)) & 0x1f) as usize] as char)
        .collect()
}

/// A new request id: a UUIDv7 (time-ordered, random) in base32, e.g. `01jdx9q5m0f7c2k8r3t6v4w1yz`.
pub fn new_request_id() -> String {
    base32(uuid::Uuid::now_v7().as_u128())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn encodes_the_extremes() {
        assert_eq!(base32(0), "00000000000000000000000000");
        assert_eq!(base32(u128::MAX), "7zzzzzzzzzzzzzzzzzzzzzzzzz");
    }

    #[test]
    fn matches_the_typeid_spec_example() {
        // TypeID spec test vector: UUID 0188bac7-4afa-78aa-bc3b-bd1eef28d881.
        let n = u128::from_str_radix("0188bac74afa78aabc3bbd1eef28d881", 16).unwrap();
        assert_eq!(base32(n), "01h2xcejqtf2nbrexx3vqjhp41");
    }

    #[test]
    fn request_ids_are_26_chars_and_distinct() {
        let (a, b) = (new_request_id(), new_request_id());
        assert_eq!(a.len(), 26);
        assert_ne!(a, b);
    }
}
