//! T4.2.6: concurrent holds through the router, each on its own `ticketing_app` connection.
//! A superuser transaction locks the buyers' account rows as a starting gate: the session check
//! takes `FOR SHARE` on them before any `lock_timeout` is set, so the gate opens only after
//! PostgreSQL reports every racer waiting there. The race that follows is real; assertions accept
//! every interleaving (a 409 may come from a lock or from committed state) and check stored rows.
mod common;
use axum::{
    Router,
    body::Body,
    extract::ConnectInfo,
    http::{Request, StatusCode, header},
};
use http_body_util::BodyExt;
use platform::{id::parse_typeid, metrics::Metrics};
use serde_json::{Value, json};
use sqlx::{PgPool, Postgres, Transaction};
use std::time::Duration;
use ticketing::auth::{Claims, SessionAuth, TEST_KEY};
use tower::ServiceExt;
use uuid::Uuid;

fn event() -> Uuid {
    Uuid::from_u128(0x0194d000_0000_7000_8000_000000000002) // NORMAL, on sale
}

struct Buyer {
    account: Uuid,
    token: String,
}
async fn buyer(app: &PgPool, auth: &SessionAuth) -> Buyer {
    let account = Uuid::now_v7();
    let session = Uuid::now_v7();
    sqlx::query("INSERT INTO account(id,phone_verified) VALUES($1,true)")
        .bind(account)
        .execute(app)
        .await
        .unwrap();
    sqlx::query("INSERT INTO session(id,account_id,refresh_hash,device_label) VALUES($1,$2,$3,'contention test')")
        .bind(session).bind(account).bind([session.as_bytes().as_slice(), session.as_bytes().as_slice()].concat())
        .execute(app).await.unwrap();
    let token = auth.sign(&Claims::new(account, session, true)).unwrap();
    Buyer { account, token }
}

struct Setup {
    admin: PgPool,
    app: PgPool,
    router: Router,
    auth: SessionAuth,
    seats: Vec<String>,
    limit: i16,
}
async fn setup(pool: PgPool) -> Setup {
    let app = common::seeded(&pool).await;
    let auth = SessionAuth::new(TEST_KEY.as_bytes(), true, false).unwrap();
    let router = ticketing::router_with_auth(app.clone(), Metrics::new(), Some(auth.clone()));
    let seats = sqlx::query_scalar("SELECT seat_id FROM event_seat WHERE event_id=$1 AND status='AVAILABLE' ORDER BY seat_id COLLATE \"C\" LIMIT 10")
        .bind(event()).fetch_all(&app).await.unwrap();
    let limit = sqlx::query_scalar("SELECT purchase_limit FROM event WHERE id=$1")
        .bind(event())
        .fetch_one(&app)
        .await
        .unwrap();
    Setup {
        admin: pool,
        app,
        router,
        auth,
        seats,
        limit,
    }
}

async fn hold(router: &Router, b: &Buyer, seats: &[String], key: &str) -> (StatusCode, Value) {
    let body = json!({"eventId": platform::id::typeid("evt", event().as_u128()), "seatIds": seats});
    let req = Request::post("/api/v1/reservations")
        .extension(ConnectInfo(
            "127.0.0.2:1234".parse::<std::net::SocketAddr>().unwrap(),
        ))
        .header(header::CONTENT_TYPE, "application/json")
        .header(header::AUTHORIZATION, format!("Bearer {}", b.token))
        .header("Idempotency-Key", key)
        .body(Body::from(body.to_string()))
        .unwrap();
    let r = router.clone().oneshot(req).await.unwrap();
    let status = r.status();
    let bytes = r.into_body().collect().await.unwrap().to_bytes();
    let body: Value = serde_json::from_slice(&bytes).unwrap();
    let schema = if status.is_success() {
        "Reservation"
    } else {
        "Error"
    };
    common::assert_valid(schema, &body);
    (status, body)
}

/// Lock the racers' accounts so every hold queues in its session check.
async fn close_gate(admin: &PgPool, accounts: &[Uuid]) -> Transaction<'static, Postgres> {
    let mut gate = admin.begin().await.unwrap();
    sqlx::query("SELECT id FROM account WHERE id=ANY($1) FOR UPDATE")
        .bind(accounts)
        .execute(&mut *gate)
        .await
        .unwrap();
    gate
}
/// Commit the gate once `racers` holds wait on it.
async fn open_gate(admin: &PgPool, gate: Transaction<'static, Postgres>, racers: i64) {
    let deadline = tokio::time::Instant::now() + Duration::from_secs(10);
    loop {
        let waiting: i64 = sqlx::query_scalar("SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND wait_event_type='Lock' AND query LIKE 'SELECT phone_verified FROM account%'")
            .fetch_one(admin).await.unwrap();
        if waiting >= racers {
            break;
        }
        assert!(
            tokio::time::Instant::now() < deadline,
            "only {waiting}/{racers} racers reached the gate"
        );
        tokio::time::sleep(Duration::from_millis(5)).await;
    }
    gate.commit().await.unwrap();
}

fn reservation(body: &Value) -> Uuid {
    Uuid::from_u128(parse_typeid("res", body["reservationId"].as_str().unwrap()).unwrap())
}
/// (seat, status, owning hold) for the given seats, in seat order.
async fn seat_rows(app: &PgPool, seats: &[String]) -> Vec<(String, String, Option<Uuid>)> {
    sqlx::query_as("SELECT seat_id,status,hold_id FROM event_seat WHERE event_id=$1 AND seat_id=ANY($2) ORDER BY seat_id COLLATE \"C\"")
        .bind(event()).bind(seats).fetch_all(app).await.unwrap()
}
async fn items(app: &PgPool, id: Uuid) -> Vec<String> {
    sqlx::query_scalar("SELECT seat_id FROM reservation_item WHERE reservation_id=$1 ORDER BY seat_id COLLATE \"C\"")
        .bind(id).fetch_all(app).await.unwrap()
}
async fn held(app: &PgPool, account: Uuid) -> i16 {
    sqlx::query_scalar("SELECT coalesce((SELECT held FROM event_account WHERE event_id=$1 AND account_id=$2),0::smallint)")
        .bind(event()).bind(account).fetch_one(app).await.unwrap()
}
async fn reservations(app: &PgPool) -> i64 {
    sqlx::query_scalar("SELECT count(*) FROM reservation")
        .fetch_one(app)
        .await
        .unwrap()
}
fn sorted(mut seats: Vec<String>) -> Vec<String> {
    seats.sort();
    seats
}

#[sqlx::test]
async fn two_accounts_racing_for_one_seat_leave_one_owner(pool: PgPool) {
    let s = setup(pool).await;
    let (a, b) = (buyer(&s.app, &s.auth).await, buyer(&s.app, &s.auth).await);
    let seat = &s.seats[..1];
    let gate = close_gate(&s.admin, &[a.account, b.account]).await;
    let (ra, rb, ()) = tokio::join!(
        hold(&s.router, &a, seat, "race_one_seat_key_a"),
        hold(&s.router, &b, seat, "race_one_seat_key_b"),
        open_gate(&s.admin, gate, 2),
    );
    let ((winner, won), (loser, lost)) = match (ra.0, rb.0) {
        (StatusCode::CREATED, StatusCode::CONFLICT) => ((&a, ra), (&b, rb)),
        (StatusCode::CONFLICT, StatusCode::CREATED) => ((&b, rb), (&a, ra)),
        other => panic!("expected one 201 and one 409, got {other:?}: {ra:?} {rb:?}"),
    };
    assert_eq!(lost.1["code"], "SEAT_UNAVAILABLE");
    assert_eq!(lost.1["details"]["seatIds"], json!(seat));
    let id = reservation(&won.1);
    assert_eq!(
        seat_rows(&s.app, seat).await,
        vec![(seat[0].clone(), "HELD".into(), Some(id))]
    );
    assert_eq!(items(&s.app, id).await, seat);
    assert_eq!(reservations(&s.app).await, 1);
    assert_eq!(
        (
            held(&s.app, winner.account).await,
            held(&s.app, loser.account).await
        ),
        (1, 0)
    );
}

#[sqlx::test]
async fn one_account_racing_disjoint_seats_never_exceeds_its_limit(pool: PgPool) {
    let s = setup(pool).await;
    let b = buyer(&s.app, &s.auth).await;
    // Each request alone fits the limit; together they exceed it.
    let n = s.limit as usize;
    let (first, second) = (&s.seats[..n], &s.seats[n..2 * n]);
    let gate = close_gate(&s.admin, &[b.account]).await;
    let (r1, r2, ()) = tokio::join!(
        hold(&s.router, &b, first, "race_limit_key_first"),
        hold(&s.router, &b, second, "race_limit_key_second"),
        open_gate(&s.admin, gate, 2),
    );
    let ((won, won_seats), (lost, lost_seats)) = match (r1.0, r2.0) {
        (StatusCode::CREATED, StatusCode::CONFLICT) => ((r1, first), (r2, second)),
        (StatusCode::CONFLICT, StatusCode::CREATED) => ((r2, second), (r1, first)),
        other => panic!("expected one 201 and one 409, got {other:?}: {r1:?} {r2:?}"),
    };
    // LIMIT if the loser read the committed quota, QUOTA_BUSY if it met the winner's row lock.
    assert!(
        ["LIMIT", "QUOTA_BUSY"].contains(&lost.1["code"].as_str().unwrap()),
        "{}",
        lost.1
    );
    let id = reservation(&won.1);
    assert_eq!(items(&s.app, id).await, won_seats);
    assert!(
        seat_rows(&s.app, won_seats)
            .await
            .iter()
            .all(|r| r.1 == "HELD" && r.2 == Some(id))
    );
    assert!(
        seat_rows(&s.app, lost_seats)
            .await
            .iter()
            .all(|r| r.1 == "AVAILABLE" && r.2.is_none())
    );
    assert_eq!(held(&s.app, b.account).await, s.limit);
    assert_eq!(reservations(&s.app).await, 1);
}

#[sqlx::test]
async fn two_accounts_on_disjoint_free_seats_both_hold(pool: PgPool) {
    let s = setup(pool).await;
    let (a, b) = (buyer(&s.app, &s.auth).await, buyer(&s.app, &s.auth).await);
    let (sa, sb) = (&s.seats[..1], &s.seats[1..2]);
    let gate = close_gate(&s.admin, &[a.account, b.account]).await;
    let (ra, rb, ()) = tokio::join!(
        hold(&s.router, &a, sa, "race_disjoint_key_a"),
        hold(&s.router, &b, sb, "race_disjoint_key_b"),
        open_gate(&s.admin, gate, 2),
    );
    assert_eq!(
        (ra.0, rb.0),
        (StatusCode::CREATED, StatusCode::CREATED),
        "{ra:?} {rb:?}"
    );
    let (ia, ib) = (reservation(&ra.1), reservation(&rb.1));
    let both = sorted([sa, sb].concat());
    let owner = |seat: &String| if sa.contains(seat) { ia } else { ib };
    assert_eq!(
        seat_rows(&s.app, &both).await,
        both.iter()
            .map(|seat| (seat.clone(), "HELD".to_owned(), Some(owner(seat))))
            .collect::<Vec<_>>()
    );
    assert_eq!(
        (items(&s.app, ia).await, items(&s.app, ib).await),
        (sa.to_vec(), sb.to_vec())
    );
    assert_eq!(
        (held(&s.app, a.account).await, held(&s.app, b.account).await),
        (1, 1)
    );
    assert_eq!(reservations(&s.app).await, 2);
}

#[sqlx::test]
async fn open_seat_lock_returns_409_before_it_is_released(pool: PgPool) {
    let s = setup(pool).await;
    let b = buyer(&s.app, &s.auth).await;
    let seats = &s.seats[..2];
    let mut blocker = s.admin.begin().await.unwrap();
    sqlx::query("SELECT seat_id FROM event_seat WHERE event_id=$1 AND seat_id=$2 FOR UPDATE")
        .bind(event())
        .bind(&seats[1])
        .execute(&mut *blocker)
        .await
        .unwrap();
    // NOWAIT: the answer must not wait for the blocker; 2 s is far above any queueing.
    let (status, body) = tokio::time::timeout(
        Duration::from_secs(2),
        hold(&s.router, &b, seats, "locked_seat_retry_key"),
    )
    .await
    .expect("hold waited for the seat lock");
    assert_eq!(status, StatusCode::CONFLICT);
    assert_eq!(body["code"], "SEAT_UNAVAILABLE");
    assert_eq!(body["details"]["seatIds"], json!([seats[1]]));
    // Checked while the lock is still held: the unlocked seat and the quota were rolled back.
    assert!(
        seat_rows(&s.app, seats)
            .await
            .iter()
            .all(|r| r.1 == "AVAILABLE" && r.2.is_none())
    );
    assert_eq!(
        (held(&s.app, b.account).await, reservations(&s.app).await),
        (0, 0)
    );
    blocker.rollback().await.unwrap();
    // The failure bound no key, so the same key now succeeds.
    let (status, body) = hold(&s.router, &b, seats, "locked_seat_retry_key").await;
    assert_eq!(status, StatusCode::CREATED, "{body}");
    assert_eq!(items(&s.app, reservation(&body)).await, seats);
    assert_eq!(held(&s.app, b.account).await, 2);
}
