# PostgreSQL roles and database scripts

> Naming note (18 Dec 2026): the directory schema `appspaces_control` is renamed to `appspaces_directory` (migration `V2026.12.19.10.00`, PostgreSQL only). The text uses the current name. References to the old name are historical (dated 6 to 17 Dec 2026): commits, migration file names, and the SQL Server profile, which is not renamed.

Creates the PostgreSQL database and two login roles used by the `causeway-app-simpleapp` webapp:

| Role | Purpose | Attributes |
|---|---|---|
| `appuser_migrator` | Owns the `simplemultitenancy` database and its schemas. Used by Flyway for DDL and by provisioning. | `LOGIN NOSUPERUSER NOBYPASSRLS` |
| `appuser_runtime` | Used by the running application. Receives DML only. Subject to row-level security once enabled. | `LOGIN NOSUPERUSER NOBYPASSRLS`, no DDL |

Naming rule: database roles use `approle_`; database logins use `appuser_`; Secman roles use `approlesm_`; Secman users use `appusersm_`. The owner login `appuser_auditor` keeps its name, and its group role is `approle_auditor`. The Secman job identity is user `appusersm_jobrunner` with role `approlesm_jobrunner`. Exceptions: the Secman role `simple-superuser` and the test users `alice` and `sven` keep their names. Existing databases must be recreated, or have the jobrunner user and role renamed and `flyway repair` run, because migration checksums change.

The scripts are idempotent and take passwords from the environment, so none are stored in the repository.

## Files

| File | Runs against | Purpose |
|---|---|---|
| `01-roles.sql` | `postgres` | Creates or resets the two application logins. Does not create or change the admin login |
| `02-database.sql` | `postgres` | Creates `simplemultitenancy`, owned by the migrator |
| `03-grants.sql` | `simplemultitenancy` | Schemas, default privileges, runtime grants. Run before and after Flyway |
| `04-verify.sql` | `simplemultitenancy` | Read-only check of roles, owners and privileges |
| `setup.sh` | either | Runner for the above. Works on a standard server and in the Docker image |
| `break-glass-fix.sql`, `BREAK_GLASS_RUNBOOK.md` | `simplemultitenancy`, as the migrator | Break-glass fix for `simple.simpleobject` (see the runbook) |

## Shared appspace scripts (indeftly-appspace)

The appspace control-plane scripts are shared, so they live in the `indeftly-appspace` projects, not here. Run them from there, with the migrator role:

| Script | Location | Purpose |
|---|---|---|
| `appspace-provision.sql`, `appspace-plan-change.sql`, `appspace-generate.sh` | `indeftly/indeftly-appspace/indeftly-appspace-core/db/postgres/` | Registry, plan and per-appspace generator |
| `membership-grant.sql`, `templates/02-memberships.sql.tmpl`, `templates/02-membership-block.sql.tmpl`, `check-sudo-perspective.sql` | `indeftly/indeftly-appspace/indeftly-appspace-causeway-secman-core/db/postgres/` | Membership grants and Causeway Secman check (read and write Secman tables) |

Migrations for the `appspaces_directory` schema are in `indeftly-appspace-core/src/main/resources/db/appspace/POSTGRESQL/`. This application applies them through `spring.flyway.locations`, together with its own `db/migration/POSTGRESQL`. Versions are unique across both folders. The attachment of the record limit to `simple.simpleobject` (`V2026.12.17.10.05`) and the Secman job identity stay in this application.

## Appspace registry

The registry (`appspaces_directory.appspace_registry`) lives in its own schema, `appspaces_directory`, separate from the tenant tables in `simple`. It is created by this application's Flyway migrations (`V2026.12.05.10.00` created it in `simple`, and `V2026.12.06.10.05` moves it), which also seed the default appspace (`00000000-0000-0000-0000-000000000001`). Its slug is `appspace000` (decided 18 Dec 2026; `V2026.12.18.10.00` renamed it from `default`). The slug is a name only: schema per appspace is a separate decision and is not made. An appspace here is the same idea as a tenant.

- The runtime role cannot read the registry table. It has `USAGE` on `appspaces_directory`. The application checks access with `appspaces_directory.func_check_access(username, appspace_id)`, which returns membership, status, `valid_until` and `grace_days`. `appspaces_directory.func_resolve_appspace(slug)` resolves a slug to the appspace UUID, status, plan and expiry, and is used by verification.
- `03-grants.sql` revokes the default table grants on the registry, so the runtime role has no access to it. Re-run `grants` after each migration.
- Provision an appspace as the migrator. Generate the scripts with `indeftly/indeftly-appspace/indeftly-appspace-core/db/postgres/appspace-generate.sh` (it suggests the next free slug, or take `--slug` to override). Or run the provisioning script directly with the directory schema named (default `appspaces_directory`, must equal `indeftly.appspace.directory.schema`):

```bash
PGPASSWORD="$PG_MIGRATOR_PASSWORD" psql -X -h localhost -U appuser_migrator -d simplemultitenancy \
  -v slug=appspace001 -v display_name='Acme Ltd' -v description='Acme workspace' \
  -v directory_schema=appspaces_directory \
  -f indeftly/indeftly-appspace/indeftly-appspace-core/db/postgres/appspace-provision.sql
```

Slug rules: `appspaceNNN` (the word `appspace` and three digits, for example `appspace001`). The generator enforces this pattern, and the provisioning script refuses reserved slugs (including `appspace000`, the default appspace). Slugs are names only, not schema names (decided 18 Dec 2026). Before 18 Dec 2026 the slug was free-form, and the default appspace was `default`.

## Order of operations

1. `setup.sh init` runs 01, 02 and 03.
2. Start the application. Flyway runs the migrations as the migrator.
3. `setup.sh grants` runs 03 again, so grants apply to objects created by the migrations (including `public.sequence`). Run this after every deployment that adds tables.
4. `setup.sh verify` (optional) checks the result.

## Standard PostgreSQL server

Requires `psql` and a login with `CREATEROLE` and `CREATEDB` (a superuser in practice). The database server must be PostgreSQL 15 or newer.

```bash
cd webapp/db/postgres
export PGHOST=localhost PGPORT=5432 PGUSER=postgres PGPASSWORD='<admin password>'
export PG_MIGRATOR_PASSWORD='<migrator password>'
export PG_RUNTIME_PASSWORD='<runtime password>'

./setup.sh init
./setup.sh verify
```

After Flyway has run:

```bash
./setup.sh grants
```

Optional overrides: `APP_DB` (default `simplemultitenancy`), `PG_MIGRATOR_ROLE` (default `appuser_migrator`), `PG_RUNTIME_ROLE` (default `appuser_runtime`).

Managed services (for example RDS) do not give the admin login superuser rights. Use the provider's admin role and check it can create roles and databases.

## PostgreSQL in Docker

The `postgres` image runs every executable file in `/docker-entrypoint-initdb.d` once, on first initialisation of an empty data directory. Mount `setup.sh` there and the SQL files alongside it.

```bash
cd webapp
docker run -d --name simpleapp-pg \
  -e POSTGRES_DB=simplemultitenancy \
  -e POSTGRES_USER=simpleapp \
  -e POSTGRES_PASSWORD='<admin password>' \
  -e PG_MIGRATOR_PASSWORD='<migrator password>' \
  -e PG_RUNTIME_PASSWORD='<runtime password>' \
  -e SQL_DIR=/db-scripts \
  -v "$PWD/db/postgres:/db-scripts:ro" \
  -v "$PWD/db/postgres/setup.sh:/docker-entrypoint-initdb.d/00-setup.sh:ro" \
  postgres:17
```

The init script only runs when the data directory is empty. For an existing volume, run the runner inside the container. The folder must be mounted into the container at `/db-scripts` as above:

```bash
docker exec -e PG_MIGRATOR_PASSWORD='<migrator password>' \
  -e PG_RUNTIME_PASSWORD='<runtime password>' \
  -e SQL_DIR=/db-scripts simpleapp-pg /db-scripts/setup.sh init
```

`setup.sh` must be executable (`chmod +x setup.sh`). The image runs executable init scripts directly and sources the others.

`docker-compose.yml` mounts this folder and `setup.sh` into the `postgres` service. Set `PG_MIGRATOR_PASSWORD` and `PG_RUNTIME_PASSWORD` in `.env`. The roles must exist before the app's Flyway migrations run, because migration `V2026.12.05.10.05` creates a policy for `appuser_runtime`. The init script runs only when the data volume is empty. If the volume was initialised without these scripts, run `docker compose down -v` once.

## Appspace membership (plan 4B)

`membership-grant.sql` refuses a user with no Secman account. Provision the account first, then grant membership:

```bash
psql -v username=alice -v slug=appspace001 -v role=APPSPACE_ADMIN -f indeftly/indeftly-appspace/indeftly-appspace-causeway-secman-core/db/postgres/membership-grant.sql
```

The script takes `-v directory_schema=NAME` when the directory schema is not the default `appspaces_directory`.

Membership alone is not enough for GraphQL. Causeway authorization also needs the user's Secman roles, otherwise `listAll` is hidden and the GraphQL call fails with `DataFetchingException` (`Not authorized to view`). Grant the roles in `causewayextsecman.applicationuserroles`. For a test user, use the same roles as the admin test user: `simple-superuser` and `causeway-ext-secman-user`. These are dev test data, not a production process. Role ids differ per database; look them up by name.

## Plans, expiry and grace (plan 4C)

Migration `V2026.12.12.10.00` adds `appspaces_directory.appspace_plan` (plan codes and optional user and record limits) and, on the registry, `plan_code`, `valid_until` and `grace_days`.

- After `valid_until` the appspace is still readable for `grace_days`. Writes are refused in that period (bearer-protected paths only). After the grace period every request is refused.
- Plan user limits are enforced by default. `membership-grant.sql` refuses a grant over `max_users`; pass `-v enforce_limits=off` only to report it as a NOTICE. The record limit (`max_records`) is enforced by the database: the function is in `indeftly-appspace-core` (`V2026.12.17.10.00`), and this application attaches it to `simple.simpleobject` (`V2026.12.17.10.05`). Any new tenant table needs the same two triggers.
- `appspace-plan-change.sql` (in `indeftly-appspace-core/db/postgres/`) changes plan, expiry, grace or status of an existing appspace. Only the variables you pass are changed.

Provision an appspace with the generator in `indeftly-appspace-core/db/postgres/`. It writes SQL and instructions to `indeftly/indeftly-appspace/indeftly-appspace-core/db/postgres/generated/<slug>/` (git-ignored there). Nothing is run automatically, and no passwords or `.env` values are read:

```bash
cd indeftly/indeftly-appspace/indeftly-appspace-core/db/postgres
./appspace-generate.sh --display-name 'Acme Ltd' --plan STANDARD \
    --grace-days 14 --valid-until 2027-06-30T23:59:59Z \
    --member alice:APPSPACE_ADMIN --member bob
```

Without `--slug`, the generator reads the registry and uses the next free `appspaceNNN` (it needs `APP_DB`, `PGHOST`, `PGUSER` and `psql`). Pass `--slug appspace001` to choose the slug; it is checked against the same pattern and reserved list. Then follow `generated/<slug>/INSTRUCTIONS.md`. Options and validation rules are in the script header. Use `--dry-run` to preview, and `--force` to replace an existing folder. The generated SQL refers to the scripts by relative path, so keep the output folder where it was generated.

## Notes

- Schema names are lowercase. Unquoted identifiers in the Flyway migrations fold to lowercase (for example `causewayExtSecman` becomes `causewayextsecman`).
- `public.flyway_schema_history` is not granted to the runtime role.
- The runtime role has no `CREATE` on any schema, and no ownership of any object.
- In `public`, the runtime role is granted only the EclipseLink `SEQUENCE` table. Other objects there are not granted.