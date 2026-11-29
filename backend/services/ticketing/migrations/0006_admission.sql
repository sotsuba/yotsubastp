-- Minimal origin record needed by T4.2.3; gate claim API and boundary matrix follow T4.2.7/M12.4b.
CREATE TABLE admission (
    event_id uuid NOT NULL REFERENCES event,
    account_id uuid NOT NULL REFERENCES account,
    claimed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    expires_at timestamptz NOT NULL,
    PRIMARY KEY (event_id, account_id),
    CHECK (expires_at > claimed_at)
);
CREATE INDEX admission_expiry ON admission (expires_at);
GRANT SELECT, INSERT, UPDATE, DELETE ON admission TO ticketing_app;
