//! PostgreSQL connection settings from the environment. The password never sits in an env var: it is read
//! from a file (a Compose/Kubernetes secret mount), so it does not show in `docker inspect` or child
//! processes.

use crate::config::ConfigError;
use sqlx::postgres::PgConnectOptions;
use std::str::FromStr;

/// Connection URL without a password, e.g. `postgres://ticketing_app@postgres:5432/ticketing`.
pub const DATABASE_URL: &str = "DATABASE_URL";
/// File holding the password; optional (local trust auth, tests).
pub const DATABASE_PASSWORD_FILE: &str = "DATABASE_PASSWORD_FILE";

pub fn connect_options_from_env() -> Result<PgConnectOptions, ConfigError> {
    connect_options(
        |name| std::env::var(name).ok(),
        |path| std::fs::read_to_string(path),
    )
}

/// Builds the options through `get` (env) and `read` (files), so tests touch neither.
pub fn connect_options(
    get: impl Fn(&str) -> Option<String>,
    read: impl Fn(&str) -> std::io::Result<String>,
) -> Result<PgConnectOptions, ConfigError> {
    let invalid = |name, reason: String| ConfigError::Invalid { name, reason };
    let url = get(DATABASE_URL).ok_or_else(|| invalid(DATABASE_URL, "not set".to_owned()))?;
    // Do not echo the URL: it may carry a password despite the rule above.
    let not_postgres = || invalid(DATABASE_URL, "not a postgres:// URL".to_owned());
    if !(url.starts_with("postgres://") || url.starts_with("postgresql://")) {
        return Err(not_postgres());
    }
    let options = PgConnectOptions::from_str(&url).map_err(|_| not_postgres())?;
    let Some(path) = get(DATABASE_PASSWORD_FILE) else {
        return Ok(options);
    };
    let password =
        read(&path).map_err(|e| invalid(DATABASE_PASSWORD_FILE, format!("{path}: {e}")))?;
    let password = password.trim_end_matches(['\r', '\n']);
    if password.is_empty() {
        return Err(invalid(DATABASE_PASSWORD_FILE, format!("{path} is empty")));
    }
    Ok(options.password(password))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn options(
        url: Option<&str>,
        file: Option<&str>,
        content: &str,
    ) -> Result<PgConnectOptions, ConfigError> {
        connect_options(
            |name| match name {
                DATABASE_URL => url.map(str::to_owned),
                DATABASE_PASSWORD_FILE => file.map(str::to_owned),
                _ => None,
            },
            |_| Ok(content.to_owned()),
        )
    }

    #[test]
    fn reads_url_and_password_file() {
        let o = options(
            Some("postgres://app@db:5433/t"),
            Some("/run/secrets/pw"),
            "s3cret\n",
        )
        .unwrap();
        assert_eq!(o.get_host(), "db");
        assert_eq!(o.get_port(), 5433);
        assert_eq!(o.get_username(), "app");
        assert_eq!(o.get_database(), Some("t"));
        // The password is not readable back from the options; an empty file is the observable failure.
        assert!(options(Some("postgres://app@db/t"), Some("/pw"), "\n").is_err());
    }

    #[test]
    fn requires_a_valid_url() {
        assert!(matches!(
            options(None, None, ""),
            Err(ConfigError::Invalid {
                name: DATABASE_URL,
                ..
            })
        ));
        assert!(matches!(
            options(Some("mysql://x"), None, ""),
            Err(ConfigError::Invalid {
                name: DATABASE_URL,
                ..
            })
        ));
    }
}
