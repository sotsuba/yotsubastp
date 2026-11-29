-- Control plane v1 (T4.4.1): roles on an account (ADR 046) and an append-only audit log.
-- The first admin is granted by the owner role (migration/ops), never by the service itself.
CREATE TABLE account_role (
    account_id uuid NOT NULL REFERENCES account(id),
    role text NOT NULL CHECK (role IN ('ADMIN')),
    granted_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (account_id, role)
);
-- Written in the same transaction as the change it records; the service may never edit history.
CREATE TABLE audit_entry (
    id uuid PRIMARY KEY,
    actor_id uuid NOT NULL REFERENCES account(id),
    action text NOT NULL CHECK (action ~ '^[a-z]+(\.[a-z]+)+$'),
    target text NOT NULL CHECK (length(target) BETWEEN 1 AND 200),
    before jsonb,
    after jsonb,
    request_id text NOT NULL CHECK (length(request_id) BETWEEN 1 AND 64),
    at timestamptz NOT NULL DEFAULT clock_timestamp(),
    CHECK (before IS DISTINCT FROM after)
);
GRANT SELECT, INSERT, DELETE ON account_role TO ticketing_app;
-- Only so admin writes can hold the actor's role row FOR SHARE (row locks need an UPDATE privilege).
GRANT UPDATE (granted_at) ON account_role TO ticketing_app;
GRANT SELECT, INSERT ON audit_entry TO ticketing_app;
