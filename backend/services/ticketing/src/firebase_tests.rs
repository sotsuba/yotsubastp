use super::*;
use axum::{Router, body::Body, response::Response, routing::get};
use jsonwebtoken::{EncodingKey, Header, encode, jwk::Jwk};
use serde_json::{Value, json};
use std::sync::{
    Mutex as StdMutex,
    atomic::{AtomicUsize, Ordering},
};

pub(crate) const PROJECT: &str = "fixture-project";
pub(crate) const A: &[u8] = include_bytes!("../tests/fixtures/firebase-test.pem");
pub(crate) const B: &[u8] = include_bytes!("../tests/fixtures/firebase-other-test.pem");
pub(crate) fn keys(pem: &[u8], kid: &str) -> Value {
    let mut key =
        Jwk::from_encoding_key(&EncodingKey::from_rsa_pem(pem).unwrap(), Algorithm::RS256).unwrap();
    key.common.key_id = Some(kid.into());
    key.common.public_key_use = Some(PublicKeyUse::Signature);
    json!({"keys":[key]})
}
pub(crate) fn claims() -> Value {
    let now = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap()
        .as_secs();
    json!({"iss":format!("https://securetoken.google.com/{PROJECT}"),"aud":PROJECT,
        "sub":"synthetic-provider-subject","iat":now,"exp":now+3600,"auth_time":now-60,
        "phone_number":"+16505550123","firebase":{"sign_in_provider":"phone","identities":{"phone":["+16505550123"]}},
        "email":"synthetic@example.invalid","name":"ignored synthetic claim"})
}
pub(crate) fn token(c: &Value, pem: &[u8], kid: &str) -> String {
    let mut header = Header::new(Algorithm::RS256);
    header.kid = Some(kid.into());
    encode(&header, c, &EncodingKey::from_rsa_pem(pem).unwrap()).unwrap()
}
pub(crate) struct Fixture {
    pub(crate) verifier: FirebaseVerifier,
    hits: Arc<AtomicUsize>,
    reply: Arc<StdMutex<(u16, String, Vec<u8>)>>,
    server: tokio::task::JoinHandle<()>,
}
impl Drop for Fixture {
    fn drop(&mut self) {
        self.server.abort();
    }
}
impl Fixture {
    pub(crate) async fn new() -> Self {
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let url = format!("http://{}/keys", listener.local_addr().unwrap());
        let hits = Arc::new(AtomicUsize::new(0));
        let reply = Arc::new(StdMutex::new((
            200,
            "public, max-age=3600".to_owned(),
            keys(A, "a").to_string().into_bytes(),
        )));
        let (h, r) = (hits.clone(), reply.clone());
        let app = Router::new().route(
            "/keys",
            get(move || {
                let (h, r) = (h.clone(), r.clone());
                async move {
                    h.fetch_add(1, Ordering::SeqCst);
                    let (status, policy, body) = r.lock().unwrap().clone();
                    Response::builder()
                        .status(status)
                        .header("cache-control", policy)
                        .body(Body::from(body))
                        .unwrap()
                }
            }),
        );
        let server = tokio::spawn(async move {
            axum::serve(listener, app).await.unwrap();
        });
        let mut verifier = FirebaseVerifier::new(PROJECT).unwrap();
        // Private test-only override; the production constructor always pins HTTPS Google keys.
        verifier.endpoint = url;
        verifier.client = Client::builder()
            .timeout(Duration::from_secs(2))
            .redirect(reqwest::redirect::Policy::none())
            .build()
            .unwrap();
        Self {
            verifier,
            hits,
            reply,
            server,
        }
    }
    pub(crate) fn respond(&self, status: u16, policy: &str, body: Vec<u8>) {
        *self.reply.lock().unwrap() = (status, policy.into(), body);
    }
    pub(crate) async fn expire(&self) {
        let mut cache = self.verifier.cache.lock().await;
        cache.expires = Instant::now();
        cache.next_fetch = Instant::now();
    }
}

#[tokio::test]
async fn verifies_phone_claims_and_parallel_requests_share_one_fetch() {
    let f = Fixture::new().await;
    let c = claims();
    let authenticated_at = c["auth_time"].as_u64().unwrap();
    let signed = token(&c, A, "a");
    let mut tasks = Vec::new();
    for _ in 0..8 {
        let (v, t) = (f.verifier.clone(), signed.clone());
        tasks.push(tokio::spawn(async move { v.verify(&t).await }));
    }
    for task in tasks {
        let identity = task.await.unwrap().unwrap();
        assert_eq!(
            identity.issuer,
            format!("https://securetoken.google.com/{PROJECT}")
        );
        assert_eq!(identity.subject, "synthetic-provider-subject");
        assert_eq!(identity.phone, "+16505550123");
        assert_eq!(identity.authenticated_at, authenticated_at);
    }
    assert_eq!(f.hits.load(Ordering::SeqCst), 1);
}

#[tokio::test]
async fn rejects_forged_and_wrong_project_or_phone_claims() {
    let f = Fixture::new().await;
    let original = claims();
    assert!(f.verifier.verify(&token(&original, A, "a")).await.is_ok());
    assert!(matches!(
        f.verifier.verify(&token(&original, B, "a")).await,
        Err(VerifyError::InvalidToken)
    ));
    for (field, value) in [
        ("iss", json!("https://attacker.invalid")),
        ("aud", json!("another-project")),
        ("aud", json!([PROJECT, "another-project"])),
        ("sub", json!("")),
        ("sub", json!("a".repeat(129))),
        ("sub", json!("control\nsubject")),
        ("exp", json!(1)),
        ("iat", json!(u64::MAX)),
        ("exp", original["iat"].clone()),
        ("auth_time", json!(u64::MAX)),
        ("auth_time", json!(0)),
        ("nbf", json!(u64::MAX)),
        ("phone_number", json!("16505550123")),
        ("phone_number", json!("+0123")),
        ("phone_number", json!("+1234567890123456")),
        ("phone_number", json!("+１２３")),
        ("phone_number", json!("+12 34")),
        (
            "firebase",
            json!({"sign_in_provider":"google.com","identities":{"phone":["+16505550123"]}}),
        ),
        (
            "firebase",
            json!({"sign_in_provider":"custom","identities":{"phone":["+16505550123"]}}),
        ),
        (
            "firebase",
            json!({"sign_in_provider":"phone","identities":{"phone":["+16505550124"]}}),
        ),
        (
            "firebase",
            json!({"sign_in_provider":"phone","identities":{}}),
        ),
        (
            "firebase",
            json!({"sign_in_provider":"phone","identities":{"phone":["+16505550123"]},"tenant":"unexpected"}),
        ),
    ] {
        let mut c = original.clone();
        c[field] = value;
        assert!(
            matches!(
                f.verifier.verify(&token(&c, A, "a")).await,
                Err(VerifyError::InvalidToken)
            ),
            "accepted invalid {field}"
        );
    }
    for missing in [
        "iss",
        "aud",
        "sub",
        "exp",
        "iat",
        "auth_time",
        "phone_number",
        "firebase",
    ] {
        let mut c = original.clone();
        c.as_object_mut().unwrap().remove(missing);
        assert!(
            matches!(
                f.verifier.verify(&token(&c, A, "a")).await,
                Err(VerifyError::InvalidToken)
            ),
            "accepted missing {missing}"
        );
    }
}

#[tokio::test]
async fn header_rejections_do_not_fetch_untrusted_keys() {
    let f = Fixture::new().await;
    for change in ["jku", "jwk", "x5u", "crit", "typ", "kid"] {
        let mut header = Header::new(Algorithm::RS256);
        header.kid = Some("a".into());
        match change {
            "jku" => header.jku = Some("http://127.0.0.1:1/attacker".into()),
            "jwk" => {
                header.jwk = Some(serde_json::from_value(keys(B, "a")["keys"][0].clone()).unwrap())
            }
            "x5u" => header.x5u = Some("http://127.0.0.1:1/attacker".into()),
            "crit" => header.crit = Some(vec!["unsupported".into()]),
            "typ" => header.typ = Some("other".into()),
            "kid" => header.kid = None,
            _ => unreachable!(),
        }
        let t = encode(&header, &claims(), &EncodingKey::from_rsa_pem(A).unwrap()).unwrap();
        assert!(matches!(
            f.verifier.verify(&t).await,
            Err(VerifyError::InvalidToken)
        ));
    }
    let hmac = encode(
        &Header::default(),
        &claims(),
        &EncodingKey::from_secret(b"wrong-algorithm").unwrap(),
    )
    .unwrap();
    for bad in [&hmac, "broken", &"x".repeat(16385)] {
        assert!(matches!(
            f.verifier.verify(bad).await,
            Err(VerifyError::InvalidToken)
        ));
    }
    assert_eq!(f.hits.load(Ordering::SeqCst), 0);
}

#[tokio::test]
async fn handles_rotation_without_using_expired_keys_during_outage() {
    let f = Fixture::new().await;
    let a = token(&claims(), A, "a");
    let b = token(&claims(), B, "b");
    assert!(f.verifier.verify(&a).await.is_ok());
    f.respond(503, "max-age=3600", b"unavailable".to_vec());
    assert!(f.verifier.verify(&a).await.is_ok()); // valid cached key needs no provider
    f.expire().await;
    assert!(matches!(
        f.verifier.verify(&a).await,
        Err(VerifyError::Unavailable)
    ));
    assert!(matches!(
        f.verifier.verify(&a).await,
        Err(VerifyError::Unavailable)
    ));
    assert_eq!(f.hits.load(Ordering::SeqCst), 2); // backoff after failure
    f.respond(200, "max-age=3600", keys(B, "b").to_string().into_bytes());
    f.expire().await;
    assert!(f.verifier.verify(&b).await.is_ok());
    // Unknown-kid probes are bounded, including rotation within the refresh cooldown.
    assert!(matches!(
        f.verifier.verify(&a).await,
        Err(VerifyError::Unavailable)
    ));
    f.verifier.cache.lock().await.next_fetch = Instant::now();
    assert!(matches!(
        f.verifier.verify(&a).await,
        Err(VerifyError::InvalidToken)
    ));
    assert!(f.verifier.verify(&b).await.is_ok());
}

#[tokio::test]
async fn fails_closed_on_cold_outage_bad_or_unbounded_jwks() {
    let a = token(&claims(), A, "a");
    let valid = keys(A, "a");
    let mut duplicate = valid.clone();
    duplicate["keys"]
        .as_array_mut()
        .unwrap()
        .push(valid["keys"][0].clone());
    let mut wrong_use = valid.clone();
    wrong_use["keys"][0]["use"] = json!("enc");
    let mut wrong_alg = valid.clone();
    wrong_alg["keys"][0]["alg"] = json!("HS256");
    let mut weak = valid.clone();
    weak["keys"][0]["n"] = json!("AQAB");
    for (status, policy, body) in [
        (503, "max-age=3600", b"unavailable".to_vec()),
        (302, "max-age=3600", Vec::new()),
        (200, "max-age=3600", b"broken JSON".to_vec()),
        (
            200,
            "no-store, max-age=3600",
            valid.to_string().into_bytes(),
        ),
        (200, "max-age=0", valid.to_string().into_bytes()),
        (200, "", valid.to_string().into_bytes()),
        (200, "max-age=3600", vec![b'x'; MAX_BYTES + 1]),
        (
            200,
            "max-age=3600",
            json!({"keys":[]}).to_string().into_bytes(),
        ),
        (200, "max-age=3600", duplicate.to_string().into_bytes()),
        (200, "max-age=3600", wrong_use.to_string().into_bytes()),
        (200, "max-age=3600", wrong_alg.to_string().into_bytes()),
        (200, "max-age=3600", weak.to_string().into_bytes()),
    ] {
        let f = Fixture::new().await;
        f.respond(status, policy, body);
        assert!(matches!(
            f.verifier.verify(&a).await,
            Err(VerifyError::Unavailable)
        ));
    }
    let f = Fixture::new().await;
    let endpoint = f.verifier.endpoint.clone();
    f.server.abort();
    assert!(endpoint.starts_with("http://127.0.0.1:"));
    assert!(matches!(
        f.verifier.verify(&a).await,
        Err(VerifyError::Unavailable)
    ));
}

#[test]
fn deployment_config_and_cache_policy_are_bounded() {
    for bad in [
        "",
        "Uppercase",
        "with.dot",
        "-project",
        "project-",
        "x",
        "a".repeat(31).as_str(),
    ] {
        assert!(matches!(
            FirebaseVerifier::new(bad),
            Err(VerifyError::Configuration)
        ));
    }
    let verifier = FirebaseVerifier::new(PROJECT).unwrap();
    assert_eq!(verifier.endpoint, GOOGLE_KEYS);
    let mut headers = header::HeaderMap::new();
    headers.insert(
        header::CACHE_CONTROL,
        "public, max-age=3600".parse().unwrap(),
    );
    headers.insert(header::AGE, "3590".parse().unwrap());
    assert_eq!(cache_ttl(&headers), Some(Duration::from_secs(10)));
    headers.insert(header::AGE, "3600".parse().unwrap());
    assert_eq!(cache_ttl(&headers), None);
    headers.remove(header::AGE);
    headers.insert(header::CACHE_CONTROL, "max-age=999999".parse().unwrap());
    assert_eq!(cache_ttl(&headers), Some(Duration::from_secs(86400)));
}

#[tokio::test]
#[ignore = "explicit live public Google JWKS smoke"]
async fn live_google_jwks() {
    let verifier = FirebaseVerifier::new(PROJECT).unwrap();
    let (keys, expires) = verifier.fetch().await.unwrap();
    assert!(!keys.is_empty());
    assert!(expires > Instant::now());
}
