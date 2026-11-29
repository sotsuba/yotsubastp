-- T4.1b.1d: the pilot allowlist is managed through /admin/v1 with an optimistic version.
-- One row; every effective change bumps `version`. Empty allowlist still means closed.
CREATE TABLE pilot_allowlist_config (
    singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
    version bigint NOT NULL DEFAULT 0 CHECK (version >= 0)
);
INSERT INTO pilot_allowlist_config DEFAULT VALUES;
GRANT SELECT ON pilot_allowlist_config TO ticketing_app;
-- Row lock for the version check and the bump; nothing else in the row is writable.
GRANT UPDATE (version) ON pilot_allowlist_config TO ticketing_app;
GRANT INSERT, DELETE ON pilot_phone_allowlist TO ticketing_app;
