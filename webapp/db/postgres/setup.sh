#!/usr/bin/env bash
#
# Runner for the PostgreSQL role/database scripts in this folder.
#
# Usage:
#   setup.sh [init|grants|verify]
#     init    (default) 01-roles.sql, 02-database.sql, 03-grants.sql
#     grants  03-grants.sql only. Run after Flyway migrations.
#     verify  04-verify.sql (read-only)
#
# Standard PostgreSQL server: libpq variables select the server and admin login, e.g.
#   PGHOST=localhost PGPORT=5432 PGUSER=postgres PGPASSWORD=... ./setup.sh init
#
# postgres Docker image: mount this folder and run this script as an init script.
#   SQL_DIR=/db-scripts (where the .sql files are mounted); PGUSER/APP_DB default from POSTGRES_USER/POSTGRES_DB.
#
# Environment:
#   PG_MIGRATOR_PASSWORD   required for init
#   PG_RUNTIME_PASSWORD    required for init
#   APP_DB                 default: POSTGRES_DB or simplemultitenancy
#   PG_MIGRATOR_ROLE       default: appuser_migrator
#   PG_RUNTIME_ROLE        default: appuser_runtime
#   SQL_DIR                default: this script's folder
#   INDEFTLY_APPSPACE_DIRECTORY_SCHEMA  default: appspaces_directory; must match indeftly.appspace.directory.schema
#
# Note: passwords passed as psql variables are visible to other users via `ps` while psql runs.
#

set -euo pipefail

MODE="${1:-init}"

SQL_DIR="${SQL_DIR:-$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)}"

# Inside the postgres image, the admin login is POSTGRES_USER, not the OS user
if [[ -z "${PGUSER:-}" && -n "${POSTGRES_USER:-}" ]]; then
    export PGUSER="$POSTGRES_USER"
fi

APP_DB="${APP_DB:-${POSTGRES_DB:-simplemultitenancy}}"
MIGRATOR_ROLE="${PG_MIGRATOR_ROLE:-appuser_migrator}"
RUNTIME_ROLE="${PG_RUNTIME_ROLE:-appuser_runtime}"

PSQL_OPTS=(-X -q -v ON_ERROR_STOP=1)
DIRECTORY_SCHEMA="${INDEFTLY_APPSPACE_DIRECTORY_SCHEMA:-appspaces_directory}"

VARS=(
    -v "app_db=$APP_DB"
    -v "migrator_role=$MIGRATOR_ROLE"
    -v "runtime_role=$RUNTIME_ROLE"
    -v "directory_schema=$DIRECTORY_SCHEMA"
)

case "$MODE" in
    init)
        : "${PG_MIGRATOR_PASSWORD:?set PG_MIGRATOR_PASSWORD}"
        : "${PG_RUNTIME_PASSWORD:?set PG_RUNTIME_PASSWORD}"
        psql "${PSQL_OPTS[@]}" "${VARS[@]}" \
            -v "migrator_password=$PG_MIGRATOR_PASSWORD" \
            -v "runtime_password=$PG_RUNTIME_PASSWORD" \
            -d postgres \
            -f "$SQL_DIR/01-roles.sql" -f "$SQL_DIR/02-database.sql"
        psql "${PSQL_OPTS[@]}" "${VARS[@]}" -d "$APP_DB" -f "$SQL_DIR/03-grants.sql"
        ;;
    grants)
        psql "${PSQL_OPTS[@]}" "${VARS[@]}" -d "$APP_DB" -f "$SQL_DIR/03-grants.sql"
        ;;
    verify)
        psql "${PSQL_OPTS[@]}" "${VARS[@]}" -d "$APP_DB" -f "$SQL_DIR/04-verify.sql"
        ;;
    *)
        echo "Usage: $0 [init|grants|verify]" >&2
        exit 1
        ;;
esac
