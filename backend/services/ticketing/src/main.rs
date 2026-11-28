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
    platform::logging::init(config.log_format);

    let listener = match tokio::net::TcpListener::bind(config.bind_addr).await {
        Ok(l) => l,
        Err(e) => {
            tracing::error!(addr = %config.bind_addr, error = %e, "cannot bind");
            return ExitCode::FAILURE;
        }
    };
    tracing::info!(addr = %config.bind_addr, version = env!("CARGO_PKG_VERSION"), "listening");

    if let Err(e) = axum::serve(listener, ticketing::router())
        .with_graceful_shutdown(ticketing::shutdown_signal())
        .await
    {
        tracing::error!(error = %e, "server error");
        return ExitCode::FAILURE;
    }
    tracing::info!("stopped");
    ExitCode::SUCCESS
}
