-- Identity is owned by ticketing; provider subject is opaque and scoped to its issuer.
CREATE TABLE account (
    id uuid PRIMARY KEY,
    status text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'DELETION_PENDING', 'DELETED')),
    phone_verified boolean NOT NULL DEFAULT false,
    deletion_requested_at timestamptz
);
CREATE TABLE account_identity (
    issuer text NOT NULL,
    subject text NOT NULL,
    kind text NOT NULL CHECK (kind IN ('dev', 'phone', 'google')),
    account_id uuid NOT NULL REFERENCES account(id),
    PRIMARY KEY (issuer, subject),
    UNIQUE (account_id, kind)
);
CREATE TABLE session (
    id uuid PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES account(id),
    refresh_hash bytea NOT NULL UNIQUE CHECK (octet_length(refresh_hash) = 32),
    device_label text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    last_used_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    expires_at timestamptz NOT NULL DEFAULT (clock_timestamp() + interval '30 days'),
    revoked_at timestamptz
);
CREATE INDEX session_account ON session(account_id);
GRANT SELECT, INSERT, UPDATE, DELETE ON account, account_identity, session TO ticketing_app;
