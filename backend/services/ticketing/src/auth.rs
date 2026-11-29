//! Local access tokens. Extractor checks signatures; writes must also check the session inside their
//! transaction. No provider or personal claims cross this boundary.
use axum::{
    Json, Router,
    extract::{FromRequestParts, State},
    http::{header, request::Parts},
    routing::{get, post},
};
use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD};
use jsonwebtoken::{
    Algorithm, DecodingKey, EncodingKey, Header, Validation, decode, decode_header, encode,
    jwk::{Jwk, JwkSet},
};
use platform::{
    error::ErrorCode,
    http::ApiError,
    id::{parse_typeid, typeid},
};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use sqlx::PgPool;
use std::{
    sync::Arc,
    time::{SystemTime, UNIX_EPOCH},
};
use uuid::Uuid;

const ISSUER: &str = "yotsubastp-ticketing";
const AUDIENCE: &str = "yotsubastp-api";
pub const TEST_KEY: &str = include_str!("../tests/fixtures/session-test.pem");

#[derive(Clone)]
pub struct SessionAuth(Arc<Keys>);
struct Keys {
    signer: EncodingKey,
    verifier: DecodingKey,
    jwk: Jwk,
    dev: bool,
    refresh_key: Vec<u8>,
    tunnel_peer: Option<std::net::IpAddr>,
    firebase: Option<crate::firebase::FirebaseVerifier>,
}

impl SessionAuth {
    /// Production is the default. Dev identity and the bundled public test key are refused there.
    /// Compare key material, not file names or kid: renaming a test key cannot make it safe.
    pub fn new(
        pem: &[u8],
        dev: bool,
        production: bool,
    ) -> Result<Self, Box<dyn std::error::Error>> {
        let signer = EncodingKey::from_ec_pem(pem)?;
        let mut jwk = Jwk::from_encoding_key(&signer, Algorithm::ES256)?;
        let test = Jwk::from_encoding_key(
            &EncodingKey::from_ec_pem(TEST_KEY.as_bytes())?,
            Algorithm::ES256,
        )?;
        if production && (dev || jwk.algorithm == test.algorithm) {
            return Err("production refuses dev identity and test signing keys".into());
        }
        // kid is tied to the public key; the PEM file can survive restarts without changing tokens.
        jwk.common.key_id = Some(jwk.thumbprint(jsonwebtoken::jwk::ThumbprintHash::SHA256)?);
        let verifier = DecodingKey::from_jwk(&jwk)?;
        Ok(Self(Arc::new(Keys {
            signer,
            verifier,
            jwk,
            dev,
            refresh_key: Sha256::digest(pem).to_vec(),
            tunnel_peer: None,
            firebase: None,
        })))
    }

    pub fn from_env() -> Result<Self, Box<dyn std::error::Error>> {
        Self::from_lookup(|name| std::env::var(name).ok())
    }

    pub fn from_lookup(
        get: impl Fn(&str) -> Option<String>,
    ) -> Result<Self, Box<dyn std::error::Error>> {
        let production = match get("APP_ENV").as_deref() {
            None | Some("production") => true,
            Some("development") => false,
            _ => return Err("APP_ENV must be production or development".into()),
        };
        let dev = match get("DEV_IDENTITY_ENABLED").as_deref() {
            None | Some("false") => false,
            Some("true") => true,
            _ => return Err("DEV_IDENTITY_ENABLED must be true or false".into()),
        };
        let pem = match get("SESSION_KEY_FILE") {
            Some(path) => std::fs::read(path)?,
            None if !production => TEST_KEY.as_bytes().to_vec(),
            None => return Err("SESSION_KEY_FILE is required in production".into()),
        };
        let mut auth = Self::new(&pem, dev, production)?;
        Arc::get_mut(&mut auth.0).expect("new keys").tunnel_peer = get("TUNNEL_PEER_IP")
            .filter(|ip| !ip.is_empty())
            .map(|ip| ip.parse())
            .transpose()?;
        // Phone sign-in exists only when a Firebase project is configured; the project ID is public.
        if let Some(project) = get("FIREBASE_PROJECT_ID").filter(|p| !p.is_empty()) {
            auth = auth.with_firebase(crate::firebase::FirebaseVerifier::new(&project)?);
        }
        Ok(auth)
    }

    pub fn sign(&self, claims: &Claims) -> Result<String, ApiError> {
        let mut header = Header::new(Algorithm::ES256);
        header.kid.clone_from(&self.0.jwk.common.key_id);
        encode(&header, claims, &self.0.signer).map_err(ApiError::internal)
    }

    pub fn verify(&self, token: &str) -> Result<Claims, ApiError> {
        let bad = || ApiError::new(ErrorCode::Unauthenticated);
        let header = decode_header(token).map_err(|_| bad())?;
        if header.alg != Algorithm::ES256
            || header.kid != self.0.jwk.common.key_id
            || header.typ.as_deref() != Some("JWT")
        {
            return Err(bad());
        }
        let mut validation = Validation::new(Algorithm::ES256);
        validation.leeway = 0;
        validation.set_required_spec_claims(&["exp", "sub", "iss", "aud", "iat"]);
        validation.set_issuer(&[ISSUER]);
        validation.set_audience(&[AUDIENCE]);
        let c = decode::<Claims>(token, &self.0.verifier, &validation)
            .map_err(|_| bad())?
            .claims;
        if c.exp <= now()
            || c.iat > now()
            || c.exp <= c.iat
            || c.exp - c.iat > 900
            || parse_typeid("acc", &c.sub).is_none()
            || parse_typeid("ses", &c.sid).is_none()
        {
            return Err(bad());
        }
        Ok(c)
    }
}

#[derive(Clone, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Claims {
    pub sub: String,
    pub sid: String,
    pub ver: bool,
    pub iss: String,
    pub aud: String,
    pub iat: u64,
    pub exp: u64,
}
impl Claims {
    pub fn new(account: Uuid, session: Uuid, verified: bool) -> Self {
        let iat = now();
        Self {
            sub: typeid("acc", account.as_u128()),
            sid: typeid("ses", session.as_u128()),
            ver: verified,
            iss: ISSUER.into(),
            aud: AUDIENCE.into(),
            iat,
            exp: iat + 900,
        }
    }
}
fn now() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .expect("clock after epoch")
        .as_secs()
}

/// Typed authentication for future handlers. It deliberately does not claim DB session liveness.
pub struct AccessSession(pub Claims);
impl<S: Send + Sync> FromRequestParts<S> for AccessSession {
    type Rejection = ApiError;
    async fn from_request_parts(parts: &mut Parts, _: &S) -> Result<Self, ApiError> {
        let bad = || ApiError::new(ErrorCode::Unauthenticated);
        let auth = parts.extensions.get::<SessionAuth>().ok_or_else(bad)?;
        let token = parts
            .headers
            .get(header::AUTHORIZATION)
            .and_then(|h| h.to_str().ok())
            .and_then(|h| {
                h.get(..7)
                    .filter(|p| p.eq_ignore_ascii_case("Bearer "))
                    .map(|_| &h[7..])
            })
            .ok_or_else(bad)?;
        auth.verify(token).map(Self)
    }
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct DevIdentity {
    subject: String,
}
#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct Tokens {
    pub(super) access_token: String,
    pub(super) refresh_token: String,
    pub(super) token_type: &'static str,
    pub(super) expires_in: u64,
}

async fn issue(
    State((pool, auth)): State<(PgPool, SessionAuth)>,
    Json(input): Json<DevIdentity>,
) -> Result<impl axum::response::IntoResponse, ApiError> {
    if input.subject.is_empty()
        || input.subject.len() > 64
        || !input
            .subject
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_'))
    {
        return Err(ApiError::invalid_field(
            "subject",
            "use 1–64 ASCII letters, digits, - or _ (synthetic only)",
        ));
    }
    super::session::limit(&pool, &format!("dev:{}", input.subject), 30).await?;
    let mut random = [0u8; 32];
    getrandom::fill(&mut random).map_err(|_| ApiError::internal("session entropy unavailable"))?;
    let refresh_token = URL_SAFE_NO_PAD.encode(random);
    let hash = Sha256::digest(refresh_token.as_bytes()).to_vec();
    let mut tx = pool.begin().await?;
    // A single upsert serializes concurrent sign-ins of the same synthetic identity. A losing
    // provisional account is deleted before commit, so there are no orphan accounts.
    let proposed = Uuid::now_v7();
    sqlx::query("INSERT INTO account (id, phone_verified) VALUES ($1, true)")
        .bind(proposed)
        .execute(&mut *tx)
        .await?;
    let account: Uuid = sqlx::query_scalar("INSERT INTO account_identity (issuer, subject, kind, account_id) VALUES ('dev', $1, 'dev', $2) ON CONFLICT (issuer, subject) DO UPDATE SET subject = EXCLUDED.subject RETURNING account_id")
        .bind(&input.subject).bind(proposed).fetch_one(&mut *tx).await?;
    if account != proposed {
        sqlx::query("DELETE FROM account WHERE id = $1")
            .bind(proposed)
            .execute(&mut *tx)
            .await?;
    }
    let verified: bool = sqlx::query_scalar(
        "SELECT phone_verified FROM account WHERE id = $1 AND status = 'ACTIVE' FOR UPDATE",
    )
    .bind(account)
    .fetch_optional(&mut *tx)
    .await?
    .ok_or_else(|| ApiError::new(ErrorCode::Unauthenticated))?;
    let session = Uuid::now_v7();
    sqlx::query("INSERT INTO session (id, account_id, refresh_hash, device_label) VALUES ($1, $2, $3, 'synthetic')")
        .bind(session).bind(account).bind(hash).execute(&mut *tx).await?;
    let access_token = auth.sign(&Claims::new(account, session, verified))?;
    tx.commit().await?;
    Ok((
        axum::http::StatusCode::CREATED,
        [(header::CACHE_CONTROL, "no-store")],
        Json(Tokens {
            access_token,
            refresh_token,
            token_type: "Bearer",
            expires_in: 900,
        }),
    ))
}

pub fn routes(pool: PgPool, auth: SessionAuth) -> Router {
    let keys = JwkSet {
        keys: vec![auth.0.jwk.clone()],
    };
    let mut router = super::session::routes(pool.clone(), auth.clone())
        .merge(super::reservations::routes(pool.clone(), auth.clone()))
        .merge(super::admin::routes(pool.clone(), auth.clone()))
        .route(
            "/.well-known/jwks.json",
            get(move || async move { Json(keys) }),
        );
    if auth.0.dev {
        router = router.merge(
            Router::new()
                .route("/dev/session", post(issue))
                .route_layer(axum::middleware::from_fn_with_state(
                    (pool.clone(), auth.clone()),
                    super::session::ip_limit,
                )),
        );
    }
    router
        .with_state((pool, auth.clone()))
        .layer(axum::Extension(auth))
}

// Only session code receives the secret; it never appears in JWKS or claims.
impl SessionAuth {
    pub(super) fn successor(&self, token: &str) -> String {
        use hmac::{Hmac, KeyInit, Mac};
        let mut mac = Hmac::<Sha256>::new_from_slice(&self.0.refresh_key).expect("HMAC key");
        mac.update(b"session-refresh-v1:");
        mac.update(token.as_bytes());
        URL_SAFE_NO_PAD.encode(mac.finalize().into_bytes())
    }
    pub(super) fn tunnel_peer(&self) -> Option<std::net::IpAddr> {
        self.0.tunnel_peer
    }
    pub(super) fn firebase(&self) -> Option<&crate::firebase::FirebaseVerifier> {
        self.0.firebase.as_ref()
    }
    /// Enables `POST /api/v1/auth/session`. Call before the auth is shared.
    pub fn with_firebase(mut self, verifier: crate::firebase::FirebaseVerifier) -> Self {
        Arc::get_mut(&mut self.0)
            .expect("configure before sharing")
            .firebase = Some(verifier);
        self
    }
}
