//! Identifier text forms (docs/API.md): 128-bit ids as 26 lowercase Crockford base32 characters, the
//! TypeID form (`evt_` ids), natural ids (venue, section) and the generated request id.

const ALPHABET: &[u8; 32] = b"0123456789abcdefghjkmnpqrstvwxyz";

/// Encodes `n` as 26 lowercase Crockford base32 characters, most significant bits first (the first
/// character carries the top 3 bits, so it is `0`–`7`), as in the TypeID spec. Order-preserving.
pub fn base32(n: u128) -> String {
    (0..26)
        .map(|i| ALPHABET[((n >> (125 - 5 * i)) & 0x1f) as usize] as char)
        .collect()
}

/// Inverse of [`base32`]: exactly 26 characters of the lowercase alphabet, the first `0`–`7`.
pub fn parse_base32(text: &str) -> Option<u128> {
    let bytes = text.as_bytes();
    if bytes.len() != 26 || bytes[0] > b'7' {
        return None;
    }
    bytes.iter().try_fold(0u128, |n, &b| {
        let digit = ALPHABET.iter().position(|&a| a == b)?;
        Some((n << 5) | digit as u128)
    })
}

/// TypeID text form, e.g. `typeid("evt", n)` = `evt_01h2xcejqtf2nbrexx3vqjhp41`.
pub fn typeid(prefix: &str, n: u128) -> String {
    format!("{prefix}_{}", base32(n))
}

/// Parses a TypeID with the given prefix; anything else (other prefix, case, length) is `None`.
pub fn parse_typeid(prefix: &str, text: &str) -> Option<u128> {
    let suffix = text.strip_prefix(prefix)?.strip_prefix('_')?;
    parse_base32(suffix)
}

/// A natural id (venue, section; docs/API.md): ASCII letters and digits in groups joined by single `-`, at
/// most 40 characters. Same rule as the `natural_id` domain in the schema and `NaturalId` in the contract.
pub fn is_natural_id(text: &str) -> bool {
    text.len() <= 40
        && text
            .split('-')
            .all(|group| !group.is_empty() && group.bytes().all(|b| b.is_ascii_alphanumeric()))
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
    fn parses_what_it_encodes_and_nothing_else() {
        for n in [0, 1, u128::MAX, 0x0188bac74afa78aabc3bbd1eef28d881] {
            assert_eq!(parse_base32(&base32(n)), Some(n));
            assert_eq!(parse_typeid("evt", &typeid("evt", n)), Some(n));
        }
        let good = "01h2xcejqtf2nbrexx3vqjhp41";
        for bad in [
            "",
            "01h2xcejqtf2nbrexx3vqjhp4",
            "81h2xcejqtf2nbrexx3vqjhp41",
            "01H2XCEJQTF2NBREXX3VQJHP41",
            "01h2xcejqtf2nbrexx3vqjhp4u",
        ] {
            assert_eq!(parse_base32(bad), None, "{bad}");
        }
        assert_eq!(parse_typeid("evt", &format!("ord_{good}")), None);
        assert_eq!(parse_typeid("evt", &format!("evt{good}")), None);
        assert_eq!(parse_typeid("evt", good), None);
    }

    #[test]
    fn request_ids_are_26_chars_and_distinct() {
        let (a, b) = (new_request_id(), new_request_id());
        assert_eq!(a.len(), 26);
        assert_ne!(a, b);
    }

    #[test]
    fn natural_ids_follow_the_contract_pattern() {
        for good in ["sky-arena", "FL-A", "stadium-40k", "a", &"x".repeat(40)] {
            assert!(is_natural_id(good), "{good}");
        }
        let long = "x".repeat(41);
        for bad in [
            "",
            "-a",
            "a-",
            "a--b",
            "sky_arena",
            "sky arena",
            "sân",
            "a/b",
            &long,
        ] {
            assert!(!is_natural_id(bad), "{bad}");
        }
    }
}
