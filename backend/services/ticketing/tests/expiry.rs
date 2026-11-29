//! T4.3.1: overdue holds are reclaimed by the DB clock, inline by a buyer or by the batched sweeper.
//! Every test ends with `consistent`: seat ownership matches each reservation's status, and each
//! account's quota equals the items of its HELD and CONFIRMED reservations (restored exactly once).
mod common;
use platform::{error::ErrorCode, id::parse_typeid};
use sqlx::PgPool;
use std::time::Duration;
use ticketing::{
    auth::{AccessSession, Claims},
    booking,
};
use ticketing_inventory::expiry::sweep;
use uuid::Uuid;

fn event() -> Uuid {
    Uuid::from_u128(0x0194d000_0000_7000_8000_000000000002) // NORMAL, on sale
}
async fn buyer(app: &PgPool) -> AccessSession {
    let account = Uuid::now_v7();
    let session = Uuid::now_v7();
    sqlx::query("INSERT INTO account(id,phone_verified) VALUES($1,true)")
        .bind(account)
        .execute(app)
        .await
        .unwrap();
    sqlx::query("INSERT INTO session(id,account_id,refresh_hash,device_label) VALUES($1,$2,$3,'expiry test')")
        .bind(session).bind(account).bind([session.as_bytes().as_slice(), session.as_bytes().as_slice()].concat())
        .execute(app).await.unwrap();
    AccessSession(Claims::new(account, session, true))
}
async fn free_seats(app: &PgPool, n: i64) -> Vec<String> {
    sqlx::query_scalar("SELECT seat_id FROM event_seat WHERE event_id=$1 AND status='AVAILABLE' ORDER BY seat_id COLLATE \"C\" LIMIT $2")
        .bind(event()).bind(n).fetch_all(app).await.unwrap()
}
async fn hold(app: &PgPool, who: &AccessSession, seats: &[String]) -> Uuid {
    let id = booking::create(app, who, event(), seats)
        .await
        .unwrap()
        .reservation_id;
    Uuid::from_u128(parse_typeid("res", &id).unwrap())
}
/// Move a hold's deadline (superuser: the service role cannot rewrite `expires_at`).
async fn due_in(admin: &PgPool, id: Uuid, millis: i64) {
    sqlx::query("UPDATE reservation SET created_at=clock_timestamp()-interval '10 minutes',expires_at=clock_timestamp()+make_interval(secs=>$2::float8/1000) WHERE id=$1")
        .bind(id).bind(millis).execute(admin).await.unwrap();
}
async fn status(app: &PgPool, id: Uuid) -> String {
    sqlx::query_scalar("SELECT status FROM reservation WHERE id=$1")
        .bind(id)
        .fetch_one(app)
        .await
        .unwrap()
}
async fn seat(app: &PgPool, seat: &str) -> (String, Option<Uuid>, i64) {
    sqlx::query_as("SELECT status,hold_id,version FROM event_seat WHERE event_id=$1 AND seat_id=$2")
        .bind(event())
        .bind(seat)
        .fetch_one(app)
        .await
        .unwrap()
}
async fn quota(app: &PgPool, who: &AccessSession) -> (i16, i16) {
    let account = Uuid::from_u128(parse_typeid("acc", &who.0.sub).unwrap());
    sqlx::query_as("SELECT held,confirmed FROM event_account WHERE event_id=$1 AND account_id=$2")
        .bind(event())
        .bind(account)
        .fetch_one(app)
        .await
        .unwrap()
}
async fn consistent(app: &PgPool) {
    let seats: i64 = sqlx::query_scalar("SELECT count(*) FROM reservation r WHERE NOT CASE r.status
            WHEN 'HELD' THEN (SELECT count(*) FROM event_seat s WHERE s.hold_id=r.id AND s.status='HELD')=(SELECT count(*) FROM reservation_item i WHERE i.reservation_id=r.id)
            WHEN 'CONFIRMED' THEN (SELECT count(*) FROM event_seat s WHERE s.hold_id=r.id AND s.status='SOLD')=(SELECT count(*) FROM reservation_item i WHERE i.reservation_id=r.id)
            ELSE NOT EXISTS(SELECT 1 FROM event_seat s WHERE s.hold_id=r.id) END")
        .fetch_one(app).await.unwrap();
    assert_eq!(seats, 0, "seat ownership disagrees with reservation status");
    let quota: i64 = sqlx::query_scalar("SELECT count(*) FROM event_account a WHERE (a.held,a.confirmed)<>(SELECT count(*) FILTER (WHERE r.status='HELD'),count(*) FILTER (WHERE r.status='CONFIRMED') FROM reservation r JOIN reservation_item i ON i.reservation_id=r.id WHERE r.event_id=a.event_id AND r.account_id=a.account_id)")
        .fetch_one(app).await.unwrap();
    assert_eq!(quota, 0, "quota disagrees with live reservations");
}

#[sqlx::test]
async fn overdue_hold_fails_confirm_and_is_reclaimed_atomically_without_the_worker(pool: PgPool) {
    let app = common::seeded(&pool).await;
    let (owner, next) = (buyer(&app).await, buyer(&app).await);
    let seats = free_seats(&app, 2).await;
    let id = hold(&app, &owner, &seats).await;
    due_in(&pool, id, -1000).await;
    let err = booking::confirm(&app, &owner, id, "expired_confirm_key_1")
        .await
        .unwrap_err();
    assert_eq!(err.code(), ErrorCode::ReservationExpired);
    assert_eq!(status(&app, id).await, "HELD"); // a 410 rolls back; nothing changed yet
    // The new buyer's hold on one seat reclaims the whole overdue hold in its own transaction.
    let won = hold(&app, &next, &seats[..1]).await;
    assert_eq!(status(&app, id).await, "EXPIRED");
    assert_eq!(seat(&app, &seats[0]).await, ("HELD".into(), Some(won), 3));
    assert_eq!(seat(&app, &seats[1]).await, ("AVAILABLE".into(), None, 2));
    assert_eq!(
        (quota(&app, &owner).await, quota(&app, &next).await),
        ((0, 0), (1, 0))
    );
    // Cleanup twice: nothing is left to expire, quota is restored once and the new buyer keeps the seat.
    assert_eq!(sweep(&app, 100).await.unwrap(), 0);
    assert_eq!(sweep(&app, 100).await.unwrap(), 0);
    assert_eq!(
        (quota(&app, &owner).await, quota(&app, &next).await),
        ((0, 0), (1, 0))
    );
    assert_eq!(seat(&app, &seats[0]).await.1, Some(won));
    consistent(&app).await;
}

#[sqlx::test]
async fn own_overdue_hold_does_not_count_against_the_limit(pool: PgPool) {
    let app = common::seeded(&pool).await;
    let owner = buyer(&app).await;
    sqlx::query("UPDATE event SET purchase_limit=1 WHERE id=$1")
        .bind(event())
        .execute(&app)
        .await
        .unwrap();
    let seats = free_seats(&app, 2).await;
    let old = hold(&app, &owner, &seats[..1]).await;
    let err = booking::create(&app, &owner, event(), &seats[1..])
        .await
        .unwrap_err();
    assert_eq!(err.code(), ErrorCode::Limit);
    due_in(&pool, old, -1).await;
    hold(&app, &owner, &seats[1..]).await;
    assert_eq!(status(&app, old).await, "EXPIRED");
    assert_eq!(quota(&app, &owner).await, (1, 0));
    consistent(&app).await;
}

#[sqlx::test]
async fn sweeper_expires_in_batches_and_skips_live_holds(pool: PgPool) {
    let app = common::seeded(&pool).await;
    let seats = free_seats(&app, 4).await;
    let mut ids = Vec::new();
    for seat in &seats {
        let who = buyer(&app).await;
        ids.push(hold(&app, &who, std::slice::from_ref(seat)).await);
    }
    for id in &ids[..3] {
        due_in(&pool, *id, -1).await;
    }
    assert_eq!(sweep(&app, 2).await.unwrap(), 2);
    assert_eq!(sweep(&app, 2).await.unwrap(), 1);
    assert_eq!(sweep(&app, 2).await.unwrap(), 0);
    assert_eq!(status(&app, ids[3]).await, "HELD");
    assert_eq!(seat(&app, &seats[0]).await, ("AVAILABLE".into(), None, 2));
    consistent(&app).await;
}

/// The confirmation starts while the hold is live, then waits on the reservation row; the deadline
/// passes before it gets the lock, so the DB clock after locking decides: 410.
#[sqlx::test]
async fn confirm_that_locks_after_the_deadline_is_gone(pool: PgPool) {
    let app = common::seeded(&pool).await;
    let owner = buyer(&app).await;
    let id = hold(&app, &owner, &free_seats(&app, 1).await).await;
    let mut gate = pool.begin().await.unwrap();
    sqlx::query("SELECT id FROM reservation WHERE id=$1 FOR UPDATE")
        .bind(id)
        .execute(&mut *gate)
        .await
        .unwrap();
    let confirm = tokio::spawn({
        let (app, owner) = (app.clone(), AccessSession(owner.0.clone()));
        async move { booking::confirm(&app, &owner, id, "late_confirm_key_01").await }
    });
    let deadline = tokio::time::Instant::now() + Duration::from_secs(10);
    while sqlx::query_scalar::<_, i64>("SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND wait_event_type='Lock' AND query LIKE 'SELECT status FROM reservation%'")
        .fetch_one(&pool).await.unwrap() == 0
    {
        assert!(tokio::time::Instant::now() < deadline, "confirm never waited");
        tokio::time::sleep(Duration::from_millis(5)).await;
    }
    sqlx::query("UPDATE reservation SET expires_at=clock_timestamp() WHERE id=$1")
        .bind(id)
        .execute(&mut *gate)
        .await
        .unwrap();
    gate.commit().await.unwrap();
    let err = confirm.await.unwrap().unwrap_err();
    assert_eq!(err.code(), ErrorCode::ReservationExpired);
    assert_eq!(sweep(&app, 100).await.unwrap(), 1);
    assert_eq!(quota(&app, &owner).await, (0, 0));
    consistent(&app).await;
}

#[derive(Clone, Copy, Debug)]
enum Race {
    Confirm,
    Release,
    Reclaim,
}

/// Each round races one action against a sweeper around the deadline. Any interleaving is fine as long
/// as the outcome is exclusive and the stored state stays consistent.
#[sqlx::test]
async fn sweeper_races_confirm_release_and_reclaim(pool: PgPool) {
    let app = common::seeded(&pool).await;
    for round in 0..15 {
        let race = [Race::Confirm, Race::Release, Race::Reclaim][round % 3];
        let (owner, next) = (buyer(&app).await, buyer(&app).await);
        let seats = free_seats(&app, 2).await;
        let id = hold(&app, &owner, &seats).await;
        due_in(&pool, id, (round as i64 / 3) * 10).await; // 0..40 ms from now
        let sweeper = {
            let app = app.clone();
            async move {
                let mut n = 0;
                for _ in 0..30 {
                    n += sweep(&app, 100).await.unwrap();
                    tokio::time::sleep(Duration::from_millis(2)).await;
                }
                n
            }
        };
        let action = async {
            tokio::time::sleep(Duration::from_millis(round as u64 % 4 * 5)).await;
            match race {
                Race::Confirm => {
                    booking::confirm(&app, &owner, id, &format!("race_confirm_key_{round:02}"))
                        .await
                        .map(|_| ())
                }
                Race::Release => booking::release(&app, &owner, id).await.map(|_| ()),
                Race::Reclaim => booking::create(&app, &next, event(), &seats[..1])
                    .await
                    .map(|_| ()),
            }
        };
        let (expired, result) = tokio::join!(sweeper, action);
        let end = status(&app, id).await;
        match (race, &result) {
            (Race::Confirm, Ok(())) => assert_eq!((end.as_str(), expired), ("CONFIRMED", 0)),
            (Race::Release, Ok(())) => assert_eq!((end.as_str(), expired), ("RELEASED", 0)),
            // Inline reclaim (sweeper finds nothing) or the sweeper first, then an ordinary hold.
            (Race::Reclaim, Ok(())) => assert_eq!(end, "EXPIRED"),
            (_, Err(e)) => {
                // Lost to the deadline or to the sweeper's locks; the sweeper finished the job.
                let code = e.code();
                assert!(
                    matches!(
                        code,
                        ErrorCode::ReservationExpired
                            | ErrorCode::QuotaBusy
                            | ErrorCode::SeatUnavailable
                    ),
                    "round {round} {race:?}: {code:?}"
                );
                assert_eq!(
                    (end.as_str(), expired),
                    ("EXPIRED", 1),
                    "round {round} {race:?}"
                );
            }
        }
        if let Race::Reclaim = race
            && result.is_err()
        {
            hold(&app, &next, &seats[..1]).await; // retry after the sweep must win the seat
        }
        assert_eq!(quota(&app, &owner).await.0, 0, "round {round} {race:?}");
        consistent(&app).await;
    }
    assert_eq!(sweep(&app, 100).await.unwrap(), 0);
    consistent(&app).await;
}
