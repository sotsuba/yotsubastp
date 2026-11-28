//! `seed`: loads the dev/demo dataset (dev and demo only; never part of a production deploy).
//! Env: `DATABASE_URL` + `DATABASE_PASSWORD_FILE` of `ticketing_app`, `SEED_FIXTURES_DIR` (default
//! `../contracts/fixtures`, i.e. run from `backend/`). Migrations must already be applied (`ticketing migrate`).

use sqlx::Connection;
use std::path::PathBuf;
use std::process::ExitCode;
use std::time::Instant;

#[tokio::main]
async fn main() -> ExitCode {
    match run().await {
        Ok(()) => ExitCode::SUCCESS,
        Err(e) => {
            eprintln!("seed: {e}");
            ExitCode::FAILURE
        }
    }
}

async fn run() -> Result<(), ticketing::seed::Error> {
    let dir =
        std::env::var("SEED_FIXTURES_DIR").unwrap_or_else(|_| "../contracts/fixtures".to_owned());
    let path = PathBuf::from(dir).join("sky-arena.layout.json");
    let layout = std::fs::read_to_string(&path).map_err(|e| format!("{}: {e}", path.display()))?;
    let layout = serde_json::from_str(&layout)?;

    let options = platform::db::connect_options_from_env()?;
    let mut conn = sqlx::PgConnection::connect_with(&options).await?;
    let started = Instant::now();
    let summary = ticketing::seed::run(&mut conn, &layout).await?;
    conn.close().await?;
    println!(
        "seed: {} layout(s) and {} event(s) created in {:?}",
        summary.layouts,
        summary.events,
        started.elapsed()
    );
    Ok(())
}
