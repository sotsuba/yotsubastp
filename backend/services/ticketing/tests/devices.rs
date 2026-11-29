//! T4.1b.2: device list/revoke, DELETE /me (ADR 051 policy) and restore, through the router as
//! `ticketing_app`.
mod common;
use axum::{
    Router,
    body::Body,
    extract::ConnectInfo,
    http::{Request, StatusCode, header},
};
use http_body_util::BodyExt;
use platform::{id::typeid, metrics::Metrics};
use serde_json::Value;
use sqlx::PgPool;
use ticketing::{
    auth::{AccessSession, Claims, SessionAuth, TEST_KEY},
    booking,
};
use tower::ServiceExt;
use uuid::Uuid;

fn event() -> Uuid {
    Uuid::from_u128(0x0194d000_0000_7000_8000_000000000002)
}
struct Fixture {
    app: Router,
    pool: PgPool,
    auth: SessionAuth,
    account: Uuid,
}
impl Fixture {
    async fn new(pool: &PgPool) -> Self {
        let pool = common::seeded(pool).await;
        let auth = SessionAuth::new(TEST_KEY.as_bytes(), false, false).unwrap();
        let account = Uuid::now_v7();
        sqlx::query("INSERT INTO account(id,phone_verified,phone) VALUES($1,true,'+84912345678')")
            .bind(account)
            .execute(&pool)
            .await
            .unwrap();
        Self {
            app: ticketing::router_with_auth(pool.clone(), Metrics::new(), Some(auth.clone())),
            pool,
            auth,
            account,
        }
    }
    /// A session created `age` ago, with its access token.
    async fn session(&self, label: &str, age: &str) -> (Uuid, String) {
        let s = Uuid::now_v7();
        sqlx::query("INSERT INTO session(id,account_id,refresh_hash,device_label,created_at) VALUES($1,$2,$3,$4,clock_timestamp()-$5::interval)")
            .bind(s).bind(self.account).bind([s.as_bytes().as_slice(), s.as_bytes().as_slice()].concat())
            .bind(label).bind(age).execute(&self.pool).await.unwrap();
        let token = self.auth.sign(&Claims::new(self.account, s, true)).unwrap();
        (s, token)
    }
    async fn send(&self, method: &str, path: &str, token: &str) -> (StatusCode, Value) {
        let r = self
            .app
            .clone()
            .oneshot(
                Request::builder()
                    .method(method)
                    .uri(path)
                    .extension(ConnectInfo(
                        "127.0.0.2:1234".parse::<std::net::SocketAddr>().unwrap(),
                    ))
                    .header(header::AUTHORIZATION, format!("Bearer {token}"))
                    .body(Body::empty())
                    .unwrap(),
            )
            .await
            .unwrap();
        let status = r.status();
        let bytes = r.into_body().collect().await.unwrap().to_bytes();
        (
            status,
            serde_json::from_slice(&bytes).unwrap_or(Value::Null),
        )
    }
    async fn hold(&self, token: &str, n: usize) -> String {
        let seat: String = sqlx::query_scalar("SELECT seat_id FROM event_seat WHERE event_id=$1 AND status='AVAILABLE' ORDER BY seat_id LIMIT 1 OFFSET $2")
            .bind(event()).bind(n as i64).fetch_one(&self.pool).await.unwrap();
        let claims = self.auth.verify(token).unwrap();
        booking::create(
            &self.pool,
            &AccessSession(claims),
            event(),
            std::slice::from_ref(&seat),
        )
        .await
        .unwrap();
        seat
    }
}

#[sqlx::test]
async fn lists_and_revokes_one_device_only(pool: PgPool) {
    let f = Fixture::new(&pool).await;
    let (laptop, laptop_token) = f.session("Laptop", "1 hour").await;
    let (_, phone_token) = f.session("Phone", "0 seconds").await;
    let (status, body) = f.send("GET", "/api/v1/me/sessions", &phone_token).await;
    assert_eq!(status, StatusCode::OK, "{body}");
    let items = body["items"].as_array().unwrap();
    assert_eq!(items.len(), 2);
    assert_eq!(
        items.iter().filter(|i| i["current"] == true).count(),
        1,
        "{body}"
    );
    assert!(
        items
            .iter()
            .any(|i| i["deviceLabel"] == "Laptop" && i["current"] == false)
    );
    assert!(
        !body.to_string().contains("refresh"),
        "no credentials in the list"
    );

    let path = format!("/api/v1/me/sessions/{}", typeid("ses", laptop.as_u128()));
    assert_eq!(
        f.send("DELETE", &path, &phone_token).await.0,
        StatusCode::NO_CONTENT
    );
    assert_eq!(
        f.send("DELETE", &path, &phone_token).await.0,
        StatusCode::NO_CONTENT
    );
    assert_eq!(
        f.send("GET", "/api/v1/me", &laptop_token).await.0,
        StatusCode::UNAUTHORIZED
    );
    assert_eq!(
        f.send("GET", "/api/v1/me", &phone_token).await.0,
        StatusCode::OK
    );
    let (_, body) = f.send("GET", "/api/v1/me/sessions", &phone_token).await;
    assert_eq!(body["items"].as_array().unwrap().len(), 1);

    // Another account's session looks like an unknown one and stays alive.
    let other = Uuid::now_v7();
    sqlx::query("INSERT INTO account(id) VALUES($1)")
        .bind(other)
        .execute(&f.pool)
        .await
        .unwrap();
    let foreign = Uuid::now_v7();
    sqlx::query(
        "INSERT INTO session(id,account_id,refresh_hash,device_label) VALUES($1,$2,$3,'x')",
    )
    .bind(foreign)
    .bind(other)
    .bind([foreign.as_bytes().as_slice(), foreign.as_bytes().as_slice()].concat())
    .execute(&f.pool)
    .await
    .unwrap();
    let path = format!("/api/v1/me/sessions/{}", typeid("ses", foreign.as_u128()));
    assert_eq!(
        f.send("DELETE", &path, &phone_token).await.0,
        StatusCode::NOT_FOUND
    );
    assert_eq!(
        f.send("DELETE", "/api/v1/me/sessions/nope", &phone_token)
            .await
            .0,
        StatusCode::NOT_FOUND
    );
    let live: i64 =
        sqlx::query_scalar("SELECT count(*) FROM session WHERE id=$1 AND revoked_at IS NULL")
            .bind(foreign)
            .fetch_one(&f.pool)
            .await
            .unwrap();
    assert_eq!(live, 1);
}

#[sqlx::test]
async fn deletion_needs_recent_sign_in_then_releases_holds_and_revokes_everything(pool: PgPool) {
    let f = Fixture::new(&pool).await;
    let (_, stale) = f.session("Old", "1 hour").await;
    let (_, fresh) = f.session("New", "0 seconds").await;
    let seat = f.hold(&fresh, 0).await;

    let (status, body) = f.send("DELETE", "/api/v1/me", &stale).await;
    assert_eq!(
        (status, body["code"].as_str()),
        (StatusCode::FORBIDDEN, Some("RECENT_SIGN_IN_REQUIRED"))
    );
    assert_eq!(
        f.send("GET", "/api/v1/me", &fresh).await.1["status"],
        "ACTIVE"
    );

    let (status, body) = f.send("DELETE", "/api/v1/me", &fresh).await;
    assert_eq!(status, StatusCode::ACCEPTED, "{body}");
    assert_eq!(body["status"], "DELETION_PENDING");
    common::assert_valid("DeletionRequest", &body);
    // Holds are released and quota returned in the same commit.
    let state: (String, Option<Uuid>) =
        sqlx::query_as("SELECT status,hold_id FROM event_seat WHERE event_id=$1 AND seat_id=$2")
            .bind(event())
            .bind(&seat)
            .fetch_one(&f.pool)
            .await
            .unwrap();
    assert_eq!(state, ("AVAILABLE".into(), None));
    let held: i64 = sqlx::query_scalar(
        "SELECT coalesce(sum(held),0)::bigint FROM event_account WHERE account_id=$1",
    )
    .bind(f.account)
    .fetch_one(&f.pool)
    .await
    .unwrap();
    assert_eq!(held, 0);
    let status: String = sqlx::query_scalar("SELECT status FROM reservation WHERE account_id=$1")
        .bind(f.account)
        .fetch_one(&f.pool)
        .await
        .unwrap();
    assert_eq!(status, "RELEASED");
    // Account-wide revocation: both devices are signed out, including the one that asked.
    for t in [&stale, &fresh] {
        assert_eq!(
            f.send("GET", "/api/v1/me", t).await.0,
            StatusCode::UNAUTHORIZED
        );
    }
    let live: i64 = sqlx::query_scalar(
        "SELECT count(*) FROM session WHERE account_id=$1 AND revoked_at IS NULL",
    )
    .bind(f.account)
    .fetch_one(&f.pool)
    .await
    .unwrap();
    assert_eq!(live, 0);
}

#[sqlx::test]
async fn upcoming_sold_tickets_block_deletion_until_the_event_ends(pool: PgPool) {
    let f = Fixture::new(&pool).await;
    let (_, token) = f.session("New", "0 seconds").await;
    let seat = f.hold(&token, 0).await;
    let id: Uuid = sqlx::query_scalar("SELECT id FROM reservation WHERE account_id=$1")
        .bind(f.account)
        .fetch_one(&f.pool)
        .await
        .unwrap();
    booking::confirm(
        &f.pool,
        &AccessSession(f.auth.verify(&token).unwrap()),
        id,
        "delete_block_key_01",
    )
    .await
    .unwrap();
    let open = f.hold(&token, 1).await; // an open hold must survive a refused request

    let (status, body) = f.send("DELETE", "/api/v1/me", &token).await;
    assert_eq!(
        (status, body["code"].as_str()),
        (StatusCode::CONFLICT, Some("DELETION_BLOCKED")),
        "{body}"
    );
    assert!(
        body["details"]["blockedUntil"]
            .as_str()
            .unwrap()
            .ends_with('Z')
    );
    let (account, sold, held): (String, i64, i64) = sqlx::query_as("SELECT (SELECT status FROM account WHERE id=$1),(SELECT count(*) FROM event_seat WHERE seat_id=$2 AND status='SOLD'),(SELECT count(*) FROM event_seat WHERE seat_id=$3 AND status='HELD')")
        .bind(f.account).bind(&seat).bind(&open).fetch_one(&f.pool).await.unwrap();
    assert_eq!((account.as_str(), sold, held), ("ACTIVE", 1, 1));
    assert_eq!(f.send("GET", "/api/v1/me", &token).await.0, StatusCode::OK);

    sqlx::query(
        "UPDATE event SET starts_at=now()-interval '2 days', ends_at=now()-interval '1 day', doors_open_at=NULL WHERE id=$1",
    )
    .bind(event())
    .execute(&f.pool)
    .await
    .unwrap();
    assert_eq!(
        f.send("DELETE", "/api/v1/me", &token).await.0,
        StatusCode::ACCEPTED
    );
}

#[sqlx::test]
async fn restore_within_grace_reactivates_but_not_after_it(pool: PgPool) {
    let f = Fixture::new(&pool).await;
    let (_, token) = f.session("New", "0 seconds").await;
    assert_eq!(
        f.send("POST", "/api/v1/me/restore", &token).await.0,
        StatusCode::NO_CONTENT,
        "active: no-op"
    );
    assert_eq!(
        f.send("DELETE", "/api/v1/me", &token).await.0,
        StatusCode::ACCEPTED
    );

    // Sign-in during the grace issues a session (see identity tests); it can read but not restore late.
    let (_, again) = f.session("Back", "0 seconds").await;
    let (_, body) = f.send("GET", "/api/v1/me", &again).await;
    assert_eq!(body["status"], "DELETION_PENDING");
    assert_eq!(
        f.send("POST", "/api/v1/me/restore", &again).await.0,
        StatusCode::NO_CONTENT
    );
    assert_eq!(
        f.send("GET", "/api/v1/me", &again).await.1["status"],
        "ACTIVE"
    );
    assert!(
        !f.hold(&again, 0).await.is_empty(),
        "restored account can hold again"
    );

    sqlx::query("UPDATE account SET status='DELETION_PENDING', deletion_requested_at=clock_timestamp()-interval '15 days'")
        .execute(&f.pool).await.unwrap();
    let (status, body) = f.send("POST", "/api/v1/me/restore", &again).await;
    assert_eq!(
        (status, body["code"].as_str()),
        (StatusCode::FORBIDDEN, Some("ACCOUNT_INACTIVE"))
    );
}

#[sqlx::test]
async fn deletion_records_overdue_and_swept_holds_as_expired_and_returns_quota_once(pool: PgPool) {
    let f = Fixture::new(&pool).await;
    let (_, fresh) = f.session("New", "0 seconds").await;
    f.hold(&fresh, 0).await;
    f.hold(&fresh, 1).await;
    sqlx::query("UPDATE reservation SET created_at=clock_timestamp()-interval '10 minutes',expires_at=clock_timestamp()-interval '1 second' WHERE account_id=$1")
        .bind(f.account).execute(&pool).await.unwrap();
    // (Superuser: the app role cannot move a hold's deadline.) The sweeper takes one of the two overdue holds before the deletion request.
    assert_eq!(
        ticketing_inventory::expiry::sweep(&f.pool, 1)
            .await
            .unwrap(),
        1
    );

    let (status, body) = f.send("DELETE", "/api/v1/me", &fresh).await;
    assert_eq!(status, StatusCode::ACCEPTED, "{body}");
    let statuses: Vec<String> =
        sqlx::query_scalar("SELECT status FROM reservation WHERE account_id=$1 ORDER BY id")
            .bind(f.account)
            .fetch_all(&f.pool)
            .await
            .unwrap();
    assert_eq!(statuses, ["EXPIRED", "EXPIRED"]);
    let held: i64 = sqlx::query_scalar(
        "SELECT coalesce(sum(held),0)::bigint FROM event_account WHERE account_id=$1",
    )
    .bind(f.account)
    .fetch_one(&f.pool)
    .await
    .unwrap();
    assert_eq!(held, 0);
    let still_held: i64 =
        sqlx::query_scalar("SELECT count(*) FROM event_seat WHERE event_id=$1 AND status='HELD'")
            .bind(event())
            .fetch_one(&f.pool)
            .await
            .unwrap();
    assert_eq!(still_held, 0);
}
