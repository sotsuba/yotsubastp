//! Shared plumbing for backend services (ADR 042): configuration, logging and the error envelope.
//! Holds no business logic.

pub mod config;
pub mod error;
pub mod health;
pub mod logging;
