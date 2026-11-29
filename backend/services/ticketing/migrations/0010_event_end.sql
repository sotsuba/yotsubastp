-- T4.1b.2: account deletion is blocked until the last event with SOLD seats has ended (ADR 051).
ALTER TABLE event ADD COLUMN ends_at timestamptz;
-- No end was recorded before: assume three hours, which new rows state explicitly.
UPDATE event SET ends_at = starts_at + interval '3 hours';
ALTER TABLE event
    ALTER COLUMN ends_at SET NOT NULL,
    ADD CONSTRAINT event_ends_after_start CHECK (ends_at > starts_at);
-- Same column rights as starts_at; the deletion check reads it.
GRANT INSERT (ends_at), UPDATE (ends_at) ON event TO ticketing_app;
