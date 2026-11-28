//! Prometheus metrics (text exposition): HTTP request count and latency per route, database pool size.
//!
//! Labels are bounded so a client cannot create series: `route` is the matched route template (or
//! `unmatched`), `method` is one of the standard methods (or `OTHER`), `status` is the response code.
//! No path parameters, query strings, bodies or ids ever become label values (threat model B9).

use prometheus_client::collector::Collector;
use prometheus_client::encoding::{DescriptorEncoder, EncodeLabelSet, EncodeMetric};
use prometheus_client::metrics::counter::Counter;
use prometheus_client::metrics::family::Family;
use prometheus_client::metrics::gauge::ConstGauge;
use prometheus_client::metrics::histogram::{Histogram, exponential_buckets};
use prometheus_client::registry::{Registry, Unit};
use std::sync::{Arc, RwLock};
use std::time::Duration;

/// Content type of [`Metrics::render`]'s output.
pub const CONTENT_TYPE: &str = "application/openmetrics-text; version=1.0.0; charset=utf-8";

/// Route label for requests that matched no route (404 fallback, 405).
pub const UNMATCHED: &str = "unmatched";

#[derive(Clone, Debug, Hash, PartialEq, Eq, EncodeLabelSet)]
struct RequestLabels {
    method: &'static str,
    route: String,
    status: u16,
}

#[derive(Clone, Debug, Hash, PartialEq, Eq, EncodeLabelSet)]
struct RouteLabels {
    method: &'static str,
    route: String,
}

fn latency_histogram() -> Histogram {
    // 5 ms … ~10 s (the request timeout), doubling.
    Histogram::new(exponential_buckets(0.005, 2.0, 12))
}

/// The service's metrics. Cheap to clone; all clones share one registry.
#[derive(Clone, Debug)]
pub struct Metrics {
    registry: Arc<RwLock<Registry>>,
    requests: Family<RequestLabels, Counter>,
    latency: Family<RouteLabels, Histogram>,
}

impl Default for Metrics {
    fn default() -> Self {
        Self::new()
    }
}

impl Metrics {
    pub fn new() -> Self {
        let mut registry = Registry::default();
        let requests = Family::<RequestLabels, Counter>::default();
        registry.register(
            "http_requests",
            "HTTP requests answered, by method, route template and status",
            requests.clone(),
        );
        let latency =
            Family::<RouteLabels, Histogram>::new_with_constructor(latency_histogram as fn() -> _);
        registry.register_with_unit(
            "http_request_duration",
            "Time from receiving a request to returning its response headers",
            Unit::Seconds,
            latency.clone(),
        );
        Self {
            registry: Arc::new(RwLock::new(registry)),
            requests,
            latency,
        }
    }

    /// Reports the pool's open, idle and maximum connections on every scrape.
    pub fn register_pool(&self, pool: sqlx::PgPool) {
        self.registry
            .write()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .register_collector(Box::new(PoolCollector(pool)));
    }

    /// Records one answered request. `route` is the matched route template, or `None`.
    pub fn observe(
        &self,
        method: &axum::http::Method,
        route: Option<&str>,
        status: u16,
        elapsed: Duration,
    ) {
        let method = method_label(method);
        let route = route.unwrap_or(UNMATCHED).to_owned();
        self.latency
            .get_or_create(&RouteLabels {
                method,
                route: route.clone(),
            })
            .observe(elapsed.as_secs_f64());
        self.requests
            .get_or_create(&RequestLabels {
                method,
                route,
                status,
            })
            .inc();
    }

    /// The text exposition of every registered metric.
    pub fn render(&self) -> String {
        let mut out = String::new();
        let registry = self
            .registry
            .read()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        // Writing to a String cannot fail.
        let _ = prometheus_client::encoding::text::encode(&mut out, &registry);
        out
    }
}

fn method_label(method: &axum::http::Method) -> &'static str {
    use axum::http::Method;
    match *method {
        Method::GET => "GET",
        Method::HEAD => "HEAD",
        Method::POST => "POST",
        Method::PUT => "PUT",
        Method::PATCH => "PATCH",
        Method::DELETE => "DELETE",
        Method::OPTIONS => "OPTIONS",
        _ => "OTHER",
    }
}

#[derive(Debug)]
struct PoolCollector(sqlx::PgPool);

impl Collector for PoolCollector {
    fn encode(&self, mut encoder: DescriptorEncoder) -> Result<(), std::fmt::Error> {
        let pool = &self.0;
        let open = pool.size();
        let idle = u32::try_from(pool.num_idle()).unwrap_or(u32::MAX);
        let max = pool.options().get_max_connections();
        for (name, help, value) in [
            (
                "db_pool_connections",
                "Open connections in the database pool",
                open,
            ),
            (
                "db_pool_idle_connections",
                "Idle connections in the database pool",
                idle,
            ),
            (
                "db_pool_max_connections",
                "Maximum connections of the database pool",
                max,
            ),
        ] {
            let gauge = ConstGauge::new(i64::from(value));
            gauge.encode(encoder.encode_descriptor(name, help, None, gauge.metric_type())?)?;
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::http::Method;

    #[tokio::test]
    async fn renders_requests_latency_and_pool() {
        let metrics = Metrics::new();
        let pool = sqlx::postgres::PgPoolOptions::new()
            .max_connections(7)
            .connect_lazy("postgres://unused@127.0.0.1:1/unused")
            .unwrap();
        metrics.register_pool(pool);
        let ms = Duration::from_millis(3);
        metrics.observe(&Method::GET, Some("/events/{event_id}"), 200, ms);
        metrics.observe(&Method::GET, Some("/events/{event_id}"), 200, ms);
        metrics.observe(&Method::from_bytes(b"BREW").unwrap(), None, 405, ms);

        let text = metrics.render();
        for line in [
            r#"http_requests_total{method="GET",route="/events/{event_id}",status="200"} 2"#,
            r#"http_requests_total{method="OTHER",route="unmatched",status="405"} 1"#,
            r#"http_request_duration_seconds_count{method="GET",route="/events/{event_id}"} 2"#,
            r#"http_request_duration_seconds_bucket{le="0.005",method="GET",route="/events/{event_id}"} 2"#,
            "db_pool_connections 0",
            "db_pool_idle_connections 0",
            "db_pool_max_connections 7",
        ] {
            assert!(
                text.lines().any(|l| l == line),
                "missing `{line}` in\n{text}"
            );
        }
        assert!(text.ends_with("# EOF\n"));
    }
}
