# PostgreSQL row-level security and EclipseLink multi-appspace plan

## Task

Enable PostgreSQL row-level security (RLS) for the `causeway-app-simpleapp` webapp, using EclipseLink
multi-tenancy (appspace isolation), so that data belonging to one appspace cannot be read or written through
another.

Requirements agreed so far:

- Use PostgreSQL RLS as the enforcement layer, with EclipseLink `@Multitenant` (multi-appspace mapping) as defence in depth.
- The application connects as a non-superuser runtime role. Schema changes run as a separate migrator role (Flyway).
- Setup scripts run on a standard PostgreSQL server and in the `postgres:17` Docker image.
- The Docker deployment is a docker-compose stack (app plus PostgreSQL).
- Schema is managed by Flyway migrations for PostgreSQL. EclipseLink DDL generation stays off.
- Only application tables are in scope (`simple.SimpleObject`, the new `simple.appspace_registry`, and future
  application entities). Causeway system tables are not.
- Each appspace is registered in an `appspace_registry` table, which gives it a UUID, a display name, and a
  URL-safe slug.

## Terminology

An **appspace** is the same idea as a **tenant**. The database column is `appspace_id`, the session setting
is `app.current_appspace`, and the identifier type is `UUID`. This document and the scripts use "appspace".
`@Multitenant` and `@TenantDiscriminatorColumn` are EclipseLink API names and are kept as they are.

An **appspace slug** is the URL-safe, unique name for an appspace (used as a subdomain label or path segment).

## Revision log

- Roles renamed: `simpleapp_migrator` → `appuser_migrator`, `simpleapp_runtime` → `appuser_runtime`.
- Policy renamed: `appspace_isolation` → `appspace_isolation_policy`.
- New phase 2: `appspace_registry` table, its seed row, slug resolution, and access rules.
- Later phases renumbered (old phases 2 to 6 are now 3 to 7). Cross-references are updated.
- Function renamed: `resolve_appspace` → `func_resolve_appspace`.
- New section "Session and permissions integration (proposals)" added before the open items.
- Phase 2 implemented (database side): registry migration, grants, provisioning script, verify checks.
- Phase 3 implemented: migration `V2026.12.05.10.05__add_appspace_rls_simple_SimpleObject.sql` (column, backfill,
  foreign key, keys, RLS policy). Tested in `postgres:17`.

## Outcome of this phase

Delivered:

- Role and database setup scripts in `webapp/db/postgres/` (`01-roles.sql`, `02-database.sql`, `03-grants.sql`,
  `04-verify.sql`, `setup.sh`), with a README.
- The scripts are idempotent, take passwords from the environment, and run unchanged on a standard PostgreSQL
  server and in the `postgres:17` Docker image.
- Tested in `postgres:17`: init, re-run with rotated passwords, Flyway migrations applied as the migrator, and
  runtime privileges (DML allowed, DDL and `flyway_schema_history` denied).

Delivered in phases 2 and 3: the appspace registry and the RLS policy on `simple.simpleobject`.

Not delivered yet (see the phases below): EclipseLink listener, entity changes, application datasource split,
and docker-compose wiring.

The scripts and README use the `appuser_*` role names (renamed in phase 2).

## Current state (baseline)

- Flyway migrations live in `webapp/src/main/resources/db/migration/POSTGRESQL/`. Schemas are `simple` and the
  `causewayExt*` schemas, which are lowercased on creation.
- `simple.SimpleObject` is the only application table. It has no `appspace_id` column.
- The application connects as `POSTGRES_USER` (`simpleapp`), which is a superuser in the Docker image. RLS does
  not apply to superusers, so RLS is not yet active.
- EclipseLink DDL generation is off for the `POSTGRESQL` profile.
- Causeway secman already has a tenancy concept: `causewayextsecman.ApplicationTenancy` (hierarchical `PATH`) and
  `ApplicationUser.ATPATH`. This is a candidate input to the appspace-source decision in phase 4. It is not an
  appspace ID and is not used by RLS.

## Roles

| Role | Used by | Attributes | Rights |
|---|---|---|---|
| `appuser_migrator` | Flyway, deployment, provisioning | `LOGIN NOSUPERUSER NOBYPASSRLS` | Owns the database and schemas |
| `appuser_runtime` | Application at runtime | `LOGIN NOSUPERUSER NOBYPASSRLS` | DML only, no DDL, no ownership, no direct access to the registry table |

The migrator is the table owner. Owners bypass RLS unless `FORCE ROW LEVEL SECURITY` is set, so phase 3 sets
`FORCE` on appspace tables. The migrator then also sees filtered rows in data migrations (see phase 3).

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

### Phase 2: appspace registry (done)

The registry is the directory of appspaces. It holds the UUID, display name, description and slug for each
appspace. It is not itself an appspace-scoped table, so it is not covered by the RLS policy in phase 3.

Delivered:
- Role rename applied to the scripts and README (step 1).
- Migration `V2026.12.05.10.00__create_table_appspace_registry.sql`: table, seed row, `func_resolve_appspace`,
  and `REVOKE ALL FROM PUBLIC` on the function (steps 2, 3, 4 DB rules, 6).
- `03-grants.sql` step 7: revokes all table and identity-sequence access on the registry from the runtime role,
  and grants `EXECUTE` on the function (step 7). Runs after the default-privilege and existing-object grants.
- `appspace-provision.sql` (step 8): run as the migrator. Refuses reserved slugs in SQL, so the reserved list is
  kept in two places (here and in the application). Default status `PENDING`.
- `04-verify.sql`: registry privilege checks.

Deviations and decisions:
- `func_resolve_appspace` returns a row whatever the status. The application decides what `PENDING`,
  `SUSPENDED` and `ARCHIVED` mean (step 5 and open items). The step 5 wording, "does not resolve", is not
  enforced in SQL.
- The application-side reserved-slug list and the resolver in Java are not written yet. Phase 2 covers the
  database side only.
- Tested in `postgres:17`: init on an empty database; migrations applied as the migrator; grants run twice;
  runtime role gets `permission denied` on the registry and its sequence, and resolves `acme` through the
  function; provisioning accepts `acme` and `beta`, refuses `admin` (reserved), `Acme_X` (CHECK) and a duplicate
  slug (unique). Test container removed.

1. Rename the roles in `01-roles.sql`, `03-grants.sql`, `setup.sh`, `webapp/db/postgres/README.md` and
   `.env.example` (`appuser_migrator`, `appuser_runtime`).

2. Add a migration in `db/migration/POSTGRESQL/`, for example `V<date>__appspace_registry.sql`, run as the migrator:

```sql
CREATE TABLE simple.appspace_registry (
    registry_id   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    appspace_id   UUID          NOT NULL UNIQUE,      -- alternate key, referenced by app tables
    slug          VARCHAR(63)   NOT NULL UNIQUE,      -- URL-safe subdomain label or path segment
    display_name  VARCHAR(120)  NOT NULL,             -- shown in the UI
    description   VARCHAR(1000),                      -- shown in the UI
    status        VARCHAR(16)   NOT NULL DEFAULT 'PENDING',
    time_zone     VARCHAR(64)   NOT NULL DEFAULT 'UTC',
    locale        VARCHAR(16)   NOT NULL DEFAULT 'en',
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version       INTEGER       NOT NULL DEFAULT 0,   -- JPA @Version, optimistic locking
    CONSTRAINT appspace_registry_slug_chk
        CHECK (slug ~ '^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$'),
    CONSTRAINT appspace_registry_status_chk
        CHECK (status IN ('PENDING', 'ACTIVE', 'SUSPENDED', 'ARCHIVED'))
);
```

3. Seed the default appspace with a fixed, documented UUID (`00000000-0000-0000-0000-000000000001`, slug
   `default`, status `ACTIVE`). Phase 3 uses this row to backfill existing data, so the foreign key has a real
   target. Whether the seed stays in production is an open item.

4. Slug rules:
   - Lowercase letters, digits and hyphens. 1 to 63 characters. No leading or trailing hyphen. The DB `CHECK`
     enforces this.
   - Reserved slugs are rejected by the application, not the DB. Initial list: `www`, `api`, `admin`, `app`,
     `static`, `assets`, `login`, `logout`, `health`, `actuator`, `default`. The list lives in one place in code.
   - Slugs are immutable once the appspace is `ACTIVE`, because URLs and bookmarks depend on them. Changing one
     is a provisioning action, not a normal update.

5. Status meaning (proposed, to confirm):
   - `PENDING`: provisioned, not yet live. Slug does not resolve for users.
   - `ACTIVE`: resolves and accepts requests.
   - `SUSPENDED`: resolves but every request is refused (for example, HTTP 403).
   - `ARCHIVED`: does not resolve. Data is kept. Deletion is not supported, so the FK in phase 3 blocks it.

6. Resolving a slug to an appspace UUID. This lookup runs before `app.current_appspace` is set, so RLS cannot
   help. Recommended approach, a `SECURITY DEFINER` function owned by the migrator:

```sql
CREATE FUNCTION simple.func_resolve_appspace(p_slug text)
RETURNS TABLE (appspace_id uuid, status varchar)
LANGUAGE sql STABLE SECURITY DEFINER
SET search_path = pg_catalog, simple
AS $$
    SELECT r.appspace_id, r.status
      FROM simple.appspace_registry r
     WHERE r.slug = p_slug;
$$;
REVOKE ALL ON FUNCTION simple.func_resolve_appspace(text) FROM PUBLIC;
```

   The runtime role gets `EXECUTE` on this function only. It cannot read the registry table directly, so it
   cannot list other appspaces' names or descriptions. The alternative (`SELECT` on the table without RLS) is
   simpler but exposes every name and description to the runtime role. It is not recommended.

7. Grants (`03-grants.sql`): `ALTER DEFAULT PRIVILEGES` would give `appuser_runtime` DML on the new registry table
   automatically. The grants script must explicitly `REVOKE ALL ON simple.appspace_registry FROM appuser_runtime`
   after the table is created, and `GRANT EXECUTE ON FUNCTION simple.func_resolve_appspace(text) TO appuser_runtime`.

8. Provisioning: creating, renaming, suspending or archiving an appspace is done by the migrator, not the runtime
   role. For now this is a psql script (`webapp/db/postgres/appspace-provision.sql`, taking `slug`, `display_name`
   and `description` as variables). A UI or admin API is a later decision.

9. Foreign key: every appspace-scoped table in phase 3 references `simple.appspace_registry (appspace_id)` with
   `ON DELETE RESTRICT`. This means no row can point at an unknown appspace.

### Phase 3: schema and RLS (Flyway migration) (done)

Migration `V2026.12.05.10.05__add_appspace_rls_simple_SimpleObject.sql` in `db/migration/POSTGRESQL/`, run as the
migrator after the phase 2 migration. The steps run in this order: the backfill must happen before `FORCE`, because
the policy applies only to `appuser_runtime`, so the migrator would see no rows once `FORCE` is set.

Delivered:
- Column `appspace_id UUID`, no default, so a missing appspace fails rather than using the default appspace.
- Backfill with the phase 2 default UUID, then `NOT NULL`, then foreign key `simpleobject_appspace_fk` to the
  registry, `ON DELETE RESTRICT`.
- Keys: primary key `(appspace_id, id)` and unique `(appspace_id, name)`, replacing the single-column primary key
  and the `name` unique constraint. These also serve as the `appspace_id`-leading indexes. The plan's example
  `(appspace_id, created_at)` is not used because `simple.SimpleObject` has no `created_at` column.
- `ENABLE` and `FORCE ROW LEVEL SECURITY`, and the fail-closed `appspace_isolation_policy`.

Tested in `postgres:17` with a pre-existing row (backfilled to the default appspace): runtime sees no rows without
the setting; the default appspace sees the backfilled row; cross-appspace insert and update are refused; the same
name is allowed in two appspaces and refused inside one; an unknown appspace is refused by the foreign key; a setting
from a committed transaction does not leak to the next transaction; the registry stays unreadable to the runtime role
and deleting the default appspace is refused. Flyway itself was not run: the migrations were applied with `psql`
in filename order.

Consequence: the migrator sees zero rows in `simple.simpleobject` (no policy applies to it). Data migrations must
set `app.current_appspace` before touching appspace tables, or use a documented bypass (open item).

Original steps (kept for reference):

1. Add `appspace_id UUID` to each application table (starting with `simple.SimpleObject`).
2. Backfill existing rows with the default appspace UUID from phase 2, then set `NOT NULL`. Add the foreign key
   to `simple.appspace_registry (appspace_id)`.
3. Composite indexes with `appspace_id` first, for example `(appspace_id, created_at)`, so the RLS predicate
   does not cause full scans.
4. Unique and primary-key constraints include `appspace_id`. PostgreSQL unique checks ignore RLS, so this
   prevents one appspace inferring another's data from duplicate-key errors.
5. `ALTER TABLE ... ENABLE ROW LEVEL SECURITY` and `ALTER TABLE ... FORCE ROW LEVEL SECURITY`.
6. A fail-closed policy:

```sql
CREATE POLICY appspace_isolation_policy ON simple.simpleobject
    FOR ALL TO appuser_runtime
    USING      (appspace_id = NULLIF(current_setting('app.current_appspace', true), '')::uuid)
    WITH CHECK (appspace_id = NULLIF(current_setting('app.current_appspace', true), '')::uuid);
```

If the setting is unset or empty, the comparison is NULL and no rows match, so the query fails closed.

Notes:
- The registry table is not under this policy (see phase 2). Causeway system schemas are not covered by this phase.
  Decide later whether they need RLS.
- Data migrations that run as the migrator are filtered once `FORCE` is set. Such migrations must set
  `app.current_appspace` themselves or run with a documented bypass.
- The `flyway_schema_history` table is never granted to the runtime role.

### Phase 4: appspace source (decision needed)

Options for where the current appspace comes from. Recommendation to be agreed before implementation.

| Option | How it works | Pros | Cons |
|---|---|---|---|
| A. Request header | A servlet filter reads an `X-Appspace-Id` header and stores it in a ThreadLocal or `ScopedValue`. | Simple, quick to test. | Trusts the client. Only acceptable behind an authenticating gateway. |
| B. Authenticated principal mapping | Map the logged-in user to one or more appspaces (for example via `ApplicationUser` or a new `user_appspace` table that references the registry). | Server-side, cannot be spoofed by the client. | Needs a user-to-appspace mapping. Causeway `ATPATH` could be reused or replaced. |
| C. Token claim | Read an `appspace` claim (UUID or slug) from a signed JWT or OIDC token. | Standard, works with external identity providers. | Needs token issuing and validation to be set up. |
| D. Per-appspace database role | Use `SET ROLE` or a per-appspace login so RLS and grants separate appspaces. | Strongest isolation, enforced without the app setting a variable. | Many roles and pool configurations. Harder to manage. |
| E. Per-appspace datasource or schema | One pool or schema per appspace. | Strongest isolation, simplest reasoning. | Operationally heavy and does not scale to many appspaces. |

With the registry in place, the request's appspace is resolved in two steps:

1. The source gives a slug (from the subdomain or path) or a UUID (from a token or header).
2. A slug is resolved to a UUID with `simple.func_resolve_appspace` (phase 2). `SUSPENDED` and `ARCHIVED` are refused
   before any data access.

A combined option is worth considering, to be decided: the URL slug is a routing hint only, and it is accepted
only if the authenticated principal (option B or C) is allowed to use that appspace. This avoids trusting the
client-supplied value alone.

The phase 5 hook is the same for A, B and C: it reads the resolved appspace UUID from a single provider.
Option D or E would change the phase 5 design.

### Phase 5: EclipseLink hook and caching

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
6. Spring wiring: the app datasource uses `appuser_runtime`. Flyway uses `appuser_migrator` through
   `spring.flyway.user` and `spring.flyway.password`. The registry resolver uses the runtime role through
   `simple.func_resolve_appspace` only.

### Phase 6: Docker deployment

Current `docker-compose.yml` still uses the admin login for the app and does not run the scripts. Changes:

1. `postgres` service: mount `./db/postgres` at `/db-scripts` (read-only), mount `db/postgres/setup.sh` at
   `/docker-entrypoint-initdb.d/00-setup.sh`, and set `SQL_DIR=/db-scripts`.
2. Add `PG_MIGRATOR_PASSWORD`, `PG_RUNTIME_PASSWORD` and optional role names (`PG_MIGRATOR_ROLE` default
   `appuser_migrator`, `PG_RUNTIME_ROLE` default `appuser_runtime`) to `.env.example`. Keep `.env` git-ignored.
3. `app` service: `POSTGRES_USER` becomes the runtime role and a separate `FLYWAY_USER`/`FLYWAY_PASSWORD`
   pair becomes the migrator. Update `application-POSTGRESQL.properties` to match (see phase 5, item 6).
4. Startup order: `init` runs on first start only. For an existing volume, run `docker compose exec postgres
   /db-scripts/setup.sh init` once, then `setup.sh grants` after each migrating deployment.
5. Provisioning in Docker: run `appspace-provision.sql` through `docker compose exec postgres` with the migrator
   role. It is not run automatically.
6. Docs: update `webapp/db/postgres/README.md` and the "Docker / PostgreSQL" section in `README.adoc`.

### Phase 7: verification

- Scripts: `setup.sh init` then `init` again (idempotent), `setup.sh verify` output matches the policy, and
  runtime DDL is denied (already covered by manual checks in phase 1).
- Registry: duplicate `slug` and duplicate `appspace_id` are rejected. A slug with uppercase, spaces or a leading
  hyphen is rejected by the `CHECK`. A reserved slug is rejected by the application.
- Resolution: `func_resolve_appspace` returns the row for an existing slug and no rows for an unknown one. A
  `SUSPENDED` or `ARCHIVED` appspace is refused by the application.
- Registry access: `appuser_runtime` cannot `SELECT`, `INSERT`, `UPDATE` or `DELETE` on `simple.appspace_registry`,
  and can `EXECUTE` `func_resolve_appspace` only.
- Foreign key: inserting an app row with an `appspace_id` not in the registry fails.
- Cross-appspace reads: insert rows for appspaces A and B. Confirm that with `app.current_appspace = A` only A's
  rows are returned, and that an unset setting returns no rows.
- Cross-appspace writes: `INSERT` or `UPDATE` with another appspace's ID fails the `WITH CHECK` clause.
- Unique constraints: the same natural key in two appspaces is allowed.
- Pool reuse: run two transactions on one pooled connection (A then B) and confirm the second sees only B.
- EclipseLink: `em.find` for the same ID in A and B returns different results (cache isolation). A read outside
  a transaction follows the chosen policy.
- Index use: `EXPLAIN` on a filtered query shows an index scan with `appspace_id` leading.
- Regression: H2 default profile and the existing SQL Server profile are unchanged.

## Session and permissions integration (proposals)

These steps connect the appspace to the user session and to permissions. None is decided yet. They build on
phases 4 and 5.

1. **Binding the appspace to the session.** At login, the server records the user's current appspace in the
   HTTP session (or in the token claims for option C). Each request then reads the appspace from the session,
   not from a client-supplied value, unless the combined routing-hint option is chosen (phase 4).

2. **User-to-appspace membership.** Add `simple.appspace_membership` (`appspace_id` FK to the registry,
   `user_id` referencing the Causeway user, `role`, `granted_at`, `granted_by`), with a unique key on
   `(appspace_id, user_id)`. The membership table is registry data, so the runtime role reads it only through a
   `SECURITY DEFINER` function, the same as the registry. Users with no membership are refused.

3. **Roles within an appspace.** Define a small set of appspace roles (for example `APPSPACE_ADMIN`,
   `APPSPACE_MEMBER`, `APPSPACE_VIEWER`). Causeway's own role and permission model (`ApplicationRole`,
   `ApplicationPermission`) still decides what each action may do. The appspace role only decides which
   appspace the user can act in. Keep the two separate to avoid duplicating rules.

4. **Where the check runs.** Check membership once, when the appspace is bound to the session, and again in the
   phase 5 hook before `set_config` is called. Do not check per query. Each request then carries one verified
   appspace UUID to the database.

5. **Switching appspaces.** A user who belongs to several appspaces switches through an explicit endpoint. The
   server re-checks membership, updates the session, and clears any cached tenant state. Switching never
   happens implicitly from a URL alone.

6. **Session expiry and revocation.** Removing a membership or suspending an appspace must take effect on the
   next request, not only at the next login. Options: a short session timeout, or a membership version stored in
   the session and compared on each request.

7. **Audit logging.** Record each login-time binding, each switch, and each refused access (user, requested
   slug or UUID, appspace status, reason, timestamp). Store it in an append-only table in a separate schema the
   runtime role can insert into but not update or delete from. This table is not under the RLS policy.

8. **Enforcement point: app or database.** The app enforces membership, and RLS enforces that a query can only
   see its own appspace. The database does not know users, so it cannot be the only check. The combined model is
   the baseline. A later option is to pass the user ID into the session as `app.current_user` and use it in
   policies for user-level rules, but only if a concrete need appears.

9. **Interaction with Causeway secman.** Causeway's `ApplicationUser` and `ApplicationTenancy` (`ATPATH`) are
   a hierarchy, not an appspace. Options: (a) keep them as they are and map each appspace to one `ATPATH` root;
   (b) replace `ATPATH` with membership; (c) keep both and check each. Option (a) is the least change, option
   (b) the cleanest. Decide before phase 4.

10. **Tests.** Add tests for: a user with no membership is refused; a membership removed mid-session is refused on
    the next request; a suspended appspace is refused for members; a user switching appspaces sees only the new
    appspace's rows; and the audit row is written for a refused access.

## Open items

- Appspace source: decide between options A to E (phase 4), and whether to use the combined routing-hint option.
- Membership model: option (a), (b) or (c) for Causeway `ATPATH` (session section, step 9).
- Session expiry and revocation: short timeout, or membership version per request (session section, step 6).
- Default appspace seed: keep the fixed-UUID `default` row in production, or remove it after backfill.
- Status semantics: confirm the meaning of `PENDING`, `ACTIVE`, `SUSPENDED` and `ARCHIVED` (phase 2, step 5).
- Reserved slug list: confirm the list and where it lives (phase 2, step 4).
- Slug routing: subdomain, path segment, or both (affects DNS and reverse-proxy setup).
- Registry schema: keep `simple.appspace_registry`, or move registry tables to a dedicated `appspace` schema.
- Provisioning interface: psql script for now; decide on UI or admin API later.
- Whether Causeway system schemas need RLS.
- Whether migrations need a documented bypass or a per-migration `set_config`.
- The `SQLSERVER` profile is unchanged and is not covered by this plan.
