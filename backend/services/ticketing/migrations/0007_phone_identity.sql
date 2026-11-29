-- T4.1b.1b: a verified phone belongs to at most one account; sign-in is closed until allowlisted.
ALTER TABLE account
    ADD COLUMN phone text CHECK (phone ~ '^\+[1-9][0-9]{1,14}$'),
    ADD CONSTRAINT account_phone_verified CHECK (phone IS NULL OR phone_verified);
-- Erasure (T4.1b.2) clears the phone, which frees the number for a new account.
CREATE UNIQUE INDEX account_phone ON account(phone) WHERE phone IS NOT NULL;

-- Empty means closed. The service may only read it; changes go through /admin/v1 (T4.1b.1d).
CREATE TABLE pilot_phone_allowlist (
    phone text PRIMARY KEY CHECK (phone ~ '^\+[1-9][0-9]{1,14}$')
);
GRANT SELECT ON pilot_phone_allowlist TO ticketing_app;
