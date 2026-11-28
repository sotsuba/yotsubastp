//! Shared plumbing for backend services (ADR 042): configuration, database connection settings, logging, metrics, ids and the HTTP error envelope.
//! Holds no business logic.

pub mod config;
pub mod db;
pub mod error;
pub mod health;
pub mod http;
pub mod id;
pub mod logging;
pub mod metrics;
