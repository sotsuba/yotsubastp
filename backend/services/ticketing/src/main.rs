use platform::config::Config;
use std::process::ExitCode;

#[tokio::main]
async fn main() -> ExitCode {
    let config = match Config::from_env() {
        Ok(c) => c,
        Err(e) => {
            // Logging is configured from the same config, so this goes to stderr directly.
            eprintln!("ticketing: invalid configuration: {e}");
            return ExitCode::FAILURE;
        }
    };
    match std::env::args().nth(1).as_deref() {
        None => {}
        Some("healthcheck") => {
            return match platform::health::probe(config.bind_addr.port()).await {
                Ok(()) => ExitCode::SUCCESS,
                Err(e) => {
                    eprintln!("ticketing: unhealthy: {e}");
                    ExitCode::FAILURE
                }
            };
        }
        Some("migrate") => {
            platform::logging::init(config.log_format);
            return match migrate().await {
                Ok(()) => ExitCode::SUCCESS,
                Err(e) => {
                    tracing::error!(error = %e, "migration failed");
                    ExitCode::FAILURE
                }
            };
        }
        Some(other) => {
            eprintln!(
                "ticketing: unknown command `{other}` (expected none, `healthcheck` or `migrate`)"
            );
            return ExitCode::FAILURE;
        }
    }
    platform::logging::init(config.log_format);

    let listener = match tokio::net::TcpListener::bind(config.bind_addr).await {
        Ok(l) => l,
        Err(e) => {
            tracing::error!(addr = %config.bind_addr, error = %e, "cannot bind");
            return ExitCode::FAILURE;
        }
    };
    tracing::info!(addr = %config.bind_addr, version = env!("CARGO_PKG_VERSION"), "listening");

    // Lazy: the server starts (and `/health` answers) while PostgreSQL is still coming up; requests that
    // need the database fail with 500 until it is reachable.
    let pool = match platform::db::connect_options_from_env() {
        Ok(options) => sqlx::postgres::PgPoolOptions::new()
            .max_connections(10)
            .acquire_timeout(std::time::Duration::from_secs(3))
            .connect_lazy_with(options),
        Err(e) => {
            tracing::error!(error = %e, "invalid database configuration");
            return ExitCode::FAILURE;
        }
    };

    if let Err(e) = axum::serve(listener, ticketing::router(pool))
        .with_graceful_shutdown(ticketing::shutdown_signal())
        .await
    {
        tracing::error!(error = %e, "server error");
        return ExitCode::FAILURE;
    }
    tracing::info!("stopped");
    ExitCode::SUCCESS
}

/// Applies pending migrations as the migrator role (`ticketing_owner`), then exits. Run as a one-shot step
/// before the service starts; the service itself never runs DDL (threat model B8).
async fn migrate() -> Result<(), Box<dyn std::error::Error>> {
    use sqlx::Connection;
    let options = platform::db::connect_options_from_env()?;
    let mut conn = sqlx::PgConnection::connect_with(&options).await?;
    ticketing::MIGRATOR.run(&mut conn).await?;
    tracing::info!(
        latest = ticketing::MIGRATOR.iter().map(|m| m.version).max(),
        "migrations applied"
    );
    conn.close().await?;
    Ok(())
}
