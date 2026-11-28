//! Shared plumbing for backend services (ADR 042): configuration, database connection settings, logging and the error envelope.
//! Holds no business logic.

pub mod config;
pub mod db;
pub mod error;
pub mod health;
pub mod logging;
