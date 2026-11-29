//! Control plane `/admin/v1` (T4.4.1). Every write opens [`begin`], which checks the session and the ADMIN
//! role inside the transaction, and records its change with [`audit`] before the same commit, so a
//! rolled-back change leaves no entry. Later admin writes (events, seats, prices, config) reuse both.
use crate::{allowlist, auth::AccessSession, auth::SessionAuth, session};
use axum::{
    Extension, Json, Router,
    extract::{Path, Query, State},
    http::header,
    middleware,
    response::{IntoResponse, Response},
    routing::{get, put},
};
use platform::{
    error::ErrorCode,
    http::{ApiError, RequestId},
    id::{parse_typeid, typeid},
};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use sqlx::{PgPool, Postgres, Transaction};
use uuid::Uuid;

const ROLES: [&str; 1] = ["ADMIN"];

fn account_id(raw: &str) -> Result<Uuid, ApiError> {
    parse_typeid("acc", raw)
        .map(Uuid::from_u128)
        .ok_or_else(|| ApiError::invalid_field("accountId", "must be an account TypeID"))
}

/// Session liveness, then the role. `FOR SHARE` keeps a concurrent revoke of the actor's role waiting until
/// this write commits, as `session::check` does for sign-out.
pub async fn begin(
    pool: &PgPool,
    access: &AccessSession,
) -> Result<(Transaction<'static, Postgres>, Uuid), ApiError> {
    let actor = Uuid::from_u128(
        parse_typeid("acc", &access.0.sub)
            .ok_or_else(|| ApiError::new(ErrorCode::Unauthenticated))?,
    );
    session::limit(pool, &format!("account:{actor}"), 30).await?;
    let mut tx = pool.begin().await?;
    session::check(&mut tx, &access.0).await?;
    sqlx::query_scalar::<_, i32>(
        "SELECT 1 FROM account_role WHERE account_id=$1 AND role='ADMIN' FOR SHARE",
    )
    .bind(actor)
    .fetch_optional(&mut *tx)
    .await?
    .ok_or_else(|| ApiError::new(ErrorCode::Forbidden))?;
    Ok((tx, actor))
}

/// Appends one entry in the caller's transaction. Call it only for an actual change (`before != after`).
pub async fn audit(
    tx: &mut Transaction<'_, Postgres>,
    actor: Uuid,
    request_id: &RequestId,
    action: &str,
    target: &str,
    before: &Value,
    after: &Value,
) -> Result<(), ApiError> {
    sqlx::query("INSERT INTO audit_entry(id,actor_id,action,target,before,after,request_id) VALUES($1,$2,$3,$4,$5::jsonb,$6::jsonb,$7)")
        .bind(Uuid::now_v7()).bind(actor).bind(action).bind(target)
        .bind(before.to_string()).bind(after.to_string()).bind(&request_id.0)
        .execute(&mut **tx).await?;
    Ok(())
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct Roles {
    account_id: String,
    roles: Vec<String>,
}

async fn roles(tx: &mut Transaction<'_, Postgres>, account: Uuid) -> Result<Vec<String>, ApiError> {
    Ok(
        sqlx::query_scalar("SELECT role FROM account_role WHERE account_id=$1 ORDER BY role")
            .bind(account)
            .fetch_all(&mut **tx)
            .await?,
    )
}

/// PUT grants and DELETE revokes. A request that changes nothing succeeds without an audit entry; of two
/// identical concurrent requests, the unique key lets exactly one change the row.
async fn set_role(
    pool: PgPool,
    access: AccessSession,
    request_id: RequestId,
    (raw_account, role): (String, String),
    grant: bool,
) -> Result<Response, ApiError> {
    let target = account_id(&raw_account)?;
    if !ROLES.contains(&role.as_str()) {
        return Err(ApiError::invalid_field("role", "must be ADMIN"));
    }
    let (mut tx, actor) = begin(&pool, &access).await?;
    sqlx::query_scalar::<_, i32>("SELECT 1 FROM account WHERE id=$1 AND status='ACTIVE' FOR SHARE")
        .bind(target)
        .fetch_optional(&mut *tx)
        .await?
        .ok_or_else(ApiError::not_found)?;
    let changed = if grant {
        sqlx::query(
            "INSERT INTO account_role(account_id,role) VALUES($1,$2) ON CONFLICT DO NOTHING",
        )
    } else {
        sqlx::query("DELETE FROM account_role WHERE account_id=$1 AND role=$2")
    }
    .bind(target)
    .bind(&role)
    .execute(&mut *tx)
    .await?
    .rows_affected()
        == 1;
    let after = roles(&mut tx, target).await?;
    if changed {
        let mut before = after.clone();
        if grant {
            before.retain(|r| *r != role);
        } else {
            before.push(role.clone());
            before.sort();
        }
        let action = if grant { "role.grant" } else { "role.revoke" };
        let target_id = typeid("acc", target.as_u128());
        audit(
            &mut tx,
            actor,
            &request_id,
            action,
            &target_id,
            &json!({ "roles": before }),
            &json!({ "roles": after }),
        )
        .await?;
    }
    tx.commit().await?;
    Ok(Json(Roles {
        account_id: typeid("acc", target.as_u128()),
        roles: after,
    })
    .into_response())
}

async fn grant(
    State((pool, _)): State<(PgPool, SessionAuth)>,
    access: AccessSession,
    Extension(request_id): Extension<RequestId>,
    Path(path): Path<(String, String)>,
) -> Result<Response, ApiError> {
    set_role(pool, access, request_id, path, true).await
}
async fn revoke(
    State((pool, _)): State<(PgPool, SessionAuth)>,
    access: AccessSession,
    Extension(request_id): Extension<RequestId>,
    Path(path): Path<(String, String)>,
) -> Result<Response, ApiError> {
    set_role(pool, access, request_id, path, false).await
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
struct AuditQuery {
    limit: Option<String>,
    cursor: Option<String>,
}
#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct Entry {
    audit_id: String,
    actor_id: String,
    action: String,
    target: String,
    before: Value,
    after: Value,
    request_id: String,
    at: String,
}
#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct AuditPage {
    items: Vec<Entry>,
    next_cursor: Option<String>,
}

/// Newest first. The cursor is the last entry's id (UUIDv7, so id order is insertion order).
async fn query(
    State((pool, _)): State<(PgPool, SessionAuth)>,
    access: AccessSession,
    Query(q): Query<AuditQuery>,
) -> Result<Response, ApiError> {
    let limit = match q.limit.as_deref() {
        None => 50,
        Some(raw) => raw
            .parse::<i64>()
            .ok()
            .filter(|n| (1..=100).contains(n))
            .ok_or_else(|| {
                ApiError::invalid_field("limit", "must be an integer between 1 and 100")
            })?,
    };
    let cursor = q
        .cursor
        .as_deref()
        .map(|raw| {
            parse_typeid("aud", raw)
                .map(Uuid::from_u128)
                .ok_or_else(|| {
                    ApiError::invalid_field("cursor", "must be a nextCursor from a previous page")
                })
        })
        .transpose()?;
    let (mut tx, _) = begin(&pool, &access).await?;
    type Row = (
        Uuid,
        Uuid,
        String,
        String,
        Option<String>,
        Option<String>,
        String,
        String,
    );
    let mut rows: Vec<Row> = sqlx::query_as("SELECT id,actor_id,action,target,before::text,after::text,request_id,to_char(at AT TIME ZONE 'UTC','YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"') FROM audit_entry WHERE $1::uuid IS NULL OR id<$1 ORDER BY id DESC LIMIT $2")
        .bind(cursor).bind(limit + 1).fetch_all(&mut *tx).await?;
    tx.commit().await?;
    let more = rows.len() as i64 > limit;
    rows.truncate(limit as usize);
    let json = |text: Option<String>| -> Result<Value, ApiError> {
        text.map_or(Ok(Value::Null), |t| {
            serde_json::from_str(&t).map_err(ApiError::internal)
        })
    };
    let mut items = Vec::with_capacity(rows.len());
    for (id, actor, action, target, before, after, request_id, at) in rows {
        items.push(Entry {
            audit_id: typeid("aud", id.as_u128()),
            actor_id: typeid("acc", actor.as_u128()),
            action,
            target,
            before: json(before)?,
            after: json(after)?,
            request_id,
            at,
        });
    }
    let next_cursor = more
        .then(|| items.last().map(|e| e.audit_id.clone()))
        .flatten();
    Ok((
        [(header::CACHE_CONTROL, "no-store")],
        Json(AuditPage { items, next_cursor }),
    )
        .into_response())
}

/// Private routes: the public tunnel hostname must not forward `/admin` (T4.5.1).
pub(crate) fn routes(pool: PgPool, auth: SessionAuth) -> Router<(PgPool, SessionAuth)> {
    Router::new()
        .route(
            "/admin/v1/accounts/{account_id}/roles/{role}",
            put(grant).delete(revoke),
        )
        .route("/admin/v1/audit", get(query))
        .route(
            "/admin/v1/pilot-allowlist",
            get(allowlist::read).patch(allowlist::update),
        )
        .route_layer(middleware::from_fn_with_state(
            (pool, auth),
            session::ip_limit,
        ))
}
