//! Background expiry worker (T4.3.1): runs in the `ticketing` process and resumes from overdue rows
//! after a restart, because the deadline lives in PostgreSQL. Buyers do not depend on it: a hold path
//! that meets an overdue seat reclaims it inline.
use sqlx::PgPool;
use std::time::Duration;
use ticketing_inventory::expiry;

const EVERY: Duration = Duration::from_secs(5);
const BATCH: i64 = 100;

/// Sweep forever; drains full batches back to back. A database outage is logged and retried.
pub async fn run(pool: PgPool) {
    let mut tick = tokio::time::interval(EVERY);
    tick.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Delay);
    loop {
        tick.tick().await;
        loop {
            match expiry::sweep(&pool, BATCH).await {
                Ok(0) => break,
                Ok(n) => {
                    tracing::info!(expired = n, "expired overdue holds");
                    // A short batch may still leave busy holds; they wait for the next tick.
                    if n < BATCH as u64 {
                        break;
                    }
                }
                Err(e) => {
                    tracing::warn!(error = ?e, "hold expiry sweep failed");
                    break;
                }
            }
        }
    }
}
