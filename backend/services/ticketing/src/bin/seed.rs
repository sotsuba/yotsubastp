//! `seed`: loads the dev/demo dataset (dev and demo only; never part of a production deploy).
//! Env: `DATABASE_URL` + `DATABASE_PASSWORD_FILE` of `ticketing_app`; `SEED_DIR` (default
//! `services/ticketing/seed`) and `SEED_FIXTURES_DIR` (default `../contracts/fixtures`), both relative to
//! `backend/`. Migrations must already be applied (`ticketing migrate`).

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

fn dir(var: &str, default: &str) -> PathBuf {
    PathBuf::from(std::env::var(var).unwrap_or_else(|_| default.to_owned()))
}

async fn run() -> Result<(), ticketing::seed::Error> {
    let seeds = ticketing::seed::load(
        &dir("SEED_DIR", "services/ticketing/seed"),
        &dir("SEED_FIXTURES_DIR", "../contracts/fixtures"),
    )?;

    let options = platform::db::connect_options_from_env()?;
    let mut conn = sqlx::PgConnection::connect_with(&options).await?;
    let started = Instant::now();
    let summary = ticketing::seed::run(&mut conn, &seeds).await?;
    conn.close().await?;
    println!(
        "seed: {} layout(s) and {} event(s) created in {:?}",
        summary.layouts,
        summary.events,
        started.elapsed()
    );
    Ok(())
}
