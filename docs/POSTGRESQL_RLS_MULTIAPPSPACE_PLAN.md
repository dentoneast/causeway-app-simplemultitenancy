# PostgreSQL row-level security and EclipseLink multi-appspace plan

## Task

Enable PostgreSQL row-level security (RLS) for the `causeway-app-simpleapp` webapp, using EclipseLink
multi-tenancy, so that data belonging to one appspace cannot be read or written through another.

Requirements agreed so far:

- Use PostgreSQL RLS as the enforcement layer, with EclipseLink `@Multitenant` (multi-appspace mapping) as defence in depth.
- The application connects as a non-superuser runtime role. Schema changes run as a separate migrator role (Flyway).
- Setup scripts run on a standard PostgreSQL server and in the `postgres:17` Docker image.
- The Docker deployment is a docker-compose stack (app plus PostgreSQL).
- Schema is managed by Flyway migrations for PostgreSQL. EclipseLink DDL generation stays off.
- Only application tables are in scope (`simple.SimpleObject` and future application entities). Causeway system tables are not.

## Terminology

An **appspace** is the same idea as a **tenant**. The database column is `appspace_id`, the session setting
is `app.current_appspace`, and the identifier type is `UUID`. This document and the scripts use "appspace".

## Outcome of this phase

Delivered:

- Role and database setup scripts in `webapp/db/postgres/` (`01-roles.sql`, `02-database.sql`, `03-grants.sql`,
  `04-verify.sql`, `setup.sh`), with a README.
- The scripts are idempotent, take passwords from the environment, and run unchanged on a standard PostgreSQL
  server and in the `postgres:17` Docker image.
- Tested in `postgres:17`: init, re-run with rotated passwords, Flyway migrations applied as the migrator, and
  runtime privileges (DML allowed, DDL and `flyway_schema_history` denied).

Not delivered in this phase (see the phases below): RLS policies, `appspace_id` columns, EclipseLink listener,
entity changes, application datasource split, and docker-compose wiring.

## Current state (baseline)

- Flyway migrations live in `webapp/src/main/resources/db/migration/POSTGRESQL/`. Schemas are `simple` and the
  `causewayExt*` schemas, which are lowercased on creation.
- `simple.SimpleObject` is the only application table. It has no `appspace_id` column.
- The application connects as `POSTGRES_USER` (`simpleapp`), which is a superuser in the Docker image. RLS does
  not apply to superusers, so RLS is not yet active.
- EclipseLink DDL generation is off for the `POSTGRESQL` profile.
- Causeway secman already has a tenancy concept: `causewayextsecman.ApplicationTenancy` (hierarchical `PATH`) and
  `ApplicationUser.ATPATH`. This is a candidate input to the appspace-source decision in phase 3. It is not an
  appspace ID and is not used by RLS.

## Roles

| Role | Used by | Attributes | Rights |
|---|---|---|---|
| `simpleapp_migrator` | Flyway, deployment | `LOGIN NOSUPERUSER NOBYPASSRLS` | Owns the database and schemas |
| `simpleapp_runtime` | Application at runtime | `LOGIN NOSUPERUSER NOBYPASSRLS` | DML only, no DDL, no ownership |

The migrator is the table owner. Owners bypass RLS unless `FORCE ROW LEVEL SECURITY` is set, so phase 2 sets
`FORCE` on appspace tables. The migrator then also sees filtered rows in data migrations (see phase 2).

## Phases

### Phase 1: roles and database (done)

- [x] `01-roles.sql`: create or reset the migrator and runtime roles.
- [x] `02-database.sql`: create `simplemultitenancy`, owned by the migrator.
- [x] `03-grants.sql`: create schemas owned by the migrator, `REVOKE CREATE ON SCHEMA public FROM PUBLIC`,
  runtime `CONNECT` and `USAGE`, `ALTER DEFAULT PRIVILEGES` for future tables and sequences in the application
  schemas, grants on existing objects, and `public.sequence` (only if it exists).
- [x] `04-verify.sql`: read-only checks.
- [x] `setup.sh init|grants|verify` runner.

Run order: `init` before Flyway, `grants` after Flyway (needed for `public.sequence` and for existing objects).

### Phase 2: schema and RLS (Flyway migration)

Add a new migration in `db/migration/POSTGRESQL/`, for example `V<date>__appspace_rls.sql`. It runs as the migrator.

1. Add `appspace_id UUID` to each application table (starting with `simple.SimpleObject`).
2. Backfill existing rows with a fixed default appspace UUID, then set `NOT NULL`. The default is a decision
   (see phase 3).
3. Composite indexes with `appspace_id` first, for example `(appspace_id, created_at)`, so the RLS predicate
   does not cause full scans.
4. Unique and primary-key constraints include `appspace_id`. PostgreSQL unique checks ignore RLS, so this
   prevents one appspace inferring another's data from duplicate-key errors.
5. `ALTER TABLE ... ENABLE ROW LEVEL SECURITY` and `ALTER TABLE ... FORCE ROW LEVEL SECURITY`.
6. A fail-closed policy:

```sql
CREATE POLICY appspace_isolation ON simple.simpleobject
    FOR ALL TO simpleapp_runtime
    USING      (appspace_id = NULLIF(current_setting('app.current_appspace', true), '')::uuid)
    WITH CHECK (appspace_id = NULLIF(current_setting('app.current_appspace', true), '')::uuid);
```

If the setting is unset or empty, the comparison is NULL and no rows match, so the query fails closed.

Notes:
- Causeway system schemas are not covered by this phase. Decide later whether they need RLS.
- Data migrations that run as the migrator are filtered once `FORCE` is set. Such migrations must set
  `app.current_appspace` themselves or run with a documented bypass.
- The `flyway_schema_history` table is never granted to the runtime role.

### Phase 3: appspace source (decision needed)

Options for where the current appspace comes from. Recommendation to be agreed before implementation.

| Option | How it works | Pros | Cons |
|---|---|---|---|
| A. Request header | A servlet filter reads an `X-Appspace-Id` header and stores it in a ThreadLocal or `ScopedValue`. | Simple, quick to test. | Trusts the client. Only acceptable behind an authenticating gateway. |
| B. Authenticated principal mapping | Map the logged-in user to one appspace (for example via `ApplicationUser` or a new `user_appspace` table). | Server-side, cannot be spoofed by the client. | Needs a user-to-appspace mapping. Causeway `ATPATH` could be reused or replaced. |
| C. Token claim | Read an `appspace` claim from a signed JWT or OIDC token. | Standard, works with external identity providers. | Needs token issuing and validation to be set up. |
| D. Per-appspace database role | Use `SET ROLE` or a per-appspace login so RLS and grants separate appspaces. | Strongest isolation, enforced without the app setting a variable. | Many roles and pool configurations. Harder to manage. |
| E. Per-appspace datasource or schema | One pool or schema per appspace. | Strongest isolation, simplest reasoning. | Operationally heavy and does not scale to many appspaces. |

The phase 4 hook is the same for A, B and C: it reads the resolved appspace UUID from a single provider.
Option D or E would change the phase 4 design.

### Phase 4: EclipseLink hook and caching

1. Add `AppspaceRlsSessionListener extends SessionEventAdapter`. Override `postBeginTransaction` and run
   `SELECT set_config('app.current_appspace', ?, true)` with the resolved appspace, or an empty string when none.
   The `true` argument makes it transaction-local, so the value resets on commit or rollback and cannot leak to a
   pooled connection.
2. Register it in the persistence configuration: `eclipselink.session-event-listener`.
3. Reads outside a transaction: enforce `@Transactional(readOnly = true)` in the service layer, or also set the
   value in `postAcquireConnection` and clear it in `preReleaseConnection`. Test this case explicitly.
4. Entities: `@Multitenant` with `@TenantDiscriminatorColumn(name = "appspace_id")`. EclipseLink then fills
   `appspace_id` on insert (which `WITH CHECK` requires) and adds `WHERE appspace_id = ?` to JPQL.
5. Caching: set `eclipselink.cache.shared.default=false` or `@Cache(isolation = ISOLATED)` on multitenant
   entities. Otherwise `em.find` can return another appspace's object from the shared L2 cache without touching
   the database.
6. Spring wiring: the app datasource uses the runtime role. Flyway uses the migrator through `spring.flyway.user`
   and `spring.flyway.password`.

### Phase 5: Docker deployment

Current `docker-compose.yml` still uses the admin login for the app and does not run the scripts. Changes:

1. `postgres` service: mount `./db/postgres` at `/db-scripts` (read-only), mount `db/postgres/setup.sh` at
   `/docker-entrypoint-initdb.d/00-setup.sh`, and set `SQL_DIR=/db-scripts`.
2. Add `PG_MIGRATOR_PASSWORD`, `PG_RUNTIME_PASSWORD` and optional role names to `.env.example`. Keep `.env` git-ignored.
3. `app` service: `POSTGRES_USER` becomes the runtime role and a separate `FLYWAY_USER`/`FLYWAY_PASSWORD`
   pair becomes the migrator. Update `application-POSTGRESQL.properties` to match (see phase 4, item 6).
4. Startup order: `init` runs on first start only. For an existing volume, run `docker compose exec postgres
   /db-scripts/setup.sh init` once, then `setup.sh grants` after each migrating deployment.
5. Docs: update `webapp/db/postgres/README.md` and the "Docker / PostgreSQL" section in `README.adoc`.

### Phase 6: verification

- Scripts: `setup.sh init` then `init` again (idempotent), `setup.sh verify` output matches the policy, and
  runtime DDL is denied (already covered by manual checks in phase 1).
- Cross-appspace reads: insert rows for appspaces A and B. Confirm that with `app.current_appspace = A` only A's
  rows are returned, and that an unset setting returns no rows.
- Cross-appspace writes: `INSERT` or `UPDATE` with another appspace's ID fails the `WITH CHECK` clause.
- Unique constraints: the same natural key in two appspaces is allowed.
- Pool reuse: run two transactions on one pooled connection (A then B) and confirm the second sees only B.
- EclipseLink: `em.find` for the same ID in A and B returns different results (cache isolation). A read outside
  a transaction follows the chosen policy.
- Index use: `EXPLAIN` on a filtered query shows an index scan with `appspace_id` leading.
- Regression: H2 default profile and the existing SQL Server profile are unchanged.

## Open items

- Appspace source: decide between options A to E (phase 3).
- Default appspace for backfill (phase 2, step 2).
- Whether Causeway system schemas need RLS.
- Whether migrations need a documented bypass or a per-migration `set_config`.
- The `SQLSERVER` profile is unchanged and is not covered by this plan.
