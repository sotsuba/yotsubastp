#!/bin/sh
# Database roles (threat model B8, T3.1.3). Idempotent: creates missing roles, then resets passwords and grants.
# Passwords come from secret files (Compose `secrets:`), never from env values.
# Runs once on an empty data volume (docker-entrypoint-initdb.d); rerun by hand on an existing volume:
#   docker compose --profile stores exec postgres sh /docker-entrypoint-initdb.d/10-roles.sh
#   ticketing_owner  owns the database and schema, runs migrations; never used by the running service
#   ticketing_app    DML only (grants come from the migrations); the service and the dev seed
set -eu
owner_pw=$(cat "${TICKETING_OWNER_PASSWORD_FILE:?}")
app_pw=$(cat "${TICKETING_APP_PASSWORD_FILE:?}")
[ -n "$owner_pw" ] && [ -n "$app_pw" ] || { echo "roles.sh: empty password file" >&2; exit 1; }

psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
  -v owner_pw="$owner_pw" -v app_pw="$app_pw" -v db="$POSTGRES_DB" <<'SQL'
SELECT 'CREATE ROLE ticketing_owner' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'ticketing_owner') \gexec
SELECT 'CREATE ROLE ticketing_app' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'ticketing_app') \gexec
ALTER ROLE ticketing_owner LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE PASSWORD :'owner_pw';
ALTER ROLE ticketing_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT PASSWORD :'app_pw';
ALTER DATABASE :"db" OWNER TO ticketing_owner;
REVOKE ALL ON DATABASE :"db" FROM PUBLIC;
GRANT CONNECT ON DATABASE :"db" TO ticketing_app;
SQL
