//! Pilot allowlist administration (T4.1b.1d). `POST /auth/session` admits only phones in
//! `pilot_phone_allowlist`; this is the audited, versioned way to change it. An empty list is closed.
//! The version is the ETag: `PATCH` needs `If-Match`, and of two writers holding the same version the
//! second waits on the config row and then gets 412. Full numbers are accepted but never returned or audited.
use crate::{admin, auth::AccessSession, auth::SessionAuth, me::mask};
use axum::{
    Extension, Json,
    extract::State,
    http::{HeaderMap, HeaderName, HeaderValue, header},
    response::{IntoResponse, Response},
};
use platform::{
    error::ErrorCode,
    http::{ApiError, RequestId},
};
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value, json};
use sqlx::{PgPool, Postgres, Transaction};

const MAX_PER_REQUEST: usize = 50;
const MAX_TOTAL: usize = 500;

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct Allowlist {
    version: i64,
    count: usize,
    phones_masked: Vec<String>,
}

async fn load(tx: &mut Transaction<'_, Postgres>) -> Result<(i64, Vec<String>), ApiError> {
    let version = sqlx::query_scalar("SELECT version FROM pilot_allowlist_config")
        .fetch_one(&mut **tx)
        .await?;
    let phones = sqlx::query_scalar("SELECT phone FROM pilot_phone_allowlist ORDER BY phone")
        .fetch_all(&mut **tx)
        .await?;
    Ok((version, phones))
}

fn view(version: i64, phones: &[String]) -> Value {
    json!({ "version": version, "phones": phones.iter().map(|p| mask(p)).collect::<Vec<_>>() })
}

fn reply(version: i64, phones: &[String]) -> Result<Response, ApiError> {
    let etag = HeaderValue::from_str(&format!("\"{version}\"")).map_err(ApiError::internal)?;
    Ok((
        [
            (header::CACHE_CONTROL, HeaderValue::from_static("no-store")),
            (header::ETAG, etag),
        ],
        Json(Allowlist {
            version,
            count: phones.len(),
            phones_masked: phones.iter().map(|p| mask(p)).collect(),
        }),
    )
        .into_response())
}

pub(crate) async fn read(
    State((pool, _)): State<(PgPool, SessionAuth)>,
    access: AccessSession,
) -> Result<Response, ApiError> {
    let (mut tx, _) = admin::begin(&pool, &access).await?;
    let (version, phones) = load(&mut tx).await?;
    tx.commit().await?;
    reply(version, &phones)
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub(crate) struct Patch {
    #[serde(default)]
    add: Vec<String>,
    #[serde(default)]
    remove: Vec<String>,
}

fn e164(field: &str, list: &[String]) -> Result<(), ApiError> {
    if list.len() > MAX_PER_REQUEST {
        return Err(ApiError::invalid_field(
            field,
            "at most 50 numbers per request",
        ));
    }
    let ok = |p: &String| {
        (9..=16).contains(&p.len())
            && p.starts_with('+')
            && !p[1..].starts_with('0')
            && p[1..].bytes().all(|b| b.is_ascii_digit())
    };
    if list.iter().all(ok) {
        Ok(())
    } else {
        Err(ApiError::invalid_field(
            field,
            "use E.164 numbers such as +84912345678",
        ))
    }
}

/// `If-Match: "<version>"` only; weak validators and `*` are refused so a blind overwrite cannot happen.
fn expected(headers: &HeaderMap) -> Result<i64, ApiError> {
    let raw = headers
        .get(HeaderName::from_static("if-match"))
        .ok_or_else(|| ApiError::new(ErrorCode::PreconditionRequired))?;
    raw.to_str()
        .ok()
        .and_then(|v| v.strip_prefix('"')?.strip_suffix('"')?.parse().ok())
        .ok_or_else(|| {
            ApiError::invalid_field("If-Match", "send the quoted ETag from the last read")
        })
}

pub(crate) async fn update(
    State((pool, _)): State<(PgPool, SessionAuth)>,
    access: AccessSession,
    Extension(request_id): Extension<RequestId>,
    headers: HeaderMap,
    Json(patch): Json<Patch>,
) -> Result<Response, ApiError> {
    let want = expected(&headers)?;
    e164("add", &patch.add)?;
    e164("remove", &patch.remove)?;
    if patch.add.iter().any(|p| patch.remove.contains(p)) {
        return Err(ApiError::invalid_field(
            "remove",
            "a number cannot be added and removed at once",
        ));
    }
    let (mut tx, actor) = admin::begin(&pool, &access).await?;
    // Serializes writers: the loser of a race waits here, then sees the bumped version.
    let current: i64 = sqlx::query_scalar("SELECT version FROM pilot_allowlist_config FOR UPDATE")
        .fetch_one(&mut *tx)
        .await?;
    if current != want {
        let mut details = Map::new();
        details.insert("currentVersion".into(), json!(current));
        return Err(ApiError::new(ErrorCode::PreconditionFailed).with_details(details));
    }
    let (_, before) = load(&mut tx).await?;
    sqlx::query("INSERT INTO pilot_phone_allowlist(phone) SELECT * FROM unnest($1::text[]) ON CONFLICT DO NOTHING")
        .bind(&patch.add)
        .execute(&mut *tx)
        .await?;
    sqlx::query("DELETE FROM pilot_phone_allowlist WHERE phone = ANY($1)")
        .bind(&patch.remove)
        .execute(&mut *tx)
        .await?;
    let (_, after) = load(&mut tx).await?;
    if after.len() > MAX_TOTAL {
        return Err(ApiError::invalid_field(
            "add",
            "the allowlist is limited to 500 numbers",
        ));
    }
    let mut version = current;
    if before != after {
        version += 1;
        sqlx::query("UPDATE pilot_allowlist_config SET version=$1")
            .bind(version)
            .execute(&mut *tx)
            .await?;
        admin::audit(
            &mut tx,
            actor,
            &request_id,
            "allowlist.update",
            "pilot-allowlist",
            &view(current, &before),
            &view(version, &after),
        )
        .await?;
    }
    tx.commit().await?;
    reply(version, &after)
}

#[cfg(test)]
#[path = "allowlist_tests.rs"]
mod tests;
