use crate::{
    auth::{Claims, SessionAuth, TEST_KEY},
    identity::tests::{PHONE, counts, futures_join, setup, sign_in},
};
use axum::{
    Router,
    body::Body,
    extract::ConnectInfo,
    http::{Request, StatusCode, header},
};
use http_body_util::BodyExt;
use serde_json::{Value, json};
use sqlx::PgPool;
use tower::ServiceExt;
use uuid::Uuid;

const OTHER: &str = "+16505550199";

/// A signed-in account; `admin` rows are granted by the owner pool, as ops would.
async fn token(pool: &PgPool, admin: bool) -> String {
    let (id, session) = (Uuid::now_v7(), Uuid::now_v7());
    sqlx::query("INSERT INTO account(id,phone_verified) VALUES($1,true)")
        .bind(id)
        .execute(pool)
        .await
        .unwrap();
    sqlx::query(
        "INSERT INTO session(id,account_id,refresh_hash,device_label) VALUES($1,$2,$3,'t')",
    )
    .bind(session)
    .bind(id)
    .bind([session.as_bytes().as_slice(), session.as_bytes().as_slice()].concat())
    .execute(pool)
    .await
    .unwrap();
    if admin {
        sqlx::query("INSERT INTO account_role(account_id,role) VALUES($1,'ADMIN')")
            .bind(id)
            .execute(pool)
            .await
            .unwrap();
    }
    SessionAuth::new(TEST_KEY.as_bytes(), false, false)
        .unwrap()
        .sign(&Claims::new(id, session, true))
        .unwrap()
}

async fn call(
    app: &Router,
    token: &str,
    method: &str,
    if_match: Option<&str>,
    body: Option<Value>,
) -> (StatusCode, Value, Option<String>) {
    let mut req = Request::builder()
        .method(method)
        .uri("/admin/v1/pilot-allowlist")
        .extension(ConnectInfo(
            "127.0.0.4:1234".parse::<std::net::SocketAddr>().unwrap(),
        ))
        .header(header::AUTHORIZATION, format!("Bearer {token}"))
        .header(header::CONTENT_TYPE, "application/json");
    if let Some(v) = if_match {
        req = req.header(header::IF_MATCH, v);
    }
    let r = app
        .clone()
        .oneshot(
            req.body(Body::from(body.map(|b| b.to_string()).unwrap_or_default()))
                .unwrap(),
        )
        .await
        .unwrap();
    assert_eq!(r.headers()[header::CACHE_CONTROL], "no-store");
    let etag = r
        .headers()
        .get(header::ETAG)
        .map(|v| v.to_str().unwrap().to_owned());
    let status = r.status();
    let bytes = r.into_body().collect().await.unwrap().to_bytes();
    (
        status,
        serde_json::from_slice(&bytes).unwrap_or(Value::Null),
        etag,
    )
}

#[sqlx::test(migrator = "crate::MIGRATOR")]
async fn admin_opens_and_closes_the_real_exchange(pool: PgPool) {
    let (app, _f, _) = setup(&pool, &[]).await;
    let admin = token(&pool, true).await;
    // Deny by default until configured.
    let (status, body, etag) = call(&app, &admin, "GET", None, None).await;
    assert_eq!(
        (status, body["count"].clone(), etag.as_deref()),
        (StatusCode::OK, json!(0), Some("\"0\""))
    );
    assert_eq!(
        sign_in(&app, "user-1", PHONE).await.0,
        StatusCode::FORBIDDEN
    );

    let (status, body, etag) = call(
        &app,
        &admin,
        "PATCH",
        Some("\"0\""),
        Some(json!({"add": [PHONE]})),
    )
    .await;
    assert_eq!(status, StatusCode::OK, "{body}");
    assert_eq!(
        (body["version"].clone(), etag.as_deref()),
        (json!(1), Some("\"1\""))
    );
    // Allowed and denied phone through POST /auth/session.
    assert_eq!(sign_in(&app, "user-1", PHONE).await.0, StatusCode::CREATED);
    let (status, denied) = sign_in(&app, "user-2", OTHER).await;
    assert_eq!(
        (status, &denied["code"]),
        (StatusCode::FORBIDDEN, &json!("ACCOUNT_NOT_ALLOWED"))
    );

    // Removal closes new exchanges; the audit log never holds a full number.
    let (status, _, _) = call(
        &app,
        &admin,
        "PATCH",
        Some("\"1\""),
        Some(json!({"remove": [PHONE]})),
    )
    .await;
    assert_eq!(status, StatusCode::OK);
    let (status, denied) = sign_in(&app, "user-1", PHONE).await;
    assert_eq!(
        (status, &denied["code"]),
        (StatusCode::FORBIDDEN, &json!("ACCOUNT_NOT_ALLOWED"))
    );
    assert_eq!(counts(&pool).await.0, 2, "admin and the one buyer account");
    let rows: Vec<(String, String, Value, Value)> = sqlx::query_as(
        "SELECT action,target,before,after FROM audit_entry WHERE action='allowlist.update' ORDER BY id",
    )
    .fetch_all(&pool)
    .await
    .unwrap();
    assert_eq!(rows.len(), 2);
    assert_eq!(rows[0].2, json!({"version": 0, "phones": []}));
    assert_eq!(rows[0].3, json!({"version": 1, "phones": ["+••••••••123"]}));
    assert!(!serde_json::to_string(&rows).unwrap().contains(&PHONE[1..]));
}

#[sqlx::test(migrator = "crate::MIGRATOR")]
async fn writes_need_the_role_a_current_version_and_valid_numbers(pool: PgPool) {
    let (app, _f, _) = setup(&pool, &[]).await;
    let (admin, buyer) = (token(&pool, true).await, token(&pool, false).await);
    let add = Some(json!({"add": [PHONE]}));
    for method in ["GET", "PATCH"] {
        let (status, body, _) = call(&app, &buyer, method, Some("\"0\""), add.clone()).await;
        assert_eq!(
            (status, &body["code"]),
            (StatusCode::FORBIDDEN, &json!("FORBIDDEN"))
        );
    }
    let (status, body, _) = call(&app, &admin, "PATCH", None, add.clone()).await;
    assert_eq!(
        (status, &body["code"]),
        (
            StatusCode::PRECONDITION_REQUIRED,
            &json!("PRECONDITION_REQUIRED")
        )
    );
    for bad in ["*", "W/\"0\"", "0", "\"x\""] {
        assert_eq!(
            call(&app, &admin, "PATCH", Some(bad), add.clone()).await.0,
            StatusCode::BAD_REQUEST,
            "{bad}"
        );
    }
    for body in [
        json!({"add": ["0123456789"]}),
        json!({"add": ["+12"]}),
        json!({"add": ["+1650555012x"]}),
        json!({"add": [PHONE], "remove": [PHONE]}),
        json!({"extra": 1}),
        json!({"add": vec![OTHER; 51]}),
    ] {
        let (status, _, _) = call(&app, &admin, "PATCH", Some("\"0\""), Some(body.clone())).await;
        assert_eq!(status, StatusCode::BAD_REQUEST, "{body}");
    }
    // Stale version: nothing changes and the answer names the current one.
    assert_eq!(
        call(&app, &admin, "PATCH", Some("\"0\""), add.clone())
            .await
            .0,
        StatusCode::OK
    );
    let (status, body, _) = call(
        &app,
        &admin,
        "PATCH",
        Some("\"0\""),
        Some(json!({"add": [OTHER]})),
    )
    .await;
    assert_eq!(
        (status, &body["code"]),
        (
            StatusCode::PRECONDITION_FAILED,
            &json!("PRECONDITION_FAILED")
        )
    );
    assert_eq!(body["details"]["currentVersion"], 1);
    // A request that changes nothing keeps the version and writes no audit entry.
    let (status, body, _) = call(&app, &admin, "PATCH", Some("\"1\""), add).await;
    assert_eq!((status, &body["version"]), (StatusCode::OK, &json!(1)));
    let (version, phones, audits): (i64, i64, i64) = sqlx::query_as(
        "SELECT (SELECT version FROM pilot_allowlist_config),(SELECT count(*) FROM pilot_phone_allowlist),(SELECT count(*) FROM audit_entry WHERE action='allowlist.update')",
    )
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!((version, phones, audits), (1, 1, 1));
}

#[sqlx::test(migrator = "crate::MIGRATOR")]
async fn concurrent_writers_with_one_version_have_one_winner(pool: PgPool) {
    let (app, _f, _) = setup(&pool, &[]).await;
    let admin = token(&pool, true).await;
    let writers: Vec<_> = (0..6)
        .map(|i| {
            let (app, admin) = (app.clone(), admin.clone());
            async move {
                let phone = format!("+1650555020{i}");
                let (status, body, _) = call(
                    &app,
                    &admin,
                    "PATCH",
                    Some("\"0\""),
                    Some(json!({"add": [phone]})),
                )
                .await;
                (status, body)
            }
        })
        .collect();
    let results = futures_join(writers).await;
    assert_eq!(results.iter().filter(|r| r.0 == StatusCode::OK).count(), 1);
    assert!(
        results
            .iter()
            .all(|r| r.0 == StatusCode::OK || r.0 == StatusCode::PRECONDITION_FAILED)
    );
    let (version, phones, audits): (i64, i64, i64) = sqlx::query_as(
        "SELECT (SELECT version FROM pilot_allowlist_config),(SELECT count(*) FROM pilot_phone_allowlist),(SELECT count(*) FROM audit_entry)",
    )
    .fetch_one(&pool)
    .await
    .unwrap();
    assert_eq!((version, phones, audits), (1, 1, 1));
}
