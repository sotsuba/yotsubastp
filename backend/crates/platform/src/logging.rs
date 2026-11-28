//! `tracing` subscriber setup. Filter from `RUST_LOG` (default `info`).
//!
//! JSON lines carry the event's fields at the top level and the current span's fields under `span`, so
//! every line logged while serving a request has `span.request_id` (see [`crate::http`]).

use crate::config::LogFormat;
use tracing::Subscriber;
use tracing_subscriber::EnvFilter;
use tracing_subscriber::fmt::MakeWriter;

/// Installs the global subscriber. Call once, at startup.
pub fn init(format: LogFormat) {
    let filter = EnvFilter::try_from_default_env().unwrap_or_else(|_| EnvFilter::new("info"));
    match format {
        LogFormat::Json => {
            tracing::subscriber::set_global_default(json(filter, std::io::stdout))
                .expect("logging is initialised once");
            std::panic::set_hook(Box::new(log_panic));
        }
        LogFormat::Text => tracing_subscriber::fmt().with_env_filter(filter).init(),
    }
}

/// Panics become one JSON line with their location. The payload is left out: it may hold request data.
fn log_panic(info: &std::panic::PanicHookInfo<'_>) {
    let location = info.location().map(ToString::to_string);
    tracing::error!(location, "panic");
}

/// The JSON subscriber, writing to `writer` (tests capture it).
pub fn json<W>(filter: EnvFilter, writer: W) -> impl Subscriber + Send + Sync
where
    W: for<'a> MakeWriter<'a> + Send + Sync + 'static,
{
    tracing_subscriber::fmt()
        .with_env_filter(filter)
        .with_writer(writer)
        .json()
        .flatten_event(true)
        .with_current_span(true)
        .with_span_list(false)
        .finish()
}
