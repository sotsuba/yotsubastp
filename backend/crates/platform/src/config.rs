//! Service configuration read from environment variables. No secrets have defaults.

use std::net::SocketAddr;

/// Address the HTTP server listens on.
pub const BIND_ADDR: &str = "BIND_ADDR";
/// Log output: `json` (default, for collectors) or `text` (local reading).
pub const LOG_FORMAT: &str = "LOG_FORMAT";

const DEFAULT_BIND_ADDR: &str = "0.0.0.0:8080";

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum LogFormat {
    Json,
    Text,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Config {
    pub bind_addr: SocketAddr,
    pub log_format: LogFormat,
}

#[derive(Debug, thiserror::Error, PartialEq, Eq)]
pub enum ConfigError {
    #[error("{name} is invalid: {reason}")]
    Invalid { name: &'static str, reason: String },
}

impl Config {
    pub fn from_env() -> Result<Self, ConfigError> {
        Self::from_lookup(|name| std::env::var(name).ok())
    }

    /// Reads the configuration through `get`, so tests do not touch the process environment.
    pub fn from_lookup(get: impl Fn(&str) -> Option<String>) -> Result<Self, ConfigError> {
        let bind_addr = get(BIND_ADDR)
            .unwrap_or_else(|| DEFAULT_BIND_ADDR.to_owned())
            .parse()
            .map_err(|e: std::net::AddrParseError| ConfigError::Invalid {
                name: BIND_ADDR,
                reason: e.to_string(),
            })?;
        let log_format = match get(LOG_FORMAT).as_deref() {
            None | Some("json") => LogFormat::Json,
            Some("text") => LogFormat::Text,
            Some(other) => {
                return Err(ConfigError::Invalid {
                    name: LOG_FORMAT,
                    reason: format!("expected `json` or `text`, got `{other}`"),
                });
            }
        };
        Ok(Self {
            bind_addr,
            log_format,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashMap;

    fn config(vars: &[(&str, &str)]) -> Result<Config, ConfigError> {
        let vars: HashMap<String, String> = vars
            .iter()
            .map(|(k, v)| ((*k).to_owned(), (*v).to_owned()))
            .collect();
        Config::from_lookup(|name| vars.get(name).cloned())
    }

    #[test]
    fn defaults_when_unset() {
        let c = config(&[]).unwrap();
        assert_eq!(c.bind_addr, "0.0.0.0:8080".parse().unwrap());
        assert_eq!(c.log_format, LogFormat::Json);
    }

    #[test]
    fn reads_values() {
        let c = config(&[(BIND_ADDR, "127.0.0.1:9000"), (LOG_FORMAT, "text")]).unwrap();
        assert_eq!(c.bind_addr, "127.0.0.1:9000".parse().unwrap());
        assert_eq!(c.log_format, LogFormat::Text);
    }

    #[test]
    fn rejects_bad_values() {
        assert!(matches!(
            config(&[(BIND_ADDR, "localhost")]),
            Err(ConfigError::Invalid {
                name: BIND_ADDR,
                ..
            })
        ));
        assert!(matches!(
            config(&[(LOG_FORMAT, "yaml")]),
            Err(ConfigError::Invalid {
                name: LOG_FORMAT,
                ..
            })
        ));
    }
}
