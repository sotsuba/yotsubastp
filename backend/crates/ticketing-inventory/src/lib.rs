//! Inventory module of the `ticketing` service: per-event seat states
//! (`AVAILABLE`, `HELD`, `SOLD`, `BLOCKED`, ADR 044) and the availability snapshot (T3.2.5).

pub mod availability;

pub mod expiry;

pub mod hold;

pub mod reservation;
