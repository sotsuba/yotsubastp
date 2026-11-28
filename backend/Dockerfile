# syntax=docker/dockerfile:1
# One Dockerfile for every service in the workspace (ADR 042):
#   docker build --build-arg SERVICE=ticketing -t ticketing backend/
#   docker build --build-arg SERVICE=ticketing --build-arg BIN=seed -t ticketing-seed backend/
# Builder and runtime are both Debian 13 (trixie), so the binary's glibc matches.

ARG RUST_VERSION=1.100.0

FROM rust:${RUST_VERSION}-slim-trixie AS chef
ARG RUST_VERSION
# Use the image's toolchain as is; rust-toolchain.toml would also pull rustfmt/clippy, unneeded here.
ENV RUSTUP_TOOLCHAIN=${RUST_VERSION}
RUN cargo install --locked cargo-chef@0.1.78 cargo-auditable@0.7.8
WORKDIR /src

# Dependency recipe: changes only when manifests or Cargo.lock change.
FROM chef AS planner
COPY . .
RUN cargo chef prepare --recipe-path recipe.json

FROM chef AS builder
ARG SERVICE
# Binary of the package to build; defaults to the service itself (`seed` for the dev seed image).
ARG BIN=${SERVICE}
RUN test -n "$SERVICE" || (echo "build arg SERVICE is required" && exit 1)
# sqlx query macros check against the committed `.sqlx/` data: no database at build time.
ENV SQLX_OFFLINE=true
COPY --from=planner /src/recipe.json recipe.json
# Cached layer: dependencies only.
RUN cargo chef cook --release --locked --package "$SERVICE" --recipe-path recipe.json
COPY . .
# `cargo auditable` embeds the dependency list in the binary for Trivy/Syft (T3.3.3).
RUN cargo auditable build --release --locked --package "$SERVICE" --bin "$BIN" \
 && cp "target/release/$BIN" /service

# Distroless: no shell, no package manager; `nonroot` runs as uid 65532.
FROM gcr.io/distroless/cc-debian13:nonroot
COPY --from=builder /service /app/service
USER nonroot:nonroot
EXPOSE 8080 9090
ENTRYPOINT ["/app/service"]
