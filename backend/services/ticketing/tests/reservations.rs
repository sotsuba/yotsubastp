mod common;
use axum::{
    Router,
    body::Body,
    extract::ConnectInfo,
    http::{Request, StatusCode, header},
};
use http_body_util::BodyExt;
use platform::metrics::Metrics;
use serde_json::Value;
use sqlx::{Executor, PgPool};
use ticketing::{
    auth::{AccessSession, Claims, SessionAuth, TEST_KEY},
    booking,
};
use tower::ServiceExt;
use uuid::Uuid;
const KEY: &str = "confirm_booking_key_1";
fn event() -> Uuid {
    Uuid::from_u128(0x0194d000_0000_7000_8000_000000000002)
}
struct Buyer {
    app: Router,
    access: AccessSession,
    token: String,
}
impl Buyer {
    async fn new(pool: &PgPool) -> Self {
        let account = Uuid::now_v7();
        let session = Uuid::now_v7();
        sqlx::query("INSERT INTO account(id,phone_verified) VALUES($1,true)")
            .bind(account)
            .execute(pool)
            .await
            .unwrap();
        sqlx::query("INSERT INTO session(id,account_id,refresh_hash,device_label) VALUES($1,$2,$3,'owner test')")
            .bind(session).bind(account).bind([session.as_bytes().as_slice(),session.as_bytes().as_slice()].concat()).execute(pool).await.unwrap();
        let auth = SessionAuth::new(TEST_KEY.as_bytes(), true, false).unwrap();
        let access = AccessSession(Claims::new(account, session, true));
        let token = auth.sign(&access.0).unwrap();
        Self {
            app: ticketing::router_with_auth(pool.clone(), Metrics::new(), Some(auth)),
            access,
            token,
        }
    }
    async fn send(&self, method: &str, path: &str, key: Option<&str>) -> (StatusCode, Value) {
        let mut req = Request::builder()
            .method(method)
            .uri(path)
            .extension(ConnectInfo(
                "127.0.0.2:1234".parse::<std::net::SocketAddr>().unwrap(),
            ))
            .header(header::AUTHORIZATION, format!("Bearer {}", self.token));
        if let Some(key) = key {
            req = req.header("Idempotency-Key", key);
        }
        let r = self
            .app
            .clone()
            .oneshot(req.body(Body::empty()).unwrap())
            .await
            .unwrap();
        assert_eq!(r.headers()[header::CACHE_CONTROL], "no-store");
        let status = r.status();
        let bytes = r.into_body().collect().await.unwrap().to_bytes();
        let body: Value = serde_json::from_slice(&bytes).unwrap();
        common::assert_valid(
            if status.is_success() {
                "Reservation"
            } else {
                "Error"
            },
            &body,
        );
        (status, body)
    }
    async fn hold(&self, pool: &PgPool, seat: &str) -> String {
        booking::create(pool, &self.access, event(), &[seat.to_owned()])
            .await
            .unwrap()
            .reservation_id
    }
}
async fn seats(pool: &PgPool) -> Vec<String> {
    sqlx::query_scalar("SELECT seat_id FROM event_seat WHERE event_id=$1 AND status='AVAILABLE' ORDER BY seat_id LIMIT 3")
        .bind(event()).fetch_all(pool).await.unwrap()
}
async fn quota(pool: &PgPool) -> (i64, i64) {
    sqlx::query_as("SELECT coalesce(sum(held),0)::bigint,coalesce(sum(confirmed),0)::bigint FROM event_account").fetch_one(pool).await.unwrap()
}
#[sqlx::test]
async fn owner_only_release_without_phone_is_idempotent(pool: PgPool) {
    let app = common::seeded(&pool).await;
    let owner = Buyer::new(&app).await;
    let other = Buyer::new(&app).await;
    let seats = seats(&app).await;
    let id = booking::create(&app, &owner.access, event(), &seats[..2])
        .await
        .unwrap()
        .reservation_id;
    let path = format!("/api/v1/reservations/{id}");
    for (method, url) in [
        ("GET", path.clone()),
        ("DELETE", path.clone()),
        ("POST", format!("{path}/confirm")),
    ] {
        assert_eq!(
            other.send(method, &url, Some(KEY)).await.0,
            StatusCode::NOT_FOUND
        );
    }
    assert_eq!(quota(&app).await, (2, 0));
    app.execute("UPDATE account SET phone_verified=false")
        .await
        .unwrap();
    assert_eq!(owner.send("GET", &path, None).await.1["status"], "HELD");
    let first = owner.send("DELETE", &path, None).await;
    let second = owner.send("DELETE", &path, None).await;
    assert_eq!(first.0, StatusCode::OK);
    assert_eq!(first.1["status"], "RELEASED");
    assert_eq!(first, second);
    assert_eq!(quota(&app).await, (0, 0));
    let seat: (String, i64) =
        sqlx::query_as("SELECT status,version FROM event_seat WHERE event_id=$1 AND seat_id=$2")
            .bind(event())
            .bind(&seats[0])
            .fetch_one(&app)
            .await
            .unwrap();
    assert_eq!(seat, ("AVAILABLE".into(), 2));
    app.execute("UPDATE account SET phone_verified=true")
        .await
        .unwrap();
    let r = owner
        .send("POST", &format!("{path}/confirm"), Some(KEY))
        .await;
    assert_eq!(r.0, StatusCode::CONFLICT);
    assert_eq!(r.1["code"], "RESERVATION_STATE");
}
#[sqlx::test]
async fn confirm_keeps_snapshot_price_and_quota_and_replays_once(pool: PgPool) {
    let app = common::seeded(&pool).await;
    let owner = Buyer::new(&app).await;
    let seats = seats(&app).await;
    sqlx::query("UPDATE event SET purchase_limit=1 WHERE id=$1")
        .bind(event())
        .execute(&app)
        .await
        .unwrap();
    let id = owner.hold(&app, &seats[0]).await;
    let path = format!("/api/v1/reservations/{id}");
    let before = owner.send("GET", &path, None).await.1;
    app.execute("UPDATE account SET phone_verified=false")
        .await
        .unwrap();
    assert_eq!(
        owner
            .send("POST", &format!("{path}/confirm"), Some(KEY))
            .await
            .0,
        StatusCode::FORBIDDEN
    );
    assert_eq!(quota(&app).await, (1, 0));
    app.execute("UPDATE account SET phone_verified=true")
        .await
        .unwrap();
    // Publish a new price version through the same service-role path the admin importer will use.
    sqlx::raw_sql("INSERT INTO price_version(event_id,version) SELECT id,price_version+1 FROM event WHERE price_version IS NOT NULL;
        INSERT INTO price_category(event_id,price_version,id,position,name,color,price_vnd,note)
        SELECT c.event_id,c.price_version+1,c.id,c.position,c.name,c.color,c.price_vnd*2,c.note
        FROM price_category c JOIN event e ON e.id=c.event_id AND e.price_version=c.price_version;
        INSERT INTO price_rule(event_id,price_version,category_id,section_id,row_from,row_to,seat_from,seat_to)
        SELECT r.event_id,r.price_version+1,r.category_id,r.section_id,r.row_from,r.row_to,r.seat_from,r.seat_to
        FROM price_rule r JOIN event e ON e.id=r.event_id AND e.price_version=r.price_version;
        SELECT resolve_categories(id,price_version+1) FROM event WHERE price_version IS NOT NULL;")
        .execute(&app).await.unwrap();
    let confirm = format!("{path}/confirm");
    let (a, b) = tokio::join!(
        owner.send("POST", &confirm, Some(KEY)),
        owner.send("POST", &confirm, Some(KEY))
    );
    assert_eq!(a.0, StatusCode::OK);
    assert_eq!(a, b);
    assert_eq!(a.1["status"], "CONFIRMED");
    assert_eq!(a.1["totalVnd"], before["totalVnd"]);
    assert_eq!(a.1["items"], before["items"]);
    assert_eq!(quota(&app).await, (0, 1));
    assert_eq!(
        owner
            .send("POST", &confirm, Some("different_confirm_key_2"))
            .await
            .0,
        StatusCode::CONFLICT
    );
    assert_eq!(
        owner.send("DELETE", &path, None).await.0,
        StatusCode::CONFLICT
    );
    assert_eq!(
        booking::create(&app, &owner.access, event(), &[seats[1].clone()])
            .await
            .unwrap_err()
            .code(),
        platform::error::ErrorCode::Limit
    );
    let state: (String, i64) =
        sqlx::query_as("SELECT status,version FROM event_seat WHERE event_id=$1 AND seat_id=$2")
            .bind(event())
            .bind(&seats[0])
            .fetch_one(&app)
            .await
            .unwrap();
    assert_eq!(state, ("SOLD".into(), 2));
}
#[sqlx::test]
async fn expiry_is_a_db_predicate_and_confirm_keys_include_target(pool: PgPool) {
    let app = common::seeded(&pool).await;
    let owner = Buyer::new(&app).await;
    let seats = seats(&app).await;
    let expired = owner.hold(&app, &seats[0]).await;
    let live = owner.hold(&app, &seats[1]).await;
    let expired_uuid = Uuid::from_u128(platform::id::parse_typeid("res", &expired).unwrap());
    sqlx::query("UPDATE reservation SET created_at=clock_timestamp()-interval '10 minutes',expires_at=clock_timestamp()-interval '1 second' WHERE id=$1")
        .bind(expired_uuid).execute(&pool).await.unwrap();
    let path = format!("/api/v1/reservations/{expired}");
    assert_eq!(owner.send("GET", &path, None).await.1["status"], "EXPIRED");
    for (method, url) in [
        ("DELETE", path.clone()),
        ("POST", format!("{path}/confirm")),
    ] {
        let r = owner
            .send(method, &url, Some("expired_booking_key_1"))
            .await;
        assert_eq!(r.0, StatusCode::GONE);
        assert_eq!(r.1["code"], "RESERVATION_EXPIRED");
    }
    assert_eq!(quota(&app).await, (2, 0)); // a 410 rolls back; the sweeper (not run here) reclaims
    let confirm = format!("/api/v1/reservations/{live}/confirm");
    let saved = owner.send("POST", &confirm, Some(KEY)).await;
    assert_eq!(saved.0, StatusCode::OK);
    let changed = owner
        .send("POST", &format!("{path}/confirm"), Some(KEY))
        .await;
    assert_eq!(changed.0, StatusCode::CONFLICT);
    assert_eq!(changed.1["code"], "IDEMPOTENCY_CONFLICT");
    app.execute("UPDATE reservation SET status='EXPIRED' WHERE status='HELD'")
        .await
        .unwrap();
    // The original deadline passing never changes a confirmed reservation or its successful replay.
    sqlx::query("UPDATE reservation SET created_at=clock_timestamp()-interval '10 minutes',expires_at=clock_timestamp()-interval '1 second' WHERE status='CONFIRMED'")
        .execute(&pool).await.unwrap();
    assert_eq!(
        owner
            .send("GET", &format!("/api/v1/reservations/{live}"), None)
            .await
            .1["status"],
        "CONFIRMED"
    );
    assert_eq!(owner.send("POST", &confirm, Some(KEY)).await, saved);
}
