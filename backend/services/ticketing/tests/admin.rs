//! T4.4.1: `/admin/v1` requires the ADMIN role checked in the write transaction, and each change commits
//! exactly one audit entry with it.
mod common;
use axum::{
    Router,
    body::Body,
    extract::ConnectInfo,
    http::{Request, StatusCode, header},
};
use http_body_util::BodyExt;
use platform::{id::typeid, metrics::Metrics};
use serde_json::{Value, json};
use sqlx::PgPool;
use ticketing::auth::{Claims, SessionAuth, TEST_KEY};
use tower::ServiceExt;
use uuid::Uuid;

struct Account {
    id: Uuid,
    session: Uuid,
    token: String,
    app: Router,
}
impl Account {
    /// `pool` acts as `ticketing_app`; `owner` (the test superuser) bootstraps the first admin, as ops would.
    async fn new(pool: &PgPool, owner: &PgPool, admin: bool) -> Self {
        let (id, session) = (Uuid::now_v7(), Uuid::now_v7());
        sqlx::query("INSERT INTO account(id,phone_verified) VALUES($1,true)")
            .bind(id)
            .execute(pool)
            .await
            .unwrap();
        sqlx::query("INSERT INTO session(id,account_id,refresh_hash,device_label) VALUES($1,$2,$3,'admin test')")
            .bind(session).bind(id).bind([session.as_bytes().as_slice(), session.as_bytes().as_slice()].concat())
            .execute(pool).await.unwrap();
        if admin {
            sqlx::query("INSERT INTO account_role(account_id,role) VALUES($1,'ADMIN')")
                .bind(id)
                .execute(owner)
                .await
                .unwrap();
        }
        let auth = SessionAuth::new(TEST_KEY.as_bytes(), true, false).unwrap();
        let token = auth.sign(&Claims::new(id, session, true)).unwrap();
        let app = ticketing::router_with_auth(pool.clone(), Metrics::new(), Some(auth));
        Self {
            id,
            session,
            token,
            app,
        }
    }
    fn acc(&self) -> String {
        typeid("acc", self.id.as_u128())
    }
    async fn send(&self, method: &str, path: &str) -> (StatusCode, Value) {
        let request = Request::builder()
            .method(method)
            .uri(path)
            .extension(ConnectInfo(
                "127.0.0.3:1234".parse::<std::net::SocketAddr>().unwrap(),
            ))
            .header(header::AUTHORIZATION, format!("Bearer {}", self.token))
            .body(Body::empty())
            .unwrap();
        let r = self.app.clone().oneshot(request).await.unwrap();
        assert_eq!(r.headers()[header::CACHE_CONTROL], "no-store", "{path}");
        let status = r.status();
        let bytes = r.into_body().collect().await.unwrap().to_bytes();
        (status, serde_json::from_slice(&bytes).unwrap())
    }
    async fn role(&self, method: &str, target: &Account) -> (StatusCode, Value) {
        self.send(
            method,
            &format!("/admin/v1/accounts/{}/roles/ADMIN", target.acc()),
        )
        .await
    }
}

async fn entries(pool: &PgPool) -> i64 {
    sqlx::query_scalar("SELECT count(*) FROM audit_entry")
        .fetch_one(pool)
        .await
        .unwrap()
}

#[sqlx::test]
async fn a_buyer_is_forbidden_and_changes_nothing(owner: PgPool) {
    let pool = common::app_pool(&owner).await;
    let buyer = Account::new(&pool, &owner, false).await;
    let (status, body) = buyer.role("PUT", &buyer).await;
    assert_eq!(
        (status, body["code"].as_str()),
        (StatusCode::FORBIDDEN, Some("FORBIDDEN"))
    );
    common::assert_valid("Error", &body);
    assert_eq!(
        buyer.send("GET", "/admin/v1/audit").await.0,
        StatusCode::FORBIDDEN
    );
    let roles: i64 = sqlx::query_scalar("SELECT count(*) FROM account_role")
        .fetch_one(&pool)
        .await
        .unwrap();
    assert_eq!((roles, entries(&pool).await), (0, 0));

    let anonymous = Request::get("/admin/v1/audit")
        .extension(ConnectInfo(
            "127.0.0.3:1234".parse::<std::net::SocketAddr>().unwrap(),
        ))
        .body(Body::empty())
        .unwrap();
    let r = buyer.app.clone().oneshot(anonymous).await.unwrap();
    assert_eq!(r.status(), StatusCode::UNAUTHORIZED);
}

#[sqlx::test]
async fn each_change_has_one_entry_and_a_no_op_has_none(owner: PgPool) {
    let pool = common::app_pool(&owner).await;
    let admin = Account::new(&pool, &owner, true).await;
    let other = Account::new(&pool, &owner, false).await;

    let (status, body) = admin.role("PUT", &other).await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(body, json!({"accountId": other.acc(), "roles": ["ADMIN"]}));
    assert_eq!(admin.role("PUT", &other).await.0, StatusCode::OK);
    assert_eq!(entries(&pool).await, 1, "a repeated grant changes nothing");

    // The new role is read from PostgreSQL, so the other account's existing token now works.
    let (status, page) = other.send("GET", "/admin/v1/audit").await;
    assert_eq!(status, StatusCode::OK);
    let entry = &page["items"][0];
    assert_eq!(entry["actorId"], admin.acc());
    assert_eq!(entry["action"], "role.grant");
    assert_eq!(entry["target"], other.acc());
    assert_eq!(
        (&entry["before"], &entry["after"]),
        (&json!({"roles": []}), &json!({"roles": ["ADMIN"]}))
    );
    assert_eq!(entry["requestId"].as_str().unwrap().len(), 26);

    let (status, body) = other.role("DELETE", &other).await;
    assert_eq!((status, &body["roles"]), (StatusCode::OK, &json!([])));
    assert_eq!(other.role("DELETE", &other).await.0, StatusCode::FORBIDDEN);
    assert_eq!(admin.role("DELETE", &other).await.0, StatusCode::OK);
    assert_eq!(entries(&pool).await, 2, "a repeated revoke changes nothing");

    // Newest first, paged by cursor.
    let (_, first) = admin.send("GET", "/admin/v1/audit?limit=1").await;
    assert_eq!(first["items"][0]["action"], "role.revoke");
    assert_eq!(first["items"][0]["actorId"], other.acc());
    let cursor = first["nextCursor"].as_str().unwrap();
    let (_, second) = admin
        .send("GET", &format!("/admin/v1/audit?limit=1&cursor={cursor}"))
        .await;
    assert_eq!(second["items"][0]["action"], "role.grant");
    assert_eq!(second["nextCursor"], Value::Null);
    assert_eq!(
        admin.send("GET", "/admin/v1/audit?limit=0").await.0,
        StatusCode::BAD_REQUEST
    );
}

#[sqlx::test]
async fn a_rolled_back_change_has_no_entry(owner: PgPool) {
    let pool = common::app_pool(&owner).await;
    let admin = Account::new(&pool, &owner, true).await;
    let other = Account::new(&pool, &owner, false).await;
    // Fail at commit, after both the role row and its audit entry were written.
    sqlx::raw_sql(
        "CREATE FUNCTION fail_commit() RETURNS trigger LANGUAGE plpgsql AS $$BEGIN RAISE EXCEPTION 'injected'; END$$;
         CREATE CONSTRAINT TRIGGER fail_commit AFTER INSERT ON audit_entry DEFERRABLE INITIALLY DEFERRED
         FOR EACH ROW EXECUTE FUNCTION fail_commit();",
    )
    .execute(&owner)
    .await
    .unwrap();
    assert_eq!(
        admin.role("PUT", &other).await.0,
        StatusCode::INTERNAL_SERVER_ERROR
    );
    let granted: bool =
        sqlx::query_scalar("SELECT EXISTS(SELECT 1 FROM account_role WHERE account_id=$1)")
            .bind(other.id)
            .fetch_one(&pool)
            .await
            .unwrap();
    assert!(!granted);
    assert_eq!(entries(&pool).await, 0);
}

#[sqlx::test]
async fn a_revoked_session_or_bad_target_writes_nothing(owner: PgPool) {
    let pool = common::app_pool(&owner).await;
    let admin = Account::new(&pool, &owner, true).await;
    let other = Account::new(&pool, &owner, false).await;
    assert_eq!(
        admin
            .send("PUT", "/admin/v1/accounts/nope/roles/ADMIN")
            .await
            .0,
        StatusCode::BAD_REQUEST
    );
    let path = format!("/admin/v1/accounts/{}/roles/OWNER", other.acc());
    assert_eq!(admin.send("PUT", &path).await.0, StatusCode::BAD_REQUEST);
    let missing = format!(
        "/admin/v1/accounts/{}/roles/ADMIN",
        typeid("acc", Uuid::now_v7().as_u128())
    );
    assert_eq!(admin.send("PUT", &missing).await.0, StatusCode::NOT_FOUND);

    sqlx::query("UPDATE session SET revoked_at=clock_timestamp() WHERE id=$1")
        .bind(admin.session)
        .execute(&pool)
        .await
        .unwrap();
    assert_eq!(admin.role("PUT", &other).await.0, StatusCode::UNAUTHORIZED);
    assert_eq!(entries(&pool).await, 0);
}

#[sqlx::test]
async fn concurrent_identical_grants_record_one_change(owner: PgPool) {
    let pool = common::app_pool(&owner).await;
    let admin = Account::new(&pool, &owner, true).await;
    let other = Account::new(&pool, &owner, false).await;
    let (a, b) = tokio::join!(admin.role("PUT", &other), admin.role("PUT", &other));
    assert_eq!((a.0, b.0), (StatusCode::OK, StatusCode::OK));
    assert_eq!(entries(&pool).await, 1);
}
