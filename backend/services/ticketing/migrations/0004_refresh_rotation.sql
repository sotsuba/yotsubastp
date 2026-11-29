-- Keep spent hashes until the session is removed: even an older replay revokes the family.
CREATE TABLE session_refresh (
    hash bytea PRIMARY KEY CHECK (octet_length(hash) = 32),
    session_id uuid NOT NULL REFERENCES session(id) ON DELETE CASCADE,
    successor_hash bytea NOT NULL CHECK (octet_length(successor_hash) = 32),
    rotated_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX session_refresh_session ON session_refresh(session_id);
CREATE TABLE auth_rate (
    key text PRIMARY KEY,
    until_at timestamptz NOT NULL,
    used integer NOT NULL
);
CREATE INDEX auth_rate_expiry ON auth_rate(until_at);
GRANT SELECT, INSERT, UPDATE, DELETE ON session_refresh, auth_rate TO ticketing_app;
