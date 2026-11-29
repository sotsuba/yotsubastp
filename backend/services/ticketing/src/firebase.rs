//! Firebase proves phone ownership; local accounts/sessions are a separate transaction.
//! Never log provider tokens/claims. This verifier neither sends SMS nor mutates accounts.
use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD};
use jsonwebtoken::{
    Algorithm, DecodingKey, Validation, decode, decode_header,
    jwk::{AlgorithmParameters, JwkSet, KeyAlgorithm, PublicKeyUse},
};
use reqwest::{Client, header};
use serde::Deserialize;
use std::{
    collections::HashMap,
    sync::Arc,
    time::{Duration, Instant, SystemTime, UNIX_EPOCH},
};
use tokio::sync::Mutex;

const GOOGLE_KEYS: &str =
    "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";
const COOLDOWN: Duration = Duration::from_secs(30);
const MAX_BYTES: usize = 64 * 1024;

#[derive(Debug, PartialEq, Eq, thiserror::Error)]
pub enum VerifyError {
    #[error("invalid Firebase identity token")]
    InvalidToken,
    #[error("Firebase verification keys unavailable")]
    Unavailable,
    #[error("invalid Firebase verifier configuration")]
    Configuration,
}

/// Deliberately no Debug/Serialize: phone and provider subject must not enter logs/responses.
pub struct PhoneIdentity {
    pub issuer: String,
    pub subject: String,
    pub phone: String,
    pub authenticated_at: u64,
}
#[derive(Deserialize)]
struct ProviderClaims {
    iss: String,
    aud: String,
    sub: String,
    iat: u64,
    exp: u64,
    auth_time: u64,
    phone_number: String,
    firebase: ProviderInfo,
}
#[derive(Deserialize)]
struct ProviderInfo {
    sign_in_provider: String,
    identities: HashMap<String, Vec<String>>,
    tenant: Option<String>,
}
struct Cache {
    keys: HashMap<String, DecodingKey>,
    expires: Instant,
    next_fetch: Instant,
}
#[derive(Clone)]
pub struct FirebaseVerifier {
    project: String,
    client: Client,
    endpoint: String,
    cache: Arc<Mutex<Cache>>,
}
impl FirebaseVerifier {
    /// Project is deployment configuration, never supplied by the token or caller.
    /// There is intentionally no production override for the public-key URL.
    pub fn new(project: &str) -> Result<Self, VerifyError> {
        if !(6..=30).contains(&project.len())
            || !project.as_bytes()[0].is_ascii_lowercase()
            || !project
                .bytes()
                .all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || c == b'-')
            || project.ends_with('-')
        {
            return Err(VerifyError::Configuration);
        }
        let client = Client::builder()
            .https_only(true)
            .redirect(reqwest::redirect::Policy::none())
            .connect_timeout(Duration::from_secs(2))
            .timeout(Duration::from_secs(3))
            .build()
            .map_err(|_| VerifyError::Configuration)?;
        Ok(Self {
            project: project.into(),
            client,
            endpoint: GOOGLE_KEYS.into(),
            cache: Arc::new(Mutex::new(Cache {
                keys: HashMap::new(),
                expires: Instant::now(),
                next_fetch: Instant::now(),
            })),
        })
    }

    pub async fn verify(&self, token: &str) -> Result<PhoneIdentity, VerifyError> {
        let bad = || VerifyError::InvalidToken;
        if token.len() > 16 * 1024 {
            return Err(bad());
        }
        let header = decode_header(token).map_err(|_| bad())?;
        let kid = header
            .kid
            .filter(|k| !k.is_empty() && k.len() <= 128 && k.is_ascii())
            .ok_or_else(bad)?;
        if header.alg != Algorithm::RS256
            || header.crit.is_some()
            || header.jku.is_some()
            || header.jwk.is_some()
            || header.x5u.is_some()
            || header.typ.as_deref().is_some_and(|typ| typ != "JWT")
        {
            return Err(bad());
        }
        let key = self.key(&kid).await?;
        let mut rules = Validation::new(Algorithm::RS256);
        rules.leeway = 0;
        rules.validate_nbf = true;
        rules.set_required_spec_claims(&["exp", "iat", "iss", "aud", "sub"]);
        rules.set_issuer(&[format!("https://securetoken.google.com/{}", self.project)]);
        rules.set_audience(&[&self.project]);
        let c = decode::<ProviderClaims>(token, &key, &rules)
            .map_err(|_| bad())?
            .claims;
        let now = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map_err(|_| VerifyError::Unavailable)?
            .as_secs();
        if c.aud != self.project
            || c.sub.is_empty()
            || c.sub.chars().count() > 128
            || c.sub.chars().any(char::is_control)
            || c.exp <= now
            || c.iat > now
            || c.exp <= c.iat
            || c.auth_time > c.iat
            || c.auth_time == 0
            || c.firebase.sign_in_provider != "phone"
            || c.firebase.tenant.is_some()
            || !e164(&c.phone_number)
            || !c
                .firebase
                .identities
                .get("phone")
                .is_some_and(|phones| phones.contains(&c.phone_number))
        {
            return Err(bad());
        }
        Ok(PhoneIdentity {
            issuer: c.iss,
            subject: c.sub,
            phone: c.phone_number,
            authenticated_at: c.auth_time,
        })
    }

    async fn key(&self, kid: &str) -> Result<DecodingKey, VerifyError> {
        // Hold the mutex through refresh: concurrent sign-ins share one bounded HTTP fetch.
        // A new/unknown kid cannot force a fetch per request. Never use expired keys on failure.
        let mut cache = self.cache.lock().await;
        let now = Instant::now();
        if cache.expires > now
            && let Some(key) = cache.keys.get(kid)
        {
            return Ok(key.clone());
        }
        if cache.next_fetch > now {
            return Err(VerifyError::Unavailable);
        }
        cache.next_fetch = now + COOLDOWN;
        let (keys, expires) = self.fetch().await?;
        cache.keys = keys;
        cache.expires = expires;
        cache
            .keys
            .get(kid)
            .cloned()
            .ok_or(VerifyError::InvalidToken)
    }

    async fn fetch(&self) -> Result<(HashMap<String, DecodingKey>, Instant), VerifyError> {
        let fail = || VerifyError::Unavailable;
        let fetched_at = Instant::now();
        let mut response = self
            .client
            .get(&self.endpoint)
            .send()
            .await
            .map_err(|_| fail())?;
        if !response.status().is_success()
            || response
                .content_length()
                .is_some_and(|n| n > MAX_BYTES as u64)
        {
            return Err(fail());
        }
        let ttl = cache_ttl(response.headers()).ok_or_else(fail)?;
        let mut body = Vec::new();
        while let Some(chunk) = response.chunk().await.map_err(|_| fail())? {
            if body.len() + chunk.len() > MAX_BYTES {
                return Err(fail());
            }
            body.extend_from_slice(&chunk);
        }
        let set: JwkSet = serde_json::from_slice(&body).map_err(|_| fail())?;
        if set.keys.is_empty() || set.keys.len() > 16 {
            return Err(fail());
        }
        let mut keys = HashMap::new();
        for jwk in set.keys {
            let kid = jwk
                .common
                .key_id
                .as_ref()
                .filter(|k| !k.is_empty() && k.len() <= 128)
                .ok_or_else(fail)?;
            if jwk.common.key_algorithm != Some(KeyAlgorithm::RS256)
                || jwk.common.public_key_use != Some(PublicKeyUse::Signature)
            {
                return Err(fail());
            }
            let AlgorithmParameters::RSA(rsa) = &jwk.algorithm else {
                return Err(fail());
            };
            let modulus = URL_SAFE_NO_PAD.decode(&rsa.n).map_err(|_| fail())?;
            if !(256..=1024).contains(&modulus.len()) || modulus[0] < 128 {
                return Err(fail());
            }
            let key = DecodingKey::from_jwk(&jwk).map_err(|_| fail())?;
            if keys.insert(kid.clone(), key).is_some() {
                return Err(fail());
            }
        }
        let expires = fetched_at + ttl;
        if expires <= Instant::now() {
            return Err(fail());
        }
        Ok((keys, expires))
    }
}
fn e164(phone: &str) -> bool {
    let Some(digits) = phone.strip_prefix('+') else {
        return false;
    };
    (2..=15).contains(&digits.len())
        && digits.as_bytes()[0] != b'0'
        && digits.bytes().all(|b| b.is_ascii_digit())
}
fn cache_ttl(headers: &header::HeaderMap) -> Option<Duration> {
    let policy = headers.get(header::CACHE_CONTROL)?.to_str().ok()?;
    let mut ttl = None;
    for part in policy.split(',').map(str::trim) {
        if part.eq_ignore_ascii_case("no-store") || part.eq_ignore_ascii_case("no-cache") {
            return None;
        }
        if let Some((name, value)) = part.split_once('=')
            && name.eq_ignore_ascii_case("max-age")
        {
            ttl = Some(value.trim_matches('"').parse::<u64>().ok()?);
        }
    }
    let age = headers
        .get(header::AGE)
        .map(|h| h.to_str().ok()?.parse::<u64>().ok())
        .unwrap_or(Some(0))?;
    let seconds = ttl?.saturating_sub(age).min(86400);
    (seconds > 0).then(|| Duration::from_secs(seconds))
}

#[cfg(test)]
#[path = "firebase_tests.rs"]
pub(crate) mod tests;
