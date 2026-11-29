-- T4.2.2: storage only. Hold/confirm transactions maintain totals, quota and state (T4.2.3–5).
CREATE TABLE reservation (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    event_id uuid NOT NULL REFERENCES event,
    account_id uuid NOT NULL REFERENCES account,
    status text NOT NULL DEFAULT 'HELD' CHECK (status IN ('HELD', 'RELEASED', 'EXPIRED', 'CONFIRMED')),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    expires_at timestamptz NOT NULL,
    total_vnd bigint NOT NULL CHECK (total_vnd BETWEEN 0 AND 20000000000),
    UNIQUE (event_id, id),
    CHECK (expires_at > created_at)
);
CREATE INDEX reservation_account ON reservation (account_id, created_at, id);
CREATE INDEX reservation_expiry ON reservation (expires_at, id) WHERE status = 'HELD';

-- Historical items survive release/expiry and repricing. Never derive a held price from live pricing.
CREATE TABLE reservation_item (
    reservation_id uuid NOT NULL,
    event_id uuid NOT NULL,
    seat_id text NOT NULL,
    price_vnd bigint NOT NULL CHECK (price_vnd BETWEEN 0 AND 1000000000),
    PRIMARY KEY (reservation_id, seat_id),
    UNIQUE (event_id, seat_id, reservation_id),
    FOREIGN KEY (event_id, reservation_id) REFERENCES reservation (event_id, id),
    FOREIGN KEY (event_id, seat_id) REFERENCES event_seat (event_id, seat_id)
);

ALTER TABLE event_seat
    ADD COLUMN hold_id uuid,
    ADD COLUMN expires_at timestamptz,
    -- The owner is reservation.account_id. A hold must contain this exact event/seat item.
    ADD FOREIGN KEY (event_id, seat_id, hold_id)
        REFERENCES reservation_item (event_id, seat_id, reservation_id),
    ADD CONSTRAINT event_seat_ownership CHECK (
        (status = 'HELD' AND hold_id IS NOT NULL AND expires_at IS NOT NULL)
        OR (status = 'SOLD' AND hold_id IS NOT NULL AND expires_at IS NULL)
        OR (status IN ('AVAILABLE', 'BLOCKED') AND hold_id IS NULL AND expires_at IS NULL)
    );
-- SOLD retains its reservation link; only HELD has an inventory expiry.
CREATE INDEX event_seat_hold ON event_seat (hold_id) WHERE hold_id IS NOT NULL;
CREATE INDEX event_seat_expiry ON event_seat (expires_at, event_id, seat_id) WHERE status = 'HELD';

CREATE TABLE event_account (
    event_id uuid NOT NULL REFERENCES event,
    account_id uuid NOT NULL REFERENCES account,
    held smallint NOT NULL DEFAULT 0 CHECK (held >= 0),
    confirmed smallint NOT NULL DEFAULT 0 CHECK (confirmed >= 0),
    PRIMARY KEY (event_id, account_id),
    -- The transaction additionally checks the event's current purchase_limit (1..20).
    CHECK (held + confirmed <= 20)
);
CREATE INDEX event_account_account ON event_account (account_id);

-- Claim the key inside the booking transaction, then fill the success before committing.
-- Failures roll back the claim. No token, phone number or request headers are stored here.
CREATE TABLE booking_idempotency (
    account_id uuid NOT NULL REFERENCES account,
    operation text NOT NULL CHECK (operation IN ('createReservation', 'confirmReservation')),
    key text NOT NULL CHECK (key ~ '^[A-Za-z0-9_-]{16,128}$'),
    request_hash bytea NOT NULL CHECK (octet_length(request_hash) = 32),
    response_status smallint CHECK (response_status IN (200, 201)),
    response_body jsonb CHECK (jsonb_typeof(response_body) = 'object'),
    completed_at timestamptz,
    expires_at timestamptz,
    PRIMARY KEY (account_id, operation, key),
    CHECK (num_nonnulls(response_status, response_body, completed_at, expires_at) IN (0, 4)),
    CHECK (expires_at >= completed_at + interval '24 hours')
);
CREATE INDEX booking_idempotency_expiry ON booking_idempotency (expires_at);

GRANT SELECT, INSERT ON reservation, reservation_item TO ticketing_app;
GRANT UPDATE (status) ON reservation TO ticketing_app;
GRANT UPDATE (hold_id, expires_at) ON event_seat TO ticketing_app;
GRANT SELECT, INSERT, UPDATE ON event_account TO ticketing_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON booking_idempotency TO ticketing_app;
-- No UPDATE/DELETE of reservation items: the service cannot rewrite a price snapshot.
