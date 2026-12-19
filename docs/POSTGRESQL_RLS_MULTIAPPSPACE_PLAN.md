# PostgreSQL row-level security and EclipseLink multi-appspace plan

> Naming note (18 Dec 2026): the directory schema `appspaces_control` is renamed to `appspaces_directory` (migration `V2026.12.19.10.00`, PostgreSQL only). The text uses the current name. References to the old name are historical (dated 6 to 17 Dec 2026): commits, migration file names, and the SQL Server profile, which is not renamed.

## Task

Enable PostgreSQL row-level security (RLS) for the `causeway-app-simplemultitenancy` webapp, using EclipseLink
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
The default appspace has the slug `appspace000` (decided 18 Dec 2026; it was `default` before). Slugs such as
`appspace000` and `appspace001` are names only. They do not name a schema. Schema per appspace is a separate
decision and is not made by this change (see "Making the schema dynamic").

## Revision log

- 18 Dec 2026 (recovery): the spike note's F3 finding (the `AuthenticationManager` map grows on every bearer request) is
  verified against all Causeway 3.6.0 sources. `closeSession` has one caller, the REST logout. This is a defect in the
  current code, so its fix is a separate small change, to be confirmed. Added the Secman sub-project proposal
  `APPSPACE_SECMAN_SUBPROJECT_PROPOSAL.md` (options A, B and C, recommended B, decisions S1 to S3). Nothing was moved.
- 18 Dec 2026: phase 0 spike of the Causeway bearer path, `APPSPACE_CAUSEWAY_BEARER_SPIKE.md`. Steps 3 and 8 of the
  identity section corrected to the built tables. Found: the verifier refuses login tokens (no `appspace_id`), the
  per-request `AuthenticationManager` map is never cleared on the bearer path, and `membership_version` is not returned.
  No code or schema changed.
- 18 Dec 2026: added the phased implementation proposal for "Identity and token integration (proposals)" in
  `APPSPACE_IDENTITY_TOKEN_IMPLEMENTATION_PLAN.md`, linked from the identity section. It records that steps 3 and 8 are
  partly built (`appspaces_directory.appspace_membership` and `access_audit`), so the step 3 table name in the identity
  section is out of date. No code or schema changed.
- 18 Dec 2026: the default appspace slug is `appspace000` (decision 16). Migration `V2026.12.18.10.00` renames the slug
  from `default`. The UUID `00000000-0000-0000-0000-000000000001` is unchanged, and so is `eclipselink.appspace.default-id`.
  The historical entries below that say `default` for the slug are kept as they were written. Schema per appspace is a
  separate decision (decision 17), so `appspace000` and `appspace001` are slugs only, not schema names. The reserved list
  and the RLS and pool test scripts now use `appspace000`.
- Open items re-verified against `indeftly-appspace` (17 Dec 2026). Still open: break-glass named owner (no name in either repo), `external_subject` (the code comment says it is added only with an external IdP), membership query cost (not measured), sudo bypass enforcement, cookie `Secure` default, cookie-path grace and expiry, bridge trust-boundary test, and the RLS script in CI (no `.github` workflow in either repo). Corrected the bridge row, which wrongly said there was no behavioural test.
- 4B status and open items checked against code (17 Dec 2026). The bridge class is `CausewayBearerAuthenticator` and its
  test `CausewayBearerAuthenticator_Test` is in `indeftly-appspace-causeway-core`, not this repo. Added open rows for the
  break-glass named owner, bridge behavioural test, membership query cost, sudo bypass enforcement, cookie `Secure` flag,
  cookie-path grace and expiry, and the RLS script in CI. Phase 4B is not complete.
- Names corrected to the prefix rule (16 Dec 2026): database roles use `approle_`, database logins use `appuser_`, Secman roles use `approlesm_`, Secman users use `appusersm_`. Exceptions, not renamed: Secman role `simple-superuser` (also in `vehicle-passbook-parent`) and test users `alice` and `sven`. Final
  names: `appuser_migrator`, `appuser_runtime` (logins), `appusersm_jobrunner` (Secman user), `approlesm_jobrunner` (Secman role),
  `approle_admin` and `approle_approver` (reserved group roles, not created), `appuser_auditor` (login) and `approle_auditor`
  (group role). An interim `approle_migrator`/`approle_runtime` rename made earlier on 16 Dec was reverted the same day. Migrations
  were edited and two were renamed, so checksums change. Existing databases must be recreated, or have the jobrunner user and role renamed and `flyway repair` run. Dated test evidence keeps the old names.
- Roles renamed: `simpleapp_migrator` → `appuser_migrator`, `simpleapp_runtime` → `appuser_runtime` (earlier rename).
- Policy renamed: `appspace_isolation` → `appspace_isolation_policy`.
- New phase 2: `appspace_registry` table, its seed row, slug resolution, and access rules.
- Later phases renumbered (old phases 2 to 6 are now 3 to 7). Cross-references are updated.
- Function renamed: `resolve_appspace` → `func_resolve_appspace`.
- New section "Session and permissions integration (proposals)" added before the open items.
- Phase 4 and the session section rewritten for separate REST clients (web, iOS, Android): scoped access token
  per appspace via an exchange endpoint, path option for multi-appspace views, header option rejected. The section
  is renamed "Identity and token integration (proposals)".
- Phase 2 implemented (database side): registry migration, grants, provisioning script, verify checks.
- Phase 3 implemented: migration `V2026.12.05.10.05__add_appspace_rls_simple_SimpleObject.sql` (column, backfill,
  foreign key, keys, RLS policy). Tested in `postgres:17`.
- Dynamic schema spike (7 Dec 2026): EclipseLink 4.0.9 schema-per-tenant policy reviewed. It does not rewrite table
  names and conflicts with `@Table(schema)`, so the `search_path` option is kept. See "Making the schema dynamic".
- Interim fix (not a phase): `SimpleObject` maps `appspace_id` (non-updatable), defaulted to the default appspace on
  persist. SQL Server migration `V2026.12.05.10.10` adds the column there. The PostgreSQL JDBC URL adds
  `stringtype=unspecified` so the UUID binds to the `uuid` column. Verified: insert and delete on `postgres:17`.
- 7 Dec 2026: EclipseLink schema-discriminator spike done (source review, EclipseLink 4.0.9 from the Causeway 3.6.0
  BOM). Result: `SchemaPerMultitenantPolicy` does not qualify table names and conflicts with `@Table(schema)`. Option 1
  (`search_path`) kept. Requirements recorded: documented, static stays valid, dynamic is configurable with static
  default. The endpoint prefix was confirmed and the Basic-auth and Wicket checks were run earlier the same day.
- Phase 4B added: Causeway integration for the token design, and an internal Admin UI plan (proposals, not
  implemented). Decisions recorded: `ATPATH` option (c); Wicket disabled for client deployments and used only for the
  Admin UI; Basic auth disabled for client deployments; local Secman identity for a pilot; no cross-appspace operator
  view by default.
- Endpoint paths changed from `/v1/appspaces/...` to `/api/v1/appspaces/...` everywhere in this document. Checked
  for collisions: the webapp mounts Causeway at `/restful`, `/wicket`, `/graphql`, `/graphiql` and `/swagger-ui`, and
  no custom `/api` mapping exists in `webapp/src`. No collision found.
- Interim fix verified live on `postgres:17` through Restful Objects: insert stored the default appspace UUID
  (`00000000-0000-0000-0000-000000000001`) and delete succeeded. Without `stringtype=unspecified` the insert failed
  because EclipseLink bound `appspace_id` as `varchar`.
- README "Docker / PostgreSQL" section added (`8a4436a`). `docker compose config` validates.
- Git: `origin` is `https://github.com/dentoneast/causeway-app-simplemultitenancy.git`. Local `origin/main` exists
  at `bb3f8fd`. Later commits `4f18ac7` (artifact rename) and `bb3f8fd` (Java target downgraded to 17) are the
  current baseline.
- `webapp/Dockerfile` aligned to Java 17 (`maven:3.9-eclipse-temurin-17`, `eclipse-temurin:17-jre`), matching the
  build target. Not yet built with Docker.
- Jib base image in `webapp/pom.xml` aligned to `eclipse-temurin:17-jdk-alpine`. Built locally on 9 Dec 2026 (step 6).
- Tenancy storage model analysed (shared schema with RLS, schema per appspace, database per appspace). Shared schema
  kept as default; the other two are recorded as options, not implemented. Checked: `SimpleObject` hard-codes its
  schema via `@Table(schema = SimpleModule.SCHEMA)`.
- Dynamic schema selection analysed (no code changes). Options: `search_path` per transaction, EclipseLink schema
  discriminator (needs a spike), or static persistence units (rejected). Recorded in the tenancy section.
- Phase 4 executed as a decision record: the recommended scoped access token is adopted as the appspace source, with
  the path option kept for multi-appspace views and the header option rejected. No code changed. The exchange endpoint
  itself is not implemented yet (identity section, step 2, and phase 5).
- Phase 4B executed in part: static spike of step 1 against the Causeway 3.6.0 jars, then a running spike of the
  bearer path on the webapp (port 8081, H2, spike code uncommitted under `custom/spike/`). Results are under step 1.
  Findings are recorded under "Spike results" in Phase 4B. The 4B decisions were wrongly described as adopted; they
  remain recommendations until confirmed. Implementation of steps 2 to 8 is not started.
- Plan update committed (`2660816`). Spike code committed as-is (`de9fa24`), then renamed and cleaned up (`8d66815`).
  The spike is the base for the implementation, not a throwaway. Package is now `domainapp.webapp.custom.auth`:
  `BearerTokenFilter`, `BearerTokenAuthenticationStrategy`, `BearerAuthenticator`, `BearerAuthenticationRequest`,
  `SecmanAuthenticatorConfig`, `PilotTokenVerifier`. The stale "reverted after the run" config comment is replaced.
  Compiles offline (`mvn -o -q compile`). The running instance on port 8081 was not restarted, so the rename is
  compile-verified only.
- Decision: the pilot stub (static token `spike-token-secman-admin`, verified by `PilotTokenVerifier`) stays until the
  identity source is decided. A signed token (step 3) is not implemented yet.
- Rename check on the running webapp failed at startup, before any bearer check ran. Flyway migration
  `V2026.12.05.10.05__add_appspace_rls_simple_SimpleObject.sql` failed at line 42 (`CREATE POLICY ... TO appuser_runtime`)
  with `ERROR: role "appuser_runtime" does not exist` (SQL state 42704). Tomcat did not start, so the Restful Objects
  filter also reported `require an init-param of 'whenNoSession'`. This is a knock-on error, not a cause. The config
  line `causeway.viewer.restfulobjects.authentication.strategy-class-name -> domainapp.webapp.custom.auth.BearerTokenAuthenticationStrategy`
  was in the log, so the renamed class is configured.
- Cause: `db/postgres/01-roles.sql` creates the roles, but the `postgres` container ignored `/docker-entrypoint-initdb.d/*`
  (the scripts were never mounted or run), so the role did not exist when Flyway ran.
- Fix applied and verified by a running stack on 18 Dec 2026 (Phase 6): `docker-compose.yml` mounts `./db/postgres` at `/db-scripts` and
  `setup.sh` into `/docker-entrypoint-initdb.d`, with `SQL_DIR`, `PG_MIGRATOR_PASSWORD` and `PG_RUNTIME_PASSWORD`. `setup.sh`
  is executable. `.env.example` and `db/postgres/README.md` are updated. Init scripts run only on an empty data directory,
  so the volume must be reset (`docker compose down -v`).
- Resolved in Phase 6 (18 Dec 2026): the app connects as `appuser_runtime` and Flyway as `appuser_migrator`, so RLS applies
  in compose. The guarded in-migration `CREATE ROLE` option was not chosen.
- 11 Dec 2026: live verification of the 4B auth work on the running compose stack (see "Live verification, 11 Dec 2026"
  under step 8). Migration `V2026.12.11.10.00` (membership and access audit) applied. The membership matrix passed for
  REST and GraphQL, including the A-then-B isolation check, revoke and re-grant, and the audit table. One deviation: `/wicket/`
  returned 404 with a bearer, not 302. It is recorded there and the spike expectations were not edited. The live run also
  needed Secman roles for the test user (test data, not a code change).
- 12 Dec 2026: `/wicket/` deviation explained. Not a regression. `AdminUiGateFilter` (commit `34420b4`, decision 8 Dec 2026,
  Admin UI placement A1) returns 404 for `/wicket/**` unless the `ADMIN_UI` profile is active. With `ADMIN_UI` added
  (`SPRING_PROFILES_ACTIVE=POSTGRESQL,ADMIN_UI`), `/wicket/` with a bearer returns 302 to `/wicket/signin`, as the spike
  expected. The default client config returns 404. No code or spike expectation changed.
  - Runtime action to enable the Admin UI: set `SPRING_PROFILES_ACTIVE=POSTGRESQL,ADMIN_UI` on the `app` service in
    the compose environment (or in `webapp/.env`), then recreate the container (`docker compose up -d app`). This is
    read by Spring when the app starts. The profile is not compiled into the jar.
  - Build file unchanged: `webapp/pom.xml` line 280 stays `<value>POSTGRESQL</value>`. That value is the activation
    for the Maven profile `jdbc-postgresql`, which adds the PostgreSQL JDBC driver and `flyway-database-postgresql`.
    Changing it to `POSTGRESQL,ADMIN_UI` would not match a plain `-Dspring.profiles.active=POSTGRESQL` build and would
    drop the driver. The Admin UI is therefore a deployment setting, not a build setting.
  - Revert: remove `ADMIN_UI` from `SPRING_PROFILES_ACTIVE` and recreate `app`. The default client config then
    returns 404 for `/wicket/`. The effect on `/restful` and `/graphql` was not re-tested after the revert.
  - Scope: the Admin UI is for internal operators only. Enabling it on a client-facing deployment is outside the
    Phase 4B decisions (Wicket disabled for client deployments).
- Phase 4B status recorded (12 Dec 2026): the phase heading changed from "proposals, not implemented"; a per-step
  status table was added. Step 7 is done for the tested paths, step 5 is not built, and steps 2, 3, 4, 6 and 8 are
  partial. The `/restful/` pooled-connection case was run live. Basic auth returns 401 on the running app. The 5 and
  6 Dec Basic rows are historical. No code was changed.
- Rename verification (5 Dec 2026, port 8080): all status-code checks matched the spike (bearer 200, no header 401, wrong
  bearer 401, `/wicket/` 302, Basic 200 and 401). Not a full pass yet: the spoofed-header check needs a bearer token, and
  the body content and startup log were not checked. See the result under Phase 4B step 8.

- Open items re-verified (6 Dec 2026): two items moved to "Resolved open items" (appspace source, Causeway bearer
  support). Role creation and rename verification stay open because the postgres volume predates the init fix and
  its init scripts were skipped. Basic auth and the endpoint prefix stay open (see "Resolved open items").
- Registry moved to its own schema (6 Dec 2026, migration `V2026.12.06.10.05__move_appspace_registry_to_appspaces_control.sql`).
  `appspace_registry` and `func_resolve_appspace` now live in `appspaces_directory`, separate from tenant tables in `simple`.
  Earlier phase text still says `simple.appspace_registry` and `simple.func_resolve_appspace`; read those as
  `appspaces_directory.appspace_registry` and `appspaces_directory.func_resolve_appspace`. The scripts
  (`03-grants.sql`, `04-verify.sql`, `appspace-provision.sql`, `db/postgres/README.md`) are updated.
  Verified in a rolled-back transaction on the running database: the foreign key from `simple.simpleobject` follows the
  table; the default row (slug `default` at the time) reads `ACTIVE` and `SHARED`; `appuser_runtime` resolves the slug and cannot read the table.
  Not yet applied to a running app: the migration takes effect when the webapp is rebuilt and started.
- 8 Dec 2026: bridge trust boundary and migration bypass closed by review (see "Resolved open items"). Causeway system
  schemas decided: kept unchanged, intended for the admin UI or very limited secured access. Review found that the
  runtime role has DML on these schemas (`03-grants.sql`).
- 8 Dec 2026, user decision: the `appuser_runtime` SELECT, INSERT, UPDATE and DELETE grants on every `causewayExt*`
  schema are kept (`03-grants.sql` steps 4 and 5). This is an accepted exception to the "admin UI only" intent. The
  runtime role can read and write Causeway tables, including `ApplicationUser` (password column). Documented as an
  accepted exposure; no grant changes. Option B (narrow `SECURITY DEFINER` login path) was not chosen.
- 8 Dec 2026: the open items are written as an itemized options table in "Open items" (15 rows, each with options,
  recommendation and a decision field). The request mentioned 12 items; the list had 15, and all 15 are in the table.
- 8 Dec 2026, decisions recorded (user confirmed): all 15 open items chosen as recommended in the table. Items 1 to 6
  and 8 to 15 as marked. Item 7 (break-glass) is option (i), none; see "Break-glass (open item 7)". The recommended
  approach was used for every item, and the rationale is in the table and the break-glass section.

- 9 Dec 2026: break-glass built under option (i), with the controls in "Break-glass (open item 7)". Decisions: (a) gated
  migrator policy `break_glass_migrator_policy` on `simple.simpleobject`, which passes only with an INTENT audit row for
  the same transaction and appspace; (b) audit table `appspaces_directory.break_glass_audit`, append-only (no runtime
  access, migrator SELECT and INSERT only, triggers reject UPDATE, DELETE and TRUNCATE); (c) the audit table applies to
  both PostgreSQL and SQL Server. Break-glass is defined in the runbook. Files: migrations `V2026.12.09.10.00` (both
  profiles) and `V2026.12.09.10.05` (PostgreSQL), `webapp/db/postgres/break-glass-fix.sql`,
  `webapp/db/postgres/BREAK_GLASS_RUNBOOK.md`, and new checks in `04-verify.sql`. Verified on scratch `postgres:17`
  (27 of 27 checks: gate, rollback, append-only, runtime denial) and scratch SQL Server 2022 (10 of 10 checks). Known
  gaps: the SQL Server profile has no TRUNCATE trigger and no role split; a rolled-back attempt leaves no audit row, so
  it is recorded on the ticket.
- 9 Dec 2026, decisions recorded (user confirmed):
  - SQL Server audit table schema: `appspaces_control` (confirmed; the migration already uses it).
  - Live database: the break-glass migrations are applied to `simplemultitenancy-postgres-1`. The app service was rebuilt
    and restarted with `docker compose up -d --build app` from `webapp/`, so Flyway applied `V2026.12.09.10.00` and
    `V2026.12.09.10.05` at startup (both `success = t` in `flyway_schema_history`, ranks 10 and 11). Then
    `04-verify.sql` passed on the live database (migrator SELECT and INSERT only on the audit table, runtime denied,
    both triggers enabled, both policies present).
  - SQL Server TRUNCATE gap and missing role split: documented and deferred. The runbook states the gap and the
    DBA-only TRUNCATE rule. Not fixed in this phase.
  - Remaining plan steps are unchanged: replace `PilotTokenVerifier` (step 3), split the datasources to
    `appuser_runtime` (step 4), and add dynamic `search_path` (step 5). Confirmed: no dynamic datasource selection at
    this time. Dynamic schema work stays off.
  - Scratch containers `bg-pg-scratch` and `bg-mssql-scratch` stopped after the checks (not removed).
- 9 Dec 2026, plan steps 3, 4 and 5 implemented, built and tested on the live stack.
  - Step 3 (token verification): `PilotTokenVerifier` is removed. `auth/BearerTokenVerifier` accepts only RS256 tokens
    whose signature verifies against the JWKS at `indeftly.appspace.auth.jwk-set-uri`. It checks `iss`, `aud`, `exp`,
    `sub` and a canonical lower-case `appspace_id`. If the JWKS URI, issuer or audience is unset, every token is refused.
    `BearerAuthenticator` accepts only an unlocked Secman user named by the verified subject. Unit tests:
    `BearerTokenVerifier_Test` (12). Live check against a local JWKS on port 8099, with issuer `https://idp.test/` and
    audience `simplemultitenancy-api` (the fixture is in `/tmp`, not in the repository): valid token for `sven`
    returns 200; no token, expired, wrong issuer, wrong audience, missing or bad `appspace_id`, HS256, unknown key ID
    and bad signature return 401; a valid signature for an unknown subject returns 401 (refused by the Secman check).
    A locked user was not tested live, because no locked user exists. The bearer settings come from the shell
    environment, not from `.env`.
  - Step 4 (datasource split): the app connects as `appuser_runtime` and Flyway runs as `appuser_migrator`
    (`spring.flyway.user`). `03-grants.sql` step 8 hands ownership of the tenant schemas, `appspaces_directory`,
    `public.sequence` and `flyway_schema_history` to the migrator. Migration
    `V2026.12.09.10.10__grant_public_sequence_runtime.sql` was installed as the migrator (success). Isolation probe as
    the runtime role, in a rolled-back transaction: each appspace sees only its own row, and an empty context sees none.
  - Step 5 (appspace context and search path): `AppspaceSessionListener` sets `app.current_appspace` and `search_path`
    on connection acquire, and resets both on release. This differs from phase 5 item 1 (transaction-local
    `set_config`, `SET LOCAL`). The session-scoped form is used because EclipseLink runs some reads in autocommit, where
    a transaction-local setting does not apply. The search path is validated against a plain-identifier pattern and
    defaults to `simple, public` (`eclipselink.appspace.search-path`). Entities still carry `@Table(schema = "simple")`,
    so changing the search path does not move tables. Per-appspace schemas stay deferred. Dynamic datasource selection
    is not included (user decision). Unit tests: `AppspaceSessionListener_Test` (12).
  - Build: `docker compose up -d --build app` built the image, but the running container kept the old image. A
    `--force-recreate` replaced it. The jar contains `BearerTokenVerifier` and `AppspaceSessionListener` and no
    `PilotTokenVerifier`. Startup: `Started SimpleApp in 35.758 seconds`, no errors.
  - Step 6 (verification of untested parts, 9 Dec 2026):
    - SQL Server: on a new scratch database in `bg-mssql`, the migrations ran in Flyway order (`V2020.01.20.14.10`,
      `V2020.01.20.14.14`, then a legacy row, then `V2026.12.05.10.10` and `V2026.12.09.10.00`). No errors. The legacy
      row was backfilled to `00000000-0000-0000-0000-000000000001`. `appspace_id` is `uniqueidentifier NOT NULL`. The
      break-glass table and the append-only trigger exist. The scratch database was dropped.
    - Dockerfile: `docker build -f webapp/Dockerfile` succeeded (`BUILD SUCCESS`). The jar contains
      `BearerTokenVerifier` and `AppspaceSessionListener`, and no `PilotTokenVerifier`.
    - Jib: `REVISION=s6-local mvn -pl webapp -Ddocker -Dspring.profiles.active=POSTGRESQL package jib:dockerBuild`
      succeeded and tagged the image locally. Nothing was pushed to `docker.io`. The image contains the same classes
      and the SQL Server migrations.
    - Step 7 (9 Dec 2026): `docker compose -p rename-verify ps -a` lists no services, and no `rename-verify`
      containers are running. Confirmed absent by the user.
    - Decisions (9 Dec 2026, user): Jib push to `docker.io` deferred (needs registry credentials and a publish
      decision). SQL Server TRUNCATE trigger and role split deferred, as recorded in the break-glass runbook.
- 11 Dec 2026: analysis of multi-tenancy without entity code added as "Phase 5 pre-work" (before "Open items"). No code
  changed. The EclipseLink shared-cache test is deferred by user decision. A correction to the 11 Dec answer is recorded
  there: a column default is not in place (phase 3 chose no default).
- 12 Dec 2026: Phase 4C (appspace entitlements) added after Phase 4B. It covers the plan catalogue, `valid_until` and
  `grace_days` on the registry, bind-path enforcement (PENDING, grace, expiry), limits off by default, and the
  provisioning generator. Commits `443ef6b`, `0933c62`, `424eb9b` and `05ae360`. Corrected the resolver references:
  the bind path calls `appspaces_directory.func_check_access`, and `func_resolve_appspace` lives in `appspaces_directory`.
  Gap recorded: grace and expiry are enforced on bearer paths only; cookie and session access is not yet gated.
- 12 Dec 2026: Phase 4B step 2 (identity mapping) done for the pilot. Decision: `username` is the stable column, matched
  exactly against the unique Secman column. `external_subject` is deferred to an external IdP (open item 2). Code change:
  `BearerAuthenticator` opens the interaction for the stored username. New test `BearerAuthenticator_Test` (6 pass).
  Status table and step 2 text updated. The running stack is not redeployed for this change.
- 12 Dec 2026: Phase 4B step 3 (token filter) done for the pilot. The filter denies by default: paths outside the client
  APIs and the public list return 404 and are audited (`path not mapped to a client API`). Swagger UI is no longer public.
  The membership version claim is not built (decision 9, per-request lookup). Tests: `BearerTokenFilter_Test` (12 pass).
  Live: the rebuilt app ran on host port 18080 with a temporary override in `/tmp`, because stale `docker-proxy`
  processes (root-owned, from exited containers) hold ports 15432 and 8080. Startup applied Flyway
  `V2026.12.12.10.00` to the live database (the 4C migration was not previously applied there). Restart Docker to clear
  the stale proxies, then use the normal compose ports.
- 12 Dec 2026: Phase 4B step 4 (Causeway bridge) done for the pilot. The filter binds the verified appspace when it
  publishes the identity, and clears the binding in a `finally` around the chain (before, it was cleared only at the
  start of the next request). Causeway's interaction filter owns the interaction lifetime. `BearerAuthenticator` and its
  request type are package-private (test `bridgeIsNotVisibleOutsideThePackage`). Tests: `BearerTokenFilter_Test` (15 pass),
  `BearerAuthenticator_Test` (7 pass), webapp suite 69 pass. Not re-run live; the image is not rebuilt.
- 12 Dec 2026: Phase 4B step 5 (appspace-aware Authorizor) done for the pilot. `AppspaceAuthorizor` returns Secman's
  answer AND a membership check on the bound appspace; `AppspaceAuthorizorConfig` selects it with an
  `AuthorizorChooser`. When no appspace is bound, Secman alone decides (the Quartz job and the Admin UI), because
  refusing unbound work would stop the job. Appspace roles are not built. Tests: `AppspaceAuthorizor_Test` (11 pass),
  webapp suite 80 pass, `ValidateDomainModel_IntegTest` and `Smoke_IntegTest` boot with the new beans. Not run live.
- 12 Dec 2026: J1 (unattended work per appspace) built for the pilot: `AppspaceJobRunner`, `SampleJob` per appspace,
  `causeway.jobs.appspace-ids`. Job identity `appusersm_jobrunner`. Tests: 94 pass. Not run live.
- 12 Dec 2026: A2 (Admin UI appspace selection after sign-in) built. Webapp suite 101 pass. Migration verified in a
  rolled-back transaction on scratch Postgres. Committed as `feaae09`; run live over HTTP on 13 Dec 2026 (no browser). See the A2 result in the
  "Admin UI appspace selection" section.
- 15 Dec 2026: live re-runs on the build after the module split and the `UnlockedUserCheck` split (indeftly `1fce79c`).
  Bearer and cookie checks 16 of 16 and cookie reuse 11 of 11, covering `/custom`, `/graphql` and `/restful/user`
  (`2026-12-15-split-rerun-live-checks`). Idle expiry at the default `15m` timeout: after 960 s idle the session
  redirects to `/wicket/signin` (`2026-12-15-idle-expiry-default-timeout`). Listener probe: each request sets the
  verified appspace on its connection and the release resets it (`2026-12-15-listener-live-check`). The probe shows the
  setting only; it does not prove row isolation. Status updated: the 15-minute idle re-run is closed; the live re-runs
  of steps 2 and 4 are done; step 5 has REST and Restful Objects refusals live, with the GraphQL denial still open; the
  live-only RLS check (step 8) remains open.
- 16 Dec 2026: two Phase 4B open items closed. (a) The RLS isolation script `webapp/db/postgres/05-rls-isolation-test.sql`
  (committed `91352c7`) was run against the dev database `simplemultitenancy` as `appuser_runtime` (via `SET ROLE`). All
  9 checks pass; the transaction is rolled back, and no test rows remain. (b) The GraphQL non-member denial was re-run live
  on port 38080 (`graphql-denial-test.sh`, 11 of 11). Members get data; non-members get 403 with no data; no bearer gets 401.
  Appspace roles are deferred for the pilot (step 7, 16 Dec 2026). The sudo and perspective bypass is kept as Causeway behaviour and controlled by provisioning (16 Dec 2026). Break-glass approval: decided 16 Dec 2026 as accepted risk with a named owner and review cadence (option B; see "Break-glass (open item 7)"). Still open: `external_subject` (deferred), and the named owner, which is not yet filled in.
- 17 Dec 2026: plan record limit enforced (Phase 4C). Migration `V2026.12.17.10.00__enforce_plan_record_limit.sql` adds the
  per-appspace `max_records` trigger on `simple.simpleobject`, and `membership-grant.sql` now defaults `enforce_limits` to `on`.
  Tested on a scratch `postgres:17` (not the dev database): all migrations applied in order, then `setup.sh grants`. Record
  limit: 17 of 17 checks pass (refusal, multi-row refusal with rollback, unlimited plan, RLS with no context, limit read scoped
  to the bound appspace, runtime denied on the plan table, and a two-session concurrency case where the advisory lock holds).
  Membership limit: 4 of 4 cases (grant under limit, new user over limit refused, role change not counted,
  `enforce_limits=off` NOTICE). Not run: a negative control for the lock (the concurrency case was not run with the lock removed),
  and the record-limit cost at scale. The migration is not yet applied to the dev database; Flyway applies it at the next app start.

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

The scripts and README use the `appuser_*` login names and the `approle_*` role names (see the revision log).

## Current state (baseline)

- Flyway migrations live in `webapp/src/main/resources/db/migration/POSTGRESQL/`. Schemas are `simple` and the
  `causewayExt*` schemas, which are lowercased on creation.
- `simple.SimpleObject` is the only application table. It has `appspace_id` (phase 3 on PostgreSQL, interim
  migration on SQL Server). The entity maps it as non-updatable and defaults it to the default appspace on insert.
  This is an interim value until phase 5 sets the appspace from the request.
- Known gap on PostgreSQL: the JDBC URL uses `stringtype=unspecified` for the UUID bind. This applies to all string
  binds on that profile and has not been checked across the rest of the app.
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

### Phase 1: roles and database (DONE, 100%)

- [x] `01-roles.sql`: create or reset the migrator and runtime roles.
- [x] `02-database.sql`: create `simplemultitenancy`, owned by the migrator.
- [x] `03-grants.sql`: create schemas owned by the migrator, `REVOKE CREATE ON SCHEMA public FROM PUBLIC`,
  runtime `CONNECT` and `USAGE`, `ALTER DEFAULT PRIVILEGES` for future tables and sequences in the application
  schemas, grants on existing objects, and `public.sequence` (only if it exists).
- [x] `04-verify.sql`: read-only checks.
- [x] `setup.sh init|grants|verify` runner.

Run order: `init` before Flyway, `grants` after Flyway (needed for `public.sequence` and for existing objects).

### Phase 2: appspace registry (DONE, 100%)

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
   `default` when seeded, now `appspace000`, status `ACTIVE`). Phase 3 uses this row to backfill existing data, so the foreign key has a real
   target. Whether the seed stays in production is an open item.

4. Slug rules:
   - Lowercase letters, digits and hyphens. 1 to 63 characters. No leading or trailing hyphen. The DB `CHECK`
     enforces this.
   - Reserved slugs are rejected by the application, not the DB. Initial list: `www`, `api`, `admin`, `app`,
     `static`, `assets`, `login`, `logout`, `health`, `actuator`, `default`, `appspace000` (added 18 Dec 2026). The list
     lives in one place in code.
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
   role. For now this is a psql script (`indeftly/indeftly-appspace/indeftly-appspace-core/db/postgres/appspace-provision.sql`, taking `slug`, `display_name`
   and `description` as variables). A UI or admin API is a later decision.

9. Foreign key: every appspace-scoped table in phase 3 references `simple.appspace_registry (appspace_id)` with
   `ON DELETE RESTRICT`. This means no row can point at an unknown appspace.

### Phase 3: schema and RLS (Flyway migration) (DONE, 100%)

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

### Phase 4: appspace source (DONE, 100%: decision recorded)

Status: the scoped access token is adopted as the appspace source. The path option is kept for multi-appspace views.
The header option is rejected. Implementation belongs to the identity section and phase 5. The 4B decisions below
(ATPATH option (c), Basic auth disabled for client deployments, Wicket limited to the Admin UI) are recommendations
and are not yet confirmed.

The clients are separate web, iOS and Android apps that call a REST API. Each request carries a bearer access
token. The presentation layer does not share server-side sessions.

**Adopted: scoped access token (default).** The appspace is part of the token, not a per-request selector.

1. The user signs in through the identity provider (OIDC, authorization code with PKCE). The token lists the
   user's memberships, or carries no appspace at all.
2. To work in an appspace, the client calls the exchange endpoint, for example
   `POST /api/v1/appspaces/{slug}/token` (token exchange, RFC 8693). The server resolves the slug with
   `appspaces_directory.func_resolve_appspace`, checks membership, refuses `SUSPENDED`, `ARCHIVED` and non-`ACTIVE`
   appspaces, and returns a short-lived token with one `appspace_id` claim holding the verified UUID.
3. Every API request uses that token. The server verifies the signature, checks the claim against the membership
   table (see Identity and token integration, step 4), and passes the UUID to the phase 5 hook.
4. Switching appspace means calling the exchange again. A client working in several appspaces holds one token per
   appspace.

Why this option: one appspace per token leaves no conflicting selectors, so there is no header-versus-claim rule to
define. RLS receives one verified UUID. Mobile apps and SPAs need no special handling for the appspace. Deep links
do not carry authority.

**Alternative: explicit path segment with a membership token.** For example
`/api/v1/appspaces/{slug}/simpleobjects`, with a token that lists the appspaces the user may use. The path is the
selector and the token list is the authority. A path slug not in the list returns 403, and an unknown slug returns
404. Use this only where one client view must show data across several appspaces, or where readable, cacheable
URLs matter more than token simplicity. The exchange still resolves the slug through `appspaces_directory.func_resolve_appspace`.

**Rejected for REST clients:**

- **Custom request header (old option A).** A browser cannot send it on ordinary navigation, it triggers a CORS
  preflight, and proxies may strip it. It is also client-chosen, so it needs a membership check on every request.
  It is not used as the selector.
- **Any selector with no membership check.** A client-supplied value must never be the authority.
- **Per-appspace database role (D) or per-appspace datasource or schema (E).** Not needed for the chosen model.
  Revisit only if a regulatory requirement demands separate credentials per appspace.

**Option B (server-side session membership)** is kept only as the source of membership data. The membership table
(Identity and token integration, step 2) feeds both the exchange endpoint and the per-request check. It is not a
server-side session binding.

**Option C (token claim)** is the mechanism used by the recommended option. The claim is the verified UUID, not a
client-chosen slug.

The phase 5 hook is the same for every option: it reads the verified appspace UUID from a single provider, which
reads it from the validated token. Only the token-issuing side differs.

Trade-offs to settle before implementation:

- One token per appspace means more tokens for users in several appspaces. Each token is simpler and safer.
- Membership is checked per request, or cached by a membership version claim. Per-request lookup is simpler and
  fine at modest scale.

### Phase 4B: Causeway integration (DONE for the pilot scope, 100%; about 80% complete overall, see status below)

Causeway 3.6 (checked against the local artifacts) has an `Authenticator` and `Authorizor` SPI in
`causeway-core-security`. The webapp excludes `causeway-security-spring` and Shiro, and authenticates users from the
Secman user store (passwords). The Restful Objects viewer offers only Basic auth and session strategies, with no
bearer-token strategy. Secman's `ApplicationUser`, `ApplicationRole` and `ApplicationPermission` are global. The
steps below connect the token design (phase 4 and the identity section) to Causeway without changing its authority.

**Progress.** Pilot scope: 100% (8 of 8 steps built and tested for the pilot). Overall: about 80%, with six open build
items listed under "Deferred build work". This is an estimate, not a count of checklist items.

**Status at 16 Dec 2026.** Checked against the code in `webapp/src` and the live checks below. "Done for the pilot" means the
step is built and tested for the pilot scope. Phase 4B is not complete: the open items are listed in each row. The RLS
isolation check (step 8) and the GraphQL non-member denial were closed on 16 Dec.

**Pilot scope.** The pilot covers one Causeway webapp with a local Secman user store, a bearer-token API for clients,
Admin UI only under the `ADMIN_UI` profile, and psql scripts for admin writes. It is tested against throwaway databases and
the local dev database only. Deferred beyond the pilot: external OIDC identities (`external_subject`), appspace roles
(identity step 7), an approval workflow for break-glass access. The RLS isolation script (step 8) is run by hand, not in CI. "Done for the pilot" means a step works within these limits; it does not mean production-ready.

| Step | Status | Evidence and gap |
|---|---|---|
| 1 Spike | Done | 5 Dec and 6 Dec (clean volume) runs. A query as a mapped user with the appspace UUID set was run live on 11 Dec. |
| 2 Identity mapping | Done for the pilot (12 Dec 2026) | The token `sub` is matched exactly (case-sensitive) to the unique `username` of one `causewayextsecman.applicationuser` row; locked and unknown users are refused; the interaction uses the stored username. Unit tests: `BearerAuthenticator_Test` (6 pass). No `external_subject` column: it is deferred until an external IdP is adopted (open item 2). Live re-run 15 Dec 2026 (split build): `alice`, a token subject with no user row, is refused with "user unknown or locked" (`2026-12-15-split-rerun-live-checks`). |
| 3 Token filter | Done for the pilot (12 Dec 2026) | `BearerTokenVerifier` checks the RS256 signature (JWKS), `iss`, `aud`, `exp`, `sub` and `appspace_id`. Client paths (`/restful`, `/graphql`, `/custom`, `/api`) need a valid token. Deny by default: paths outside the client APIs and the public list are refused with 404 and audited. No membership version claim (decision 9: per-request lookup). `BearerTokenFilter_Test` (12 pass). |
| 4 Causeway bridge | Done for the pilot (12 Dec 2026) | The filter binds the verified appspace with the verified identity and clears it in a `finally` around the chain. Causeway's Restful Objects interaction filter opens and closes the interaction. `CausewayBearerAuthenticator` and its request type are package-private in `indeftly-appspace-causeway-core` (test `bridgeIsNotVisibleOutsideThePackage` in `CausewayBearerAuthenticator_Test`). The test checks modifiers only; no behavioural test is built (open, see open build work). No async code in the webapp; the Quartz job runs as `sven` on the default appspace, outside the bridge. `BearerTokenFilter_Test` (15 pass), `BearerAuthenticator_Test` (7 pass). Live re-run 15 Dec 2026 (split build): `bearer-cookie-test.sh` 16 of 16 on `/custom`, `/graphql` and `/restful/user` (`bc-38080.txt`). |
| 5 Appspace-aware Authorizor | Done for the pilot (12 Dec 2026) | `AppspaceAuthorizor` is selected by `AppspaceAuthorizorConfig` (an `AuthorizorChooser`). It returns Secman's answer AND a membership check on the bound appspace, on every visible or usable check. Unbound work (the Quartz `SampleJob`, the Admin UI) is decided by Secman alone. Appspace roles (identity section, step 7) are not built. The sudo role and perspective members bypass it (Causeway behaviour; provisioning control in `check-sudo-perspective.sql`, 16 Dec 2026). `AppspaceAuthorizor_Test` (11 pass). Live, 15 Dec 2026 (split build): `/custom` returns 403 for `alice` (no membership) and for `sven` on the second appspace (no membership), and `secman-admin` is refused on the second appspace (`bc-38080.txt`). GraphQL non-member denial re-run live on 16 Dec 2026 on port 38080 (`graphql-denial-test.sh`, 11 of 11). |
| 6 Close the other paths | Done for the pilot (14 Dec 2026) | Basic auth is disabled (`f234c1e`, 7 Dec); 401 on the running app 12 Dec, and 401 with the correct password on 14 Dec. GraphQL and REST run behind the filter. Wicket returns 404 without `ADMIN_UI` and 302 with it. Session cookies are refused by every API path (live, 14 Dec). Admin UI cookie attributes fixed (14 Dec, step 6 follow-up). A valid bearer sent with a cookie uses the bearer identity and ignores the cookie (live, 14 Dec, `/restful/user`). Open: `DOMAINAPP_COOKIE_SECURE` defaults to `false` (HTTPS deployments must set it); grace and expiry are not gated on cookie paths (4C gap; Admin UI selection gated 16 Dec, unit tests only). See open build work. |
| 7 Connection and RLS | Done for the tested paths | A-then-B on `/custom/simpleObjects` and `/graphql` (11 Dec) and on `/restful/.../listAll` (12 Dec). Listener probe, 15 Dec 2026: each request sets the verified appspace on its connection, and the release resets it (`2026-12-15-listener-live-check`). The probe shows the setting only, not row isolation. |
| 8 Tests | Done for the pilot (14 Dec 2026; RLS script and GraphQL denial closed 16 Dec 2026) | Automated (webapp suite 109 pass): cookie-only 401, Basic with a session cookie 401, bridge yields no identity for refused requests, membership removed mid-session refused on the next request, one audit row per outcome on client paths, and no-membership 403 (`BearerTokenFilter_Test`). Live (11, 12 and 14 Dec): cross-appspace isolation on REST, Restful Objects and GraphQL, GRANTED and REFUSED audit rows, Basic 401. RLS isolation through Postgres: `webapp/db/postgres/05-rls-isolation-test.sql` run 16 Dec 2026 against the dev database as `appuser_runtime`, 9 of 9 pass, rolled back. The script is run by hand (psql), not by the Maven suite. GraphQL non-member denial in a second appspace: `graphql-denial-test.sh` 11 of 11 on 16 Dec 2026 (port 38080). |

1. **Spike (before phase 5).** Confirm in the running webapp that:
   - a servlet or Spring filter ahead of Causeway can read and verify a bearer token;
   - a custom `Authenticator` can be registered without `causeway-security-spring`;
   - `InteractionContextFactory` can open a Causeway interaction for a given `ApplicationUser` without a password.
   Done when a test endpoint runs a query as a mapped user with the appspace UUID set.

   **Spike results, running webapp (4B step 1, run 5 Dec 2026).** Spike code was committed as `de9fa24` and renamed
   in `8d66815` (names below are the spike names; the current names are in the revision log). The strategy is set in
   `application.properties` (`causeway.viewer.restfulobjects.authentication.strategy-class-name`).
   - **Filter reads the bearer token ahead of Causeway: confirmed.** `SpikeBearerFilter` (now `BearerTokenFilter`,
     highest precedence) on
     `/restful/` puts the verified name on the request. Token `spike-token-secman-admin` returns 200 for
     `GET /restful/user` as `secman-admin` with its full roles. No Basic header was sent.
   - **Custom request accepted on the Restful Objects path: confirmed.** `AuthenticationManager` authenticates
     `SpikeAuthenticationRequest` through `SpikeAuthenticator`, with no password.
   - **No cross-request leak: confirmed.** After a bearer request, a request without credentials returns 401.
   - **Trust boundary (partial):** a spoofed `X-Spike-User` header has no effect. An invalid bearer returns 401.
     A bearer token outside `/restful/` (`/wicket/`) is ignored and redirects to login (302).
   - **Fails closed, not tested for intent:** a request with two `Authorization` headers (Basic with wrong password,
     then Bearer) returns 401. The filter reads only the first header.
    - **Regression (historical, 5 Dec; superseded by `f234c1e`, 7 Dec, which disabled Basic; 12 Dec live: 401):** Basic
      auth with the correct Secman password returned 200 and a wrong password returned 401. The
     custom Secman `Authenticator` config is in effect; `causeway-security-spring` is absent from the runtime jar.
   - **Not yet tested (superseded 11 and 12 Dec; see the status table and the live verification below):** GraphQL on the bearer path (step 6), a mapped user that is not in the table, and the
     "done when" check (a query as a mapped user with the appspace UUID set). Those need the bridge and appspace
     provider from steps 2 to 4.
   - Caveat: the token table only has one entry, so mapping and unknown-subject behaviour are not exercised. The
     token is a static string, not a verified JWT.
   - The static results below still apply to the SPI shapes.
   - `Authenticator` has `canAuthenticate(Class<? extends AuthenticationRequest>)`, `authenticate(AuthenticationRequest,
     String)` and `logout()`. Causeway selects it by request class, so a custom `AuthenticationRequest` type is the
     hook. It is in `causeway-core-security`, which the webapp already uses, so `causeway-security-spring` is not needed.
   - `InteractionContextFactory` has no method that opens a user interaction. It only offers `anonymous()`, `health()`
     and `testing()`. The user path goes through `AuthenticationManager.authenticate(...)` with the custom request.
     The statement that the factory opens an interaction "without a password" is therefore incorrect as written.
   - `AuthenticationRequest` exposes only `getName()` and `streamRoles()`. A bridge request can carry a verified name
     and roles, with no password.
   - `Authorizor` has `isVisible(InteractionContext, Identifier)` and `isUsable(InteractionContext, Identifier)`. Step 5
     can hook here.
   - The two questions left open by the static check (filter reads the bearer token; custom request accepted on the
     Restful Objects path) are answered by the running spike above.

2. **Identity mapping.** The token `sub` maps to exactly one `ApplicationUser`, through a stable column (`username`, or
   a new `external_subject` when an IdP is used). Users stay global. Appspace membership (identity section, step 3)
   is what scopes them.

   **Result (12 Dec 2026, pilot).** Done for the pilot, with local Secman users (decision 2, option (i)).
   - Stable column: `username`. It is `UNIQUE` (`ApplicationUser__username__UNQ`), and Secman's `findByUsername` is an
     exact match (`u.username = :username`). So a `sub` maps to at most one user, and `Alice` does not match `alice`.
   - `BearerAuthenticator` refuses a null name, an unknown name and a `LOCKED` user. It opens the interaction for the
     stored `ApplicationUser.getUsername()`, not the raw token text. The two are equal under the exact match.
   - The gate (`JdbcAppspaceAccessStore.isUnlockedUser`) applies the same exact match and the unlock rule on every request.
   - Tests: `BearerAuthenticator_Test` (6 pass, `mvn -o test` for the auth classes: 17 pass in total).
   - Not built: `external_subject`. Add it, with a migration and a lookup order, only when an external IdP is adopted
     (open item 2, option (ii)). Until then, the Secman username must equal the token `sub`.
    - Live re-run 15 Dec 2026 on the split build (`2026-12-15-split-rerun-live-checks`): `alice` (token subject with no
      user row) is refused with "user unknown or locked". The locked-user path is covered by unit tests only.

3. **Token filter.** Verify the signature, issuer, audience, expiry, the `appspace_id` claim and the membership
   version. Apply it to `/api/v1/appspaces/**` and to every Causeway endpoint that clients call. Deny unmapped paths by
   default.

4. **Causeway bridge (trust boundary).** After the filter verifies the token, it creates a pre-verified identity and
   opens the Causeway interaction for the mapped user. The custom `Authenticator` accepts an identity only from the
   filter. It never accepts a user name from a request parameter, header or body. The bridge class is package-private
   to the filter, and a test checks that no other code path can call it. The filter sets the Causeway interaction and
   the appspace provider together, and clears both in `finally`. Async work receives the user and the UUID explicitly.

   **Result (12 Dec 2026, pilot).** Done for the pilot.
   - Identity: the filter publishes the verified user and appspace as request attributes, only after the access gate
     grants the request (step 3). The strategy reads only the user attribute, which only the filter sets.
   - Appspace provider: the filter binds the verified appspace to the thread (`AppspaceRequestContext.bind`) at the same
     point it publishes the identity. The connection listener, the GraphQL user memento provider and the request
     attribute all read the same verified value.
   - Clearing: the filter clears the binding at the start of each request and in a `finally` around the whole chain.
     Before this change it was cleared only at the start of the next request, so it could reach other work on the same
     thread. This was the gap recorded in the 4B table.
   - Interaction: Causeway's Restful Objects interaction filter opens the interaction with `interactionService.run(...)`
     and closes it in its own `finally` (`closeInteractionLayers`). That filter runs inside the chain, so the interaction
     is closed before the appspace binding is cleared. The bridge does not manage the interaction lifetime itself.
   - Trust boundary: `BearerAuthenticator` and `BearerAuthenticationRequest` are package-private, and the test
     `bridgeIsNotVisibleOutsideThePackage` pins that. Package visibility is the only control. Any class in the `auth`
     package could still call them, so the package is reviewed as part of the control. A behavioural test is not built.
   - Async hand-off: `webapp/src` has no `@Async`, executor or thread-spawning code. The only background job,
     `SampleJob` (Quartz), opens its own interaction as `sven` and uses the default appspace. It does not receive a
     verified user or appspace, and it is outside the bridge. Not changed.
   - Tests: `BearerTokenFilter_Test` (15 pass: the binding is visible inside the chain, cleared after it, cleared when
     the chain throws, and a stale binding does not reach a later request). `BearerAuthenticator_Test` (7 pass, with the
     visibility check). Webapp suite: 69 pass (`mvn -o test`).
   - Live re-run 15 Dec 2026 on the split build: `bearer-cookie-test.sh` 16 of 16 (`bc-38080.txt`), covering `/custom`,
     `/graphql` and `/restful/user`. The bridge binds the verified identity and appspace on every live request.

5. **Appspace-aware authorization.** A custom `Authorizor` allows an action only if both hold:
   - the user has membership in the token's appspace (identity section, step 3);
   - Secman's permission for the feature allows the action.
   Appspace roles (identity section, step 7) are checked here. Secman roles stay global. Without this check, an admin
   in appspace A would have the same Causeway permissions in appspace B.

   **Result (12 Dec 2026, pilot). Done for the pilot.**
   - Selection: `AppspaceAuthorizorConfig` registers an `AuthorizorChooser` that picks `AppspaceAuthorizor`. Without a
     chooser, Causeway's `AuthorizationManager` would use the first authorizor in the list, which is not a defined
     choice.
   - Check: `isVisible` and `isUsable` return Secman's answer AND, when an appspace is bound, a membership lookup for the
     interaction user in that appspace (`AppspaceAccessStore.lookup`). Secman is asked first, so a Secman refusal makes
     no database call.
   - Unbound work: when no appspace is bound, Secman alone decides. This covers the Quartz `SampleJob` (`sven`, no
     request) and the Admin UI (internal, no binding yet). The first draft refused unbound work. That would have
     stopped `SampleJob` and greyed out the Admin UI, so it was changed. Client requests are always bound:
     `BearerTokenFilter` refuses every client request without a valid token before Causeway runs, and binds the
     verified appspace with the identity.
   - Failure: a failed membership read propagates, so Causeway does not grant the member (fail closed).
   - Not covered by this step: appspace status and grace period (checked per request by `AppspaceAccessGate`); appspace
     roles (identity section, step 7, deferred); and the sudo role `causeway.sudo` and perspective members, which Causeway
     allows without calling any authorizor. This is kept as Causeway behaviour. Control: client users must not hold these
     roles, checked by `indeftly/indeftly-appspace/indeftly-appspace-causeway-secman-core/db/postgres/check-sudo-perspective.sql` (16 Dec 2026; run by hand, read-only). It is a
     provisioning control, not enforced in code: it detects a bad grant but does not prevent one.
   - Cost: one membership query per visible or usable check. Not measured.
   - Tests: `AppspaceAuthorizor_Test` (11 pass: grant, refuse non-member, refuse unknown appspace, Secman refusal, unbound
     work, the user and appspace looked up, null user, Secman consulted first, failed read propagates, chooser selects
     and fails when absent). Webapp suite: 80 pass. `ValidateDomainModel_IntegTest` and `Smoke_IntegTest` boot the
     Spring context with the new beans (after `mvn -o install` of the webapp).
   - Live, 15 Dec 2026 (split build, `bc-38080.txt`): `/custom` returns 403 for `alice` (no membership) and for `sven` on
     the second appspace (no membership); `secman-admin` is refused on the second appspace. Not run live: a denied action
     over GraphQL in a second appspace. That check belongs to step 8.

6. **Close the other paths.**
   - **Restful Objects Basic auth:** disabled for client deployments. It is not used with the appspace token.
   - **GraphQL:** routed through the same filter as the REST API.
   - **Wicket:** not enabled in client deployments. It runs only as the internal Admin UI (below), which is the one place
     where a server session binds an appspace.
   - **Cookies:** API clients never send Wicket session cookies, and the REST API does not read them.

   **Result (14 Dec 2026, pilot). Done for the pilot.** Live run on a throwaway Postgres 17 database (HTTP only, built jar
   with `POSTGRESQL,ADMIN_UI`, port 38080; container removed afterwards). Sign-in at `/wicket/signin` as `secman-admin`
   gave a `JSESSIONID` cookie. With that cookie and no other credentials:
   - `/wicket/admin/appspace`: 200 (the session is valid, so the cookie was sent).
   - `/restful/user`: 401. `/graphql` (POST): 401. `/custom/simpleObjects`: 401.
   - `/restful/user` with the cookie and Basic `secman-admin:pass` (correct password): 401.
   - `/restful/user` with the cookie and `Bearer wrong-token`: 401.

   **Valid bearer with a session cookie (live, 14 Dec 2026; closes the gap).** A throwaway RS256 key and JWKS were served
   locally and the app ran on `POSTGRESQL,ADMIN_UI` with the `causeway.auth.bearer.*` settings. The session was signed in
   as `secman-admin`; the bearer was issued for `sven`, a member of the default appspace.
   - `/restful/user` with the bearer only: 200, `userName` `sven`.
   - `/restful/user` with the bearer and the `secman-admin` cookie: 200, `userName` `sven`. The cookie is ignored.
   - `/restful/user` with the cookie only: 401. With the cookie and `Bearer abc.def.ghi`: 401.
   - The access audit has two GRANTED rows for `sven` and two REFUSED rows (no bearer), and no row for `secman-admin`.
   **Bearer plus cookie on all client APIs (14 Dec 2026, throwaway database, both the default app and the 60-second app):**
   16 of 16 checks pass on each (`/tmp/b4/bearer-cookie-test.sh`, output `bc-38080.txt`, `bc-38082.txt`). With a
   `sven` session cookie, `/custom/simpleObjects` and `/graphql` return `sven`'s appspace data for each bearer. The cookie
   does not change the identity or the appspace. A bearer for a non-member appspace or an unknown user gets `403`.
   A cookie alone, or a malformed bearer, gets `401`. With a `secman-admin` cookie, a `secman-admin` bearer for the
   default appspace gets `200` on both APIs, and for the second appspace `403` (no membership)
   (`admin-cookie-38080.txt`, `admin-cookie-38082.txt`). The 16 checks also cover `/restful/user`: `200` with a bearer
   plus cookie, `401` with the cookie alone.

   **Step 6 follow-up (Admin UI cookies, 14 Dec 2026):** the live response had `HttpOnly` only. Fixed in code:
   - `application.properties` sets `server.servlet.session.cookie.same-site=strict` and `http-only=true`.
   - `AppCookieAttributesFilter` (highest precedence, wraps the response) forces `HttpOnly`, `SameSite=Strict` and
     `Secure` on every cookie added by Wicket, including `causewayWicketRememberMe` and `causewayWicketRememberMe_tz`.
     Wicket's remember-me cookie cannot be configured any other way.
   - `Secure` is driven by `DOMAINAPP_COOKIE_SECURE`, default `false` so local HTTP works. Any HTTPS deployment must set
     it to `true`. Browsers will not store `Secure` cookies over plain HTTP (except on `localhost`).
   - Verified: unit test `AppCookieAttributesFilter_Test` (3 tests); full webapp suite 104 tests passing. Live on a
     throwaway database: default run gives `SameSite=Strict; HttpOnly` on `JSESSIONID`, `causewayWicketRememberMe` and
     `causewayWicketRememberMe_tz`; with `DOMAINAPP_COOKIE_SECURE=true` all three also carry `Secure`.
   - Session checks (14 Dec 2026, throwaway database):
     - Session fixation: a `JSESSIONID` chosen by the client is replaced at login on both apps (`fixation-38080.txt`,
       `fixation-38082.txt`). Login issues a new ID.
     - Idle timeout: on the 60-second app (`--server.servlet.session.timeout=60s`), a logged-in session is valid, and
       after 75 seconds of no requests it redirects to `/wicket/signin` (`idle-38082.txt`). The default app uses Spring's
       30-minute default; it was not waited out.
     - Cookie reuse across appspaces (recipe item 10): one `sven` login cookie replayed with a default token, a second
       appspace token and a non-member token. Each token sees only its own appspace (`/custom`: default objects, then
       second-appspace objects). The non-member token gets `403`, and the cookie alone gets `401`. The cookie ID does not
       change across API calls. 11 of 11 on both apps (`cookie-reuse-38080.txt`, `cookie-reuse-38082.txt`).
     - Evidence and scripts: `indeftly-appspace/indeftly-appspace-core/docs/test-evidence/2026-12-14-session-and-client-api/` (README lists the fixtures and results).
     - Idle timeout at the default 15 minutes, live on 15 Dec 2026 (`2026-12-15-idle-expiry-default-timeout`): the
       session is live before the wait; after 960 s idle it redirects to `/wicket/signin`. This closes the 15-minute
       re-run (design B4). The 14 Dec 60-second run is kept as a regression check (`idle-38082.txt`).
     - Bearer plus cookie on `/custom`, `/graphql` and `/restful` (`bearer-cookie-test.sh`): 16 of 16 on each app
       (`bc-38080.txt`, `bc-38082.txt`). Re-run 15 Dec 2026 on the split build: 16 of 16 (`bc-38080.txt`).

7. **Connection and RLS.** The phase 5 hook reads the same verified UUID from the same provider as the filter. Test
   the pooled-connection case (A then B) on both the REST and Restful Objects paths.

8. **Tests.**
   - A token for A cannot read B through the REST API, Restful Objects or GraphQL.
   - Basic auth is refused once it is disabled.
   - A Secman admin with no membership in B is refused in B.
   - A membership removed mid-session is refused on the next request.
   - Every path through the filter writes an audit row (identity section, step 8).
   - The bridge cannot be reached from outside the filter.

   **Result (14 Dec 2026, step 8 closed for the pilot).**
   - Automated, added to `BearerTokenFilter_Test` (5 new tests; webapp suite 109 pass, up from 104; `mvn -o test`):
     - `cookieAloneIsRefusedWithoutIdentity`: a session cookie with no bearer gets 401, no identity, one REFUSED row.
     - `basicAuthWithSessionCookieIsRefused`: Basic plus a session cookie gets 401 (Basic stays disabled).
     - `bridgeYieldsNoIdentityForARequestTheFilterRefused`: after the filter refuses a Basic request (401) and a
       no-membership request (403), `BearerTokenAuthenticationStrategy.lookupValid` returns null for both. The bridge
       reads only the attribute the filter sets.
     - `membershipRemovedMidSessionIsRefusedOnTheNextRequest`: GRANTED (200), then the membership is removed, then
       REFUSED (403, reason `no membership`) on the next request.
     - `everyOutcomeOnAClientPathWritesExactlyOneAuditRow`: unmapped path, missing bearer, invalid bearer, granted and
       refused each write one row, in order.
   - Already covered and kept: `bridgeIsNotVisibleOutsideThePackage` (step 4, modifiers only) and the no-membership 403
     (`verifiedTokenWithoutMembershipIsForbiddenAndDoesNotPublishIdentity`).
   - Live, unchanged: REST, Restful Objects and GraphQL A-then-B isolation (11 and 12 Dec), the membership matrix
     (11 Dec), `secman-admin` 403 on the second appspace (14 Dec), Basic 401 (14 Dec), cookie reuse 11/11 per app (14 Dec).
   - RLS isolation through the database (16 Dec 2026): `webapp/db/postgres/05-rls-isolation-test.sql` runs as `appuser_runtime`
     against the dev database, 9 of 9 pass, and the transaction is rolled back. The HTTP tests run against the filter and
     the authorizor. The script is run by hand; no Maven or CI test runs it.
   - Correction: the step 8 gap list said the bridge test and the automated cookie test were not built. They are built now (above).
   - The 15-minute idle timeout was run live on 15 Dec 2026 (see the step 6 follow-up). It is no longer open.

   **Verifying the rename on the running webapp (checklist, partially run; see result below).** Run it after the rename (`8d66815`) and the
   compose fix are in place, on a clean database volume.
1. Build and start: `cd webapp && mvn -o -q compile`, then start the app on any free port. The port is not fixed; it
       changes when another process holds the usual one (for example `simpleapp-webapp-app-1` on 8080). Set it once,
       e.g. `BASE=http://localhost:<port>`, and use `$BASE` in the checks below. Use `docker compose down -v` first if the
       stack is used.
   2. Check the startup log: Flyway reports all migrations applied, the `causeway.viewer.restfulobjects.authentication.strategy-class-name`
      line names `domainapp.webapp.custom.auth.BearerTokenAuthenticationStrategy`, and there is no
      `whenNoSession` error and no `role ... does not exist` error.
   3. Run these requests and compare with the spike results above:
       - `curl -s -o /dev/null -w '%{http_code}\n' -H 'Authorization: Bearer spike-token-secman-admin' $BASE/restful/user`
        expects 200, and the body names `secman-admin` with its roles.
      - Same URL without an `Authorization` header: expects 401.
      - Same URL with `Authorization: Bearer wrong-token`: expects 401.
      - Same URL with a bearer token and `-H 'X-Spike-User: someone-else'`: the response is still `secman-admin`.
       - `$BASE/wicket/` with the bearer header: expects 302 to login.
      - Basic auth with the correct Secman password: expects 200. With a wrong password: expects 401.
   4. Record the outcome here. Only record a pass if every expected code matches. Record any mismatch with the exact
      response and log line, and do not edit the spike expectations to fit.
   Pass for this check means the rename is verified on the running webapp. It does not verify the unbuilt steps 2 to 8.

   **Result (5 Dec 2026, running webapp on port 8080).** Status codes match the spike for every check run:

   | Check | Expected | Observed |
   |---|---|---|
   | `/restful/user` with `Bearer spike-token-secman-admin` | 200 | 200 |
   | `/restful/user` with no `Authorization` | 401 | 401 |
   | `/restful/user` with `Bearer wrong` | 401 | 401 |
   | `/wicket/` with the bearer header | 302 | 302 |
   | `/restful/user` with Basic `secman-admin:pass` | 200 | 200 |
   | `/restful/user` with Basic `secman-admin:wrong` | 401 | 401 |

   Spoofed-header check, run with a bearer token (6 Dec 2026, port 8080, the same instance):
   `curl -H 'X-Spike-User: spoofed-user' -H 'Authorization: Bearer spike-token-secman-admin' http://localhost:8080/restful/user`
   returned 200. The body has `"userName" : "secman-admin"` and the full `secman-admin` role list. The spoofed name did not
   reach the identity. **Pass.**

   Startup log check (6 Dec 2026, `docker compose logs app`, port 8080):
   - Flyway: `flyway_schema_history` (queried with `psql`) lists all seven migrations, `2026.12.02.10.00` to
     `2026.12.05.10.05`, each with `success = t`. The log line matched only the connection
     (`Database: jdbc:postgresql://postgres:5432/simplemultitenancy?stringtype=unspecified (PostgreSQL 17.12)`), not a
     migration summary.
   - Strategy: `causeway.viewer.restfulobjects.authentication.strategy-class-name -> domainapp.webapp.custom.auth.BearerTokenAuthenticationStrategy`.
   - Failure signatures (`whenNoSession`, `does not exist`, `APPLICATION FAILED`, `Schema migration failed`): no output.
   - Startup: `Tomcat started on port 8080`, `Started SimpleApp in 33.836 seconds`.
   - **Startup log check: pass.**

   The port is not a pass criterion. The run used 8080, the port the compose stack publishes. Only the status codes
     and the body are compared.
   - The first Basic-auth command failed because of a shell placeholder (`<basic-password>`). It was re-run with `pass`.

   **Result on a clean volume (6 Dec 2026, port 8090).** Run as a separate compose project, `rename-verify`, with its own
   volume `rename-verify_postgres-data` (created empty, not the existing `simplemultitenancy_postgres-data`, which was not
   removed). Override file in `/tmp` set the app port to 8090, because 8080 and 8081 were in use.
   | Check | Expected | Observed |
   |---|---|---|
   | `/restful/user` with `Bearer spike-token-secman-admin` | 200 | 200, body `secman-admin` with roles |
   | `/restful/user` with no `Authorization` | 401 | 401 |
   | `/restful/user` with `Bearer wrong-token` | 401 | 401 |
   | Same with `X-Spike-User: someone-else` | `secman-admin` | `secman-admin` |
   | `/wicket/` with the bearer header | 302 to login | 302 to `/wicket/signin` |
   | `/restful/user` with Basic `secman-admin:pass` | 200 | 200 |
   | `/restful/user` with Basic `secman-admin:wrong` | 401 | 401 |

   Startup log: Flyway `Successfully applied 7 migrations to schema "public", now at version v2026.12.05.10.05`; strategy
   line names `BearerTokenAuthenticationStrategy`; `whenNoSession`, `role ... does not exist`, `APPLICATION FAILED` and
   `Schema migration failed`: 0 matches. `Tomcat started` present. The Flyway line `Schema history table ... does not exist
   yet` is informational, not an error. **Rename verification on a clean volume: pass.**

**Live verification, 11 Dec 2026 (running compose stack, port 8080, JWKS fixture on port 8099 in `/tmp/jwt-verify`).**
Test tokens are signed by a local RSA key, issuer `https://idp.local.test/`, audience `simplemultitenancy-api`. The fixture
is not in the repository. Bearer settings come from a compose override file in `/tmp`, not from `.env`.

- Seed data for the check (test data, inserted directly into the database, not by a migration): `simple.simpleobject`
  rows 9001 `default-alpha` and 9002 `default-bravo` in the default appspace, and 9001 `beta-charlie` in the beta appspace.
  The primary key is `(appspace_id, id)`, so the same id can exist in two appspaces. Each row carries its appspace in `appspace_id`.
- Secman roles: alice (Secman id 9001) had no roles, so Causeway refused every GraphQL `listAll` call with
  `DataFetchingException` (app log: `hides[...listAll()] -> Not authorized to view`). This is Causeway authorization, not RLS.
  Alice was given `simple-superuser` and `causeway-ext-secman-user` (the roles `sven` holds) in
  `causewayextsecman.applicationuserroles`. This is test data, not a code change. The app was not rebuilt.
- Matrix (`/tmp/jwt-verify/matrix.sh`, output in `matrix-results.txt`). The REST rows use `/custom/simpleObjects`, not `/restful/`:

  | Check | Expected | Observed |
  |---|---|---|
  | REST alice default, then beta, then default again | default rows, beta rows, default rows | as expected (no cross-appspace rows) |
  | REST alice acme (PENDING appspace) | 403 | 403 |
  | REST lockeduser default | 403 | 403 |
  | REST with no `Authorization` / wrong bearer | 401 / 401 | 401 / 401 |
  | GraphQL alice default, beta, default again | default rows, beta rows, default rows | as expected |
  | GraphQL alice acme | 403 | 403 |
  | GraphQL lockeduser default | 403 | 403 |
  | Revoke alice from beta, then REST and GraphQL | 403 | 403 / 403 |
  | Re-grant alice to beta as `APPSPACE_ADMIN`, then REST and GraphQL | 200 | 200 / 200 |
  | `/restful/user` with alice's bearer | 200, roles listed | 200, roles `causeway-ext-secman-user`, `simple-superuser` |

- Deviation (explained 12 Dec 2026, spike expectation not edited): `/wicket/` with a bearer returned 404, not the 302 in
  the spike. Cause: `AdminUiGateFilter` hides `/wicket/**` unless the `ADMIN_UI` profile is active, which is the intended
  client-deployment behaviour (decision 8 Dec 2026). Re-test with `SPRING_PROFILES_ACTIVE=POSTGRESQL,ADMIN_UI` (override
  in `/tmp`, default config restored afterwards): `/wicket/` with the bearer returns 302 to `/wicket/signin`, and with no
  auth also 302 to `/wicket/signin`. Default config: `/wicket/` 404, `/restful/user` bearer 401, no auth 401.
  The 5 Dec spike run was on a build without the gate, so its 302 is the ADMIN_UI-profile result.
- `/restful/` pooled-connection check (12 Dec 2026, bearer override in `/tmp`, default config restored afterwards):
  `GET /restful/services/simple.SimpleObjects/actions/listAll/invoke` as alice. A (default) returned 200 with
  "2 entries of Simple Object"; B (beta) returned 200 with "1 Simple Object"; A again returned 200 with "2 entries".
  The counts match the seed. Names were not extracted from the body.
- Default config after the check (12 Dec): bearer `/restful/user` 401, Basic `/restful/user` 401, `/wicket/` 404.
- Audit: `appspaces_directory.access_audit` has GRANTED and REFUSED rows for each path, with reasons `granted`, `no
  membership`, `appspace not active`, `user unknown or locked`, and `bearer token missing or invalid`.
- Debug logging was enabled for one restart to find the GraphQL cause, then removed. The override was restored to its
  bearer settings and the app was then started with the default compose config. A bearer on the default config returns 401.

**Decisions recommended with this phase:** `ATPATH` option (c), keeping both and checking each, with the Authorizor
in step 5 doing the appspace check. Basic auth disabled for client deployments. Local Secman passwords for a pilot,
with an external IdP later (step 2 mapping makes that change local).

#### Appspace for unattended work and the Admin UI (decided 12 Dec 2026: J1 and A2)

**Decision (12 Dec 2026).** J1 for unattended work and A2 for the Admin UI are confirmed, built in that order.
The job identity is the Secman role `approlesm_jobrunner`, the same role name for every appspace. The job runs as
one Secman user, `appusersm_jobrunner`, which needs an `appspace_membership` row in each appspace it runs in. A run
is refused without that row. `sven` is not used.

**Obvious issue, accepted for the pilot.** One identity is a member of every appspace, so a compromise of that
identity reaches all of them. Mitigations: each run checks membership for its own appspace before it binds; each
trigger carries one appspace; runs are audited with the appspace id. Per-appspace users are the alternative if the
blast radius is not acceptable.

**J1 result (12 Dec 2026, pilot). Built, and run live once against a throwaway Postgres 17 database (13 Dec 2026).**
- Live run: default appspace listed in `causeway.jobs.appspace-ids` gave two GRANTED rows (`job:sample`, ACTIVE) on the
  20 s and 80 s ticks. The job logged "0 objects" because the appspace is empty. An ACTIVE appspace without membership
  gave a REFUSED row (`no membership`), and the job failed with a `JobExecutionException`. The dev database was not used.
- `AppspaceJobRunner.runIn(appspaceId, jobName, work)` checks that the job user is unlocked, that the appspace exists,
  that the job user has a membership, and that the appspace is ACTIVE. Each refusal writes a REFUSED audit row and throws,
  so the work does not run. A GRANTED row is written when a run starts. The appspace is bound only for the work, and the
  binding is cleared in a `finally`.
- `SampleJob` needs an appspace in its job data and runs as `appusersm_jobrunner`. It has no default appspace.
- `QuartzModule` schedules one job and one trigger per UUID in `causeway.jobs.appspace-ids`. The property is empty by
  default, so nothing is scheduled. An invalid UUID stops startup.
- Provisioning (decided 12 Dec 2026): migration `V2026.12.12.11.05__add_appusersm_jobrunner_secman_user.sql` creates the
  Secman user `appusersm_jobrunner` (UNLOCKED, no password), the role `approlesm_jobrunner`, and an `APPSPACE_MEMBER`
  membership in `default`. This is the one exception to manual provisioning. Migration `V2026.12.12.11.10` grants the
  role `MEMBER VIEWING ALLOW` on `SimpleObjects#listAll`, the only permission `SampleJob` needs. Other appspaces need an
  `appspace_membership` row added by hand before their id is listed in `causeway.jobs.appspace-ids`. Without the
  membership every run is refused and audited.
- Behaviour change: `SampleJob` no longer runs by default. It runs only after the property is set.
- Migration result (13 Dec 2026): the dev database `simplemultitenancy` was migrated at app startup. Flyway applied
  `V2026.12.12.11.00`, `11.05` and `11.10`; history ends at `2026.12.12.11.10`, all rows successful. Checked in the dev
  database: `appusersm_jobrunner` exists (UNLOCKED, no password) with `APPSPACE_MEMBER` in `default` only. A backup was
  taken before the migration. The dev app returned HTTP 200 afterwards.
- Tests: `AppspaceJobRunner_Test` (8), `SampleJob_Test` (3), `QuartzModule_Test` (3). Webapp suite 94 pass.
  `ValidateDomainModel_IntegTest` and `Smoke_IntegTest` boot with the new wiring.
- The scheduler uses the memory job store, so one app instance only.

**A2 result (12 Dec 2026, pilot). Built, committed (`feaae09`), and run live once over HTTP (13 Dec 2026).**
- `AdminAppspaceSelectPage` at `/wicket/admin/appspace` lists the operator's own memberships
  (`AppspaceAccessStore.memberships`, backed by `appspaces_directory.func_list_memberships`). Choosing one calls
  `AdminAppspaceSelection.select`, which re-checks the user, the membership and ACTIVE status on the server. The
  client's value is never trusted. The choice is stored as the Wicket session attribute
  `indeftly.appspace.admin.selectedAppspace` (`AdminAppspaceSelection.Selected`). "Clear" removes it.
- `AdminAppspaceSelectionInitializer` (a `WicketApplicationInitializer`) mounts the page and passes the store and user
  service to it through application metadata, so the page holds no Spring references.
- `AdminAppspaceFilter` re-checks a stored selection on every request, before Wicket runs. A selection that no longer
  passes is removed and audited as REFUSED ("selection ended: ..."). The page's own selection is audited as GRANTED
  (path `admin:select`) or REFUSED, with the reason.
- `AppspaceRequestContext.verifiedAppspace()` has a third source: the session selection. It is read after the thread
  binding and the bearer request attribute, so a bearer-verified request is not affected.
- Migration `V2026.12.12.11.00__add_func_list_memberships.sql`: `SECURITY DEFINER`, `STABLE`, `search_path` fixed,
  EXECUTE for `appuser_runtime` only. The runtime role has no direct access to the membership table.
- Verified: `AdminAppspaceSelection_Test` (7 pass); webapp suite 101 pass; `Smoke_IntegTest` and
  `ValidateDomainModel_IntegTest` boot with the new beans. The migration was applied to the scratch Postgres
  (`scratch4c`, which already had the earlier migrations) inside one transaction with seed rows, then rolled back. The owner sees the seeded membership; `appuser_runtime` gets one
  row for the member and none for another user; a direct read of the membership table is denied; PUBLIC has no EXECUTE.
- Decided within A2: the selection ends when the membership fails or when the Wicket session ends (logout or the
  session timeout). No separate idle timer is added. Not built: a header dropdown (A3). The page is not reached by the
  integration tests.
- Live run (13 Dec 2026): the built jar with `POSTGRESQL,ADMIN_UI` on a throwaway Postgres 17 database (not the dev
  database). The session was driven over HTTP with `curl`, not a graphical browser. Signed in as `secman-admin`, then
  `/wicket/admin/appspace` was checked in two states:
  - No membership: the dropdown listed only "Choose One" (fail-closed).
  - With an `APPSPACE_ADMIN` membership in `default`: Select was accepted and audited as GRANTED (`admin:select`,
    "admin selection").
  - After the membership was deleted and the page reloaded: the selection was cleared and audited as REFUSED
    (`admin:select`, "selection ended: no membership").
  - The page itself is still Causeway's default sign-in page, and the browser-rendered page was not checked.

Current state. `SampleJob` runs only when `causeway.jobs.appspace-ids` is set (J1), and then as `appusersm_jobrunner` in
each listed appspace. Admin UI work runs bound only after the operator selects an appspace on `/wicket/admin/appspace`
(A2). Unbound work (no selection) is decided by Secman alone, as before. The sign-in page is still Causeway's default
`WicketSignInPage`, which `CausewayWicketApplication.getSignInPageClass()` returns.

**Unattended jobs**

Requirements: a job runs only in the appspace it is configured for; its identity is a Secman user with a membership
there; a failed membership check stops the job and does not fall back to the default appspace; each run is audited.

- **J1 (recommended for the pilot): one trigger per appspace.** The trigger's JobDataMap holds the appspace UUID and the
  service username. A runner, `AppspaceJobRunner.runAs(username, appspaceId, work)`, checks membership with
  `AppspaceAccessStore.lookup` and refuses when the user is not a member or the appspace is not ACTIVE. It then binds the
  appspace, runs the work in an interaction as that user, and clears the binding in a `finally`. The per-action
  `AppspaceAuthorizor` applies too, because the appspace is bound, so the job cannot do more than its membership allows.
  Reuses the bind, store and authorizor. Cost: one trigger per appspace, which makes a trigger part of provisioning.
- **J2: one job that enumerates the ACTIVE appspaces.** It runs the work in each one under the same bind and clear. Needs a
  `SECURITY DEFINER` function to list ACTIVE appspaces, because the runtime role has no direct registry access. One
  failing appspace must not stop the others. Suits many appspaces; more code than J1.
- **J3: a scoped token from the exchange endpoint.** The job obtains a short-lived token and goes through the bearer
  bridge like a client. This removes the special path. It depends on the exchange endpoint, which is not built. Preferred
  once the exchange exists.
- **J4: a database role per job or per appspace.** Not proposed. It multiplies roles and grants, and RLS already isolates
  by the bound UUID.

Cross-cutting: the memory job store means every app instance fires its own triggers. Run one instance, or use a clustered
store, before more than one instance runs. Not decided here.

Decided: each run is written to the access audit. GRANTED when a run starts, REFUSED on a membership failure.

**Admin UI appspace selection**

Requirements (section B.3 above): the selection is server-side, audited and checked on every request. A value sent by the
client is never trusted without a membership check. Platform pages still work with no selection.

- **A1: a dropdown on the sign-in page.** Subclass `WicketSignInPage` and add a dropdown of the operator's appspaces. One
  step, but the list has to be shown before the password is checked, so it leaks appspace names unless the list is
  shown only after the username is validated. Switching needs logout and login again. Not recommended.
- **A2 (recommended): selection after sign-in, on a separate page.** The operator picks an appspace from the list of
  their memberships. The choice is stored as a Wicket session attribute, after a membership check, and a SELECTED audit
  row is written. Switching repeats the selection and is audited. The sign-in page stays unchanged, and switching needs no
  new login. Needs a `SECURITY DEFINER` function that lists one user's memberships.
- **A3: the same as A2, as a header dropdown** instead of a page. The validation is identical; only the control differs.

Binding for Wicket: `AppspaceRequestContext` gets a third source, the Wicket session attribute, read through
`RequestContextHolder`. The attribute is written only by the selection code. Each request checks membership again (one
lookup), so a revoked membership ends the selection at the next request. `AppspaceSessionListener` needs no change.

Platform scope: the registry and membership screens run with no selection, so they need only Secman and the platform role.
Appspace-data actions run bound, so `AppspaceAuthorizor` applies to them. Without this split, an operator could not list
appspaces they are not a member of.

Open choices: whether the platform-role check goes in `AppspaceAuthorizor` or in a separate authorizor for the Admin UI;
and when a selection ends (proposed: at logout and after the 15-minute idle timeout).

Order (decided): J1, then A2. Both reuse the bind and clear code and the authorizor. A2 needs one new `SECURITY DEFINER`
function for the membership list.

#### Internal Admin UI (proposal)

Purpose: platform staff inspect appspaces, manage memberships and perform provisioning actions. It is for internal
operators only. It is not part of the client REST API and is never exposed to client deployments.

**A. Placement and scope**

1. Built-in Causeway Wicket UI, enabled only by the Spring profile `ADMIN_UI` (`application-ADMIN_UI.properties`).
   Client deployments do not set this profile, so the pages do not exist there.
2. Separate deployment: a compose service `admin` on an internal network, not published to the host or the public
   ingress. Access is through VPN or an internal reverse proxy with network allow-listing.
3. Restricted menus: only the admin pages (appspace list, memberships, audit view). Generic domain pages for application
   entities are hidden unless an admin page needs them.

**B. Authentication and session**

1. Operators are Secman users with a platform role (for example `PLATFORM_OPERATOR`). This role is global and separate
   from appspace roles. The admin app uses the same `Authenticator` and `Authorizor` as step 4 of the 4B section, with
   the platform role check added.
2. Login requires a password and, recommended, a TOTP second factor. Failed logins are rate-limited and lock the account
   after a set number of attempts (values to be chosen).
3. After login, the operator selects one working appspace from the registry. The selection sets
   `app.current_appspace` for that session and writes an audit row. Switching appspaces is an explicit action that
   repeats the selection and is audited. There is no cross-appspace view by default.
4. Session cookies are `Secure`, `HttpOnly` and `SameSite=Strict`. Idle timeout about 15 minutes. The session ID is
   regenerated at login and invalidated at logout.
   *Status (15 Dec 2026):* regeneration at login verified by a fixation test. Idle expiry verified at 60 seconds (14 and 15 Dec)
   and at the default 15-minute timeout (15 Dec, 960 s idle, `2026-12-15-idle-expiry-default-timeout`).
5. CSRF protection is enabled on every form. The spike (F, step 1 below) confirms that Wicket's CSRF prevention is active
   for every action.

**C. Authorization**

- Platform pages require `PLATFORM_OPERATOR`.
- Appspace-scoped actions (membership changes, status changes) also require an appspace admin membership in the
  selected appspace (identity section, step 3). Platform role alone is not enough for data inside an appspace.
- An operator who is not a member of appspace A cannot act inside A. There is no break-glass path in the app (open item
  7, decided 8 Dec 2026: none). An emergency fix is a logged DBA action outside the app (see "Break-glass (open item 7)").

**D. Database role**

- The admin app connects with its own role, `approle_admin`, not `appuser_runtime`. It has `LOGIN NOSUPERUSER
  NOBYPASSRLS`, the same DML grants as the runtime role on the application tables, and `EXECUTE` on a listing function
  for registry names (for example `simple.func_list_appspaces()`, `SECURITY DEFINER`, restricted to this role).
- Client deployments never receive `approle_admin` credentials. The runtime role keeps no registry listing access.
- Registry writes stay in the psql provisioning script (run as the migrator) until a UI write path is chosen.

**E. Audit**

Every admin login and failure, appspace selection, provisioning action, membership change and refused action is written
to the append-only audit table (identity section, step 8). Each row records the operator, the action, the target
appspace (UUID and slug), the client address, the result and the time.

**F. Implementation steps (when approved)**

1. Spike Wicket: confirm CSRF prevention, cookie flags, and that the profile hides the pages in client deployments.
2. Add `application-ADMIN_UI.properties` with the Wicket and login settings.
3. Add `approle_admin` to `01-roles.sql` and the grants (`03-grants.sql`), and the listing function to the migration
   folder. Verify with `04-verify.sql`.
4. Implement the authorizer checks for platform and appspace roles.
5. Restrict menus and pages to the admin set.
6. Add a compose service `admin` on an internal network, with `approle_admin` credentials.
7. Tests: a request without CSRF token is refused; a non-operator is refused on admin pages; after selecting A, B's
   rows are not visible; a selection, a refusal and a provisioning action each write an audit row; the admin routes
   return 404 with the `ADMIN_UI` profile absent.

### Phase 4C: appspace entitlements (DONE, about 90%; gaps listed)

Plans, expiry and grace, so an appspace can be limited or billed by plan. Enforcement is in the bind path, decided in
application code (`AppspaceAccessGate`). Commits: `443ef6b` (migration, gate, filter, tests), `0933c62` (generator and
plan-change script), `424eb9b` (db README and recipe), `05ae360` (verify template checks `func_check_access`).

- **Schema** (`V2026.12.12.10.00__add_appspace_plan_expiry_and_grace.sql`): `appspaces_directory.appspace_plan` with
  `plan_code`, `display_name`, `max_users`, `max_records` (NULL = unlimited) and `active`. Seeded `INTERNAL`, `TRIAL`
  and `STANDARD`. The runtime role has no access to it. The registry gets `plan_code` (default `INTERNAL`),
  `valid_until` (timestamptz, NULL = no expiry) and `grace_days` (default 14, 0 to 365).
- **Functions**: `func_check_access(username, appspace_id)` returns `is_member, appspace_status, valid_until,
  grace_days`. It is the bind-path call. `func_resolve_appspace(slug)` returns `appspace_id, status, plan_code,
  valid_until, grace_days`, for verification and the planned exchange. Both are `SECURITY DEFINER`.
- **Decisions** (audited before the verdict; the client gets 403 `access denied`, or 503 `access check unavailable`
  when the audit write fails):

  | Condition | Verdict |
  |---|---|
  | `PENDING` | refused, `not yet provisioned` |
  | other status not `ACTIVE` | refused, `appspace not active` |
  | `now` at or before `valid_until` | granted |
  | after `valid_until`, within `grace_days` | GET, HEAD and OPTIONS granted, `granted in grace period`; other methods refused, `write refused in grace period` (POST to `/graphql` counts as a write) |
  | after `valid_until` + `grace_days` | refused, `expired` |

  Grace is `valid_until + grace_days` with `now` compared as an instant. `grace_days = 0` expires at `valid_until`.
- **Where it applies**: the gate runs on bearer-protected paths only (`/restful`, `/graphql`, `/custom/`, `/api/`).
- **Limits**: `membership-grant.sql` checks `max_users` for new memberships only. `enforce_limits` is `on` by default
  (17 Dec 2026); `off` gives a NOTICE only. `max_records` is enforced in the database by migration
  `V2026.12.17.10.00__enforce_plan_record_limit.sql` (BEFORE and AFTER statement triggers on `simple.simpleobject`, with an
  advisory lock per appspace). A new tenant table needs the same two triggers.
- **Generator**: `indeftly/indeftly-appspace/indeftly-appspace-core/db/postgres/appspace-generate.sh` validates the slug, plan, grace, expiry and members, then
  writes `01-registry.sql`, `02-memberships.sql`, `03-verify.sql`, `INSTRUCTIONS.md` and `manifest.json` (SHA-256 of
  each file) to `indeftly/indeftly-appspace/indeftly-appspace-core/db/postgres/generated/<slug>/`. That folder is git-ignored. The generator reads no secrets.
  Activation is explicit (PENDING to ACTIVE, INSTRUCTIONS step 4).

**Gaps (not built):**

- `max_records` is enforced for `simple.simpleobject` only. The count runs on every insert statement, so cost grows with
  the appspace's row count (not measured). Migrator writes are not counted.
- Step 5 of Phase 4B (Authorizor) is done for the pilot (see the Phase 4B table, row 5). Not a gap.

**Verification (12 Dec 2026):**

- `AppspaceAccessGate_Test`: 17 tests pass. Full webapp suite (`mvn -o test`): 56 tests pass.
- Scratch database `mt_scratch_4c`: migration applied. `appuser_runtime` has no `SELECT` on `appspace_plan`, and has
  `EXECUTE` on `func_check_access`.
- Generator: dry run, five invalid-input cases (slug, reserved slug, expiry, grace, role), and a real run for
  `acme-test` with `--valid-until 2027-12-31T23:59:59Z`. Applied in order on scratch: 01 kept the expiry at
  `23:59:59Z` (the earlier `00:00:00Z` in a stale folder did not reproduce), 02 granted the memberships once the Secman
  user existed (the guard refuses an unknown user), and 03 returned `t | t | f | f | f`.
- `--valid-until none` with no members: 01 stored a NULL expiry, and the appspace was created as PENDING.
- `enforce_limits` on scratch, in a rolled-back transaction: `off` gave the NOTICE and the grant; `on` raised
  `plan user limit reached`.

### Phase 5: EclipseLink hook and caching — DONE, 83% built (5 of 6 items; item 4 deferred by decision, 17 Dec 2026)

**Status (17 Dec 2026): all items resolved.**
- Items 1, 2, 5, 6: built.
- Item 3: `AppspaceSessionListener_Test` covers the acquire path with no verified token (default appspace) and the reset
  on release, with mocked JDBC (21 tests pass). Live check on the scratch Postgres (`mt_scratch_5c`, probe schema dropped
  afterwards), as `appuser_runtime` with RLS enforced: a session-scoped `set_config(..., false)` in autocommit gave 2 rows
  for appspace A; the value persisted across autocommit statements; after reset the read gave 0 rows; an insert with the
  reset value was refused by `WITH CHECK`. So reads outside a transaction are covered by the session-scoped setting.
- Item 4: decided not to apply `@Multitenant` for now. `appspace_id` is set by column default from `app.current_appspace`
  (migration `V2026.12.17.10.10`), with `NOT NULL` and `WITH CHECK` as the enforced guards. `@Multitenant` would make
  EclipseLink write `appspace_id` from Java again and would duplicate the RLS check. Revisit if a second defence layer
  for JPQL reads is required.

1. Add `AppspaceRlsSessionListener extends SessionEventAdapter`. Override `postBeginTransaction` and run
   `SELECT set_config('app.current_appspace', ?, true)` with the resolved appspace, or an empty string when none.
   The `true` argument would make it transaction-local, so the value resets on commit or rollback and cannot leak to a
   pooled connection. As built, the listener uses the session-scoped form, `set_config(..., false)`, on acquire and
   resets it on release (item 3's option, applied to every checkout; see the revision log, and
   `2026-12-15-listener-live-check` for the live check). The live check shows the setting; row isolation is still
   checked live only (phase 4B step 8).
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
   `appspaces_directory.func_check_access` only (Phase 4C). The runtime role has no direct access to the registry,
   memberships or plan tables.

### Phase 6: Docker deployment — DONE, 100% (18 Dec 2026)

Status (18 Dec 2026): the compose stack was run as a separate project (`mt-verify`, fresh volume, ports 25442 and 28081).
- Init script ran on first start with no errors. Flyway applied all 20 migrations as `appuser_migrator`. The app started
  and its pool connects as `appuser_runtime`.
- `setup.sh grants` and `setup.sh verify` exit 0. `appuser_runtime` and `appuser_migrator` are not superusers and do not
  bypass RLS. `simple.simpleobject` has RLS enabled and forced. Runtime `CREATE TABLE` in `public` is denied, and a read
  without an appspace setting returns 0 rows.
- Existing-volume procedure exercised: `setup.sh init` re-run on the populated volume exits 0, and the admin login is
  left as a superuser. `01-roles.sql` no longer creates or resets the `postgres` role (item 5 below).
- The existing `simplemultitenancy` volume (made before these scripts were mounted) still needs `setup.sh init` and then
  `setup.sh grants`. It was not changed by this verification.
- Item 5 (admin password reset) is resolved: `01-roles.sql` manages only the two application logins.
- The README.adoc "Docker / PostgreSQL" section and `webapp/db/postgres/README.md` are updated.

Original plan:

1. `postgres` service: mount `./db/postgres` at `/db-scripts` (read-only), mount `db/postgres/setup.sh` at
   `/docker-entrypoint-initdb.d/00-setup.sh`, and set `SQL_DIR=/db-scripts`.
2. Add `PG_MIGRATOR_PASSWORD`, `PG_RUNTIME_PASSWORD` and optional role names (`PG_MIGRATOR_ROLE` default
   `appuser_migrator`, `PG_RUNTIME_ROLE` default `appuser_runtime`) to `.env.example`. Keep `.env` git-ignored.
3. `app` service: `POSTGRES_USER` becomes the runtime role and a separate `FLYWAY_USER`/`FLYWAY_PASSWORD`
   pair becomes the migrator. Update `application-POSTGRESQL.properties` to match (see phase 5, item 6).
4. Startup order: `init` runs on first start only. For an existing volume, run `docker compose exec postgres
   /db-scripts/setup.sh init` once, then `setup.sh grants` after each migrating deployment.
5. Provisioning in Docker: run `indeftly/indeftly-appspace/indeftly-appspace-core/db/postgres/appspace-provision.sql` through `docker compose exec postgres` with the migrator
   role. It is not run automatically.
6. Docs: update `webapp/db/postgres/README.md` and the "Docker / PostgreSQL" section in `README.adoc`.

### Phase 7: verification — 79% DONE (18 Dec 2026)

Progress: 9.5 of 12 checklist items. Eight are passed in full, three are partial (half credit each: scripts, registry,
regression), and one is open (EclipseLink cache isolation).

Status (18 Dec 2026), run against the scratch container `mt_scratch_p7` (postgres:17, migrations through
`V2026.12.17.10.10`):

- Passed: `06-registry-test.sql` (registry, resolution, direct-access denial, FK, per-appspace unique keys),
  `05-rls-isolation-test.sql`, `07-pool-and-index-test.sql` (pool reuse D1 to D4, `EXPLAIN` E1 and E2),
  `04-verify.sql` (needs `-v app_db -v migrator_role -v runtime_role`), `AppspaceAccessGate_Test`,
  `JdbcAppspaceAccessStore_Test`, `AppspaceSessionListener_Test`, `provision.sql` refusing reserved slug `admin`.
- Passed: `webapp` (`mvn test`, 13 tests) and `module-simple-tests` (`mvn test`).
- Not yet verified: `setup.sh init` run twice (idempotency) on a fresh volume; EclipseLink `em.find` cache isolation
  across A and B (the unit test covers the listener, not the cache).
- Gap: the reserved-slug list exists only in `appspace-provision.sql`. No application-side list exists, so the
  "rejected by the application" check is not implemented. Either add the application list or drop that wording.

Checklist:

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

## Identity and token integration (proposals)

The presentation layer is separate web, iOS and Android clients that call a REST API. There are no server-side
HTTP sessions for the appspace. Identity is carried by short-lived bearer tokens (phase 4). None of the steps
below is decided yet. They build on phases 4 and 5. The phased implementation proposal, with the decisions needed,
is in [APPSPACE_IDENTITY_TOKEN_IMPLEMENTATION_PLAN.md](APPSPACE_IDENTITY_TOKEN_IMPLEMENTATION_PLAN.md) (18 Dec 2026).

1. **Token issuance and client storage.** Users sign in through an OIDC or OAuth2 provider using the authorization
   code flow with PKCE. Access tokens last about 5 to 15 minutes. Refresh tokens rotate on each use. Clients keep
   them as follows:
   - iOS and Android: Keychain and Keystore for refresh tokens.
   - Browser SPA: access token in memory only, never in `localStorage`. If tokens must stay out of the browser, use a
     backend-for-frontend instead.

2. **Appspace token exchange.** `POST /api/v1/appspaces/{slug}/token` resolves the slug with
   `appspaces_directory.func_resolve_appspace`, checks membership (step 3), refuses `SUSPENDED`, `ARCHIVED` and non-`ACTIVE`
   appspaces, and returns an access token with the claim `appspace_id` (the verified UUID) and the membership
   version (step 5). The exchange is the only place where a slug becomes a UUID. The audit row (step 8) is written
   for every exchange, granted or refused.

3. **User-to-appspace membership.** *Corrected 18 Dec 2026 (phase 0 spike).* The table is already built as
   `appspaces_directory.appspace_membership` (migration `V2026.12.11.10.00`), keyed by `username` (the Causeway user
   name), with `role`, `membership_version`, `granted_at` and `granted_by`. Runtime reads go through the `SECURITY
   DEFINER` function `func_check_access`. Do not add `simple.appspace_membership`. Users with no membership are
   refused at exchange. Gap: `func_check_access` does not return `membership_version` yet (see the spike note, F2).

4. **Per-request check.** On each API request the server verifies the token signature, checks the `appspace_id`
   claim against the membership table, and passes the UUID to the phase 5 hook. Use either a per-request lookup
   (simplest, fine at modest scale) or a cache keyed by `(user_id, appspace_id, membership_version)`. Do not check
   per query: RLS handles that.

5. **Revocation.** Removing a membership or suspending an appspace must take effect within one access-token
   lifetime (about 5 to 15 minutes), and immediately where the per-request lookup is used. Refresh-token rotation
   stops a removed user from renewing. The membership version is checked on each request, so a changed version
   forces a new exchange. Suspended appspaces are also refused at exchange time by `appspaces_directory.func_resolve_appspace`.

6. **Switching appspaces.** The client calls the exchange endpoint for the target appspace and receives a new
   token. Each token is scoped to one appspace. Switching never happens implicitly from a URL or a header alone.
   The client discards the previous token's cached data.

7. **Roles within an appspace.** *Deferred for the pilot (16 Dec 2026). Membership is the only check for now.
   `membership-grant.sql` accepts a `role` value (`APPSPACE_ADMIN`, `APPSPACE_MEMBER`, `APPSPACE_VIEWER`), but
   nothing reads it: `func_check_access` returns only `is_member` and `appspace_status`, and
   `AppspaceAuthorizor` checks membership only. Trigger to build: a client needs a UI or action split by role.*
   The intended design: define the appspace roles above. Causeway's own role and permission model (`ApplicationRole`,
   `ApplicationPermission`) still decides what each action may do. The appspace role only decides which appspace
   the user can act in. Keep the two separate to avoid duplicating rules. Roles may be placed in the token claims
   if the client needs them for UI decisions, but the server always re-checks.

8. **Audit logging.** Record each token exchange (granted or refused), each refresh that fails because of
   revocation, and each refused access (user, requested slug or UUID, appspace status, reason, timestamp). Store
   it in an append-only table in a separate schema that the runtime role can insert into but not update or delete
   from. This table is not under the RLS policy.
   *Corrected 18 Dec 2026 (phase 0 spike).* The table is built as `appspaces_directory.access_audit`, with append-only
   triggers. The runtime role writes rows only through the `SECURITY DEFINER` function `func_record_access`, not by a
   direct insert. Exchange and refresh refusals are not yet wired to it (proposal phase 5).

9. **Enforcement point: app or database.** The app enforces identity and membership. RLS enforces that a query sees
   only its own appspace. The database does not know users, so it cannot be the only check. The combined model is
   the baseline. A later option is to pass the user ID into the session as `app.current_user` and use it in policies
   for user-level rules, but only if a concrete need appears.

10. **CORS and transport.** The API must allow only the known web origins. No custom header is needed for the
    appspace, so the CORS allow-list covers only `Authorization` and the content headers. Credentials are not sent
    as cookies. Mobile apps are not subject to CORS. Proxies must not cache responses that differ by token.

11. **Causeway REST authentication (spike before phase 5).** Confirm how Causeway's security layer validates bearer
    tokens for Restful Objects and the app's own endpoints. If it assumes server sessions, the integration is the
    largest unknown and is a spike before phase 5.

12. **Interaction with Causeway secman.** Causeway's `ApplicationUser` and `ApplicationTenancy` (`ATPATH`) are
    a hierarchy, not an appspace. Options: (a) keep them as they are and map each appspace to one `ATPATH` root;
    (b) replace `ATPATH` with membership; (c) keep both and check each. Option (a) is the least change, option
    (b) the cleanest. Decide before phase 4 is implemented.

13. **Tests.** Add tests for: a user with no membership is refused at exchange; a membership removed mid-session is
    refused on the next request or refresh; a suspended appspace is refused at exchange for members; a token for
    appspace A is refused against appspace B's data; a switch returns only the new appspace's rows; a request with
    a missing or foreign `Origin` is refused by CORS; and the audit row is written for a refused exchange.

## Tenancy storage model (analysis, not decided)

The current design is one shared database and one shared schema, with `appspace_id` on every application row and RLS
as the enforcer. This section compares it with two alternatives so the choice is recorded. Nothing here is
implemented.

The identity design (phase 4 and the identity section) works the same under all three models. The token carries one
verified `appspace_id`, and only the storage target behind it changes.

### Options

| Aspect | Shared DB, shared schema (current) | Shared DB, schema per appspace | Database per appspace |
|---|---|---|---|
| Isolation enforced by | RLS policy plus app context | Schema grants, `search_path` | Separate database and credentials |
| Migrations | One Flyway run | One run per schema (loop over N) | One run per database (loop over N) |
| Connections | One pool | One pool, routing per transaction | Routing `DataSource`, one pool per database |
| Causeway and EclipseLink | No change beyond phase 5 | Single persistence unit assumes one schema; entity `@Table(schema = SimpleModule.SCHEMA)` must become dynamic | Largest change: one `DataSource` assumed |
| Backup and restore one appspace | Filtered dump and restore | `pg_dump -n` per schema | Native per-database backup |
| Cross-appspace reporting | Simple | Multi-schema queries | Multi-database; needs a federation layer |
| Catalog and server overhead | Lowest | Grows with schema count | Highest (connections and memory per database) |
| Failure mode | Missed context leaks data | Wrong `search_path` hits another schema | Wrong pool hits another database |
| Fit | Many small appspaces | Medium count, per-tenant grants | Regulated or large appspaces, residency needs |

### Comments

**Shared database, shared schema (current).** Best default for many small appspaces. The composite key
`(appspace_id, id)`, the registry foreign key and the fail-closed policy already exist. The weak point is that
isolation depends on every query running in a context-setting transaction. A missed `set_config` or a table without a
policy leaks data, so the phase 7 checks and a table inventory must run whenever a table is added.

**Shared database, schema per appspace.** The data model already carries the tenant key, so the change is mostly
mechanical in the database. The application side is not mechanical. `SimpleObject` uses
`@Table(schema = SimpleModule.SCHEMA)`, a compile-time constant, so the schema cannot vary per appspace without
reworking the metadata. Causeway's single persistence unit and EclipseLink's metadata and cache assume one schema.
Thousands of schemas also slow catalog-heavy tooling. This is the most invasive option for the framework layer.

**Database per appspace.** Gives the strongest isolation and independent backup, restore, upgrade and sizing. It needs
a routing `DataSource` keyed by the verified `appspace_id`, one pool per database, and a provisioning service in
place of `appspace-provision.sql`. Migrations and provisioning run across N databases. Cross-appspace operator views
become a multi-database problem. Each database adds fixed PostgreSQL overhead.

### Recommendation

- Keep the shared schema with RLS as the default. It is what phases 2 to 7 build.
- Record a storage target per appspace in `appspace_registry` (for example `storage_kind`: `SHARED`, `SCHEMA`,
  `DATABASE`), defaulting to `SHARED`. This keeps a later move possible for a large or regulated appspace without
  changing the identity model. Adding the column is a schema change and is not done now.
- Do not implement the schema or database options until a customer requires one. Before then, measure the expected
  number of appspaces, data volume per appspace and the largest tenant.

### Making the schema dynamic (analysis, not decided)

Question: can code changes select the schema per appspace at runtime? Yes, but not with the current code. This
analysis made no code changes.

What pins the schema today:
- `SimpleObject` uses `@Table(schema = SimpleModule.SCHEMA)`. Annotation values are compile-time constants, so an
  annotation cannot choose a schema per request. `SimpleModule.SCHEMA` is `"simple"`.
- Every Flyway migration under `db/migration/POSTGRESQL` hard-codes the `simple.` qualifier.
- Causeway runs one persistence unit with one EclipseLink session, so there is one schema mapping for the whole
  application.
- The Causeway schemas (`causewayExt*`) have fixed names created by migration. They stay shared under every option.

Options:

1. **`search_path` per transaction (smallest change).** Remove `schema=` from the entity annotations. At the start of
   each transaction, run `SET LOCAL search_path = <appspace schema>, causewayExt...`. `SET LOCAL` ends with the
   transaction, so it is safe with pooled connections. The same transaction hook that sets `app.current_appspace` for
   RLS (phase 5) can set both values. Failure mode: a query issued outside the hook runs against whatever
   `search_path` the connection has, so the hook must be mandatory. The schema name must come from the registry, never
   from the request.
2. **EclipseLink schema discriminator (spike done, 7 Dec 2026: not viable as a dynamic schema mechanism).**
   Version: Causeway 3.6.0 BOM sets `eclipselink.version` to 4.0.9. Source review of the 4.0.9 sources jar:
   - The schema policy exists: `org.eclipse.persistence.descriptors.SchemaPerMultitenantPolicy`. It is enabled only by
     `eclipselink.multitenant.strategy=external` (`EntityManagerSetupImpl.updateTenancy`), and it is project-wide.
   - The tenant value is passed as `eclipselink.tenant-schema-id` on each `EntityManager`.
   - It does not qualify table names. `getTable`, `getTableName` and `setTableSchemaPerTenant` return the table
     unchanged; the javadoc says "schema is set by the datasource". The schema must already be selected on the
     connection (for example a proxy datasource or `search_path`).
   - The javadoc limits it to projects with no `@Multitenant` entities, a shared EMF, shared cache disabled, and no
     `@Entity` that defines a schema. `SimpleObject` has `@Table(schema = "simple")`, so this policy conflicts with
     the current mapping.
   - Not tested at runtime. The conclusion rests on the source and javadoc. Causeway would also have to set the
     tenant property on every `EntityManager`, which is a framework change. The option gives no advantage over option 1.
3. **One persistence unit per schema.** Rejected. It is static and only works for a small, fixed set of schemas.

Effects on the rest of the design:
- **Migrations:** Flyway would run once per appspace schema (a loop over the registry). The schema creation script and
  the table migrations become per-schema.
- **Grants:** `03-grants.sql` and the default privileges would apply per schema.
- **RLS:** redundant inside a per-appspace schema, but cheap defence in depth. Keep it.
- **Registry and resolver:** `appspaces_directory.appspace_registry` and `appspaces_directory.func_resolve_appspace` sit in
  their own schema, not in the tenant schema (see "Decisions this creates"). The registry would record each appspace's schema name. That name becomes an SQL identifier, so it must be validated
  against an allow-list pattern before use.
- **Provisioning:** `appspace-provision.sql` would also create the schema and run its migrations.

Recommendation: option 1 is the practical route, because it reuses the per-transaction hook that RLS already needs.
Option 2 was spiked on 7 Dec 2026 and is not recommended (see option 2 above). Any dynamic schema work belongs to the
schema-per-appspace option, which stays off until a customer requires it.

Requirements from the user (7 Dec 2026):
- The dynamic approach must be documented in full.
- It must not prevent the static approach. `@Table(schema = "simple")` stays valid for the default case.
- The choice between static and dynamic schema is configurable, and the static approach is the default.

### Decisions this creates

- Shared schema with RLS as the default: confirmed (6 Dec 2026, see "Resolved open items").
- `storage_kind` is added to the registry now, with default `SHARED` (6 Dec 2026, migration
  `V2026.12.06.10.00__add_storage_kind_appspace_registry.sql`). Allowed values: `SHARED`, `SCHEMA`, `DATABASE`.
  Only `SHARED` is used by the application.
- Registry location: option 1, a separate schema in the same database, is the recommendation and is implemented (6 Dec 2026).
  The schema is `appspaces_directory`, which keeps control-plane data apart from the tenant tables in `simple`.
  The migrator owns it. The runtime role has `USAGE` and `EXECUTE` on the resolve function only. Option 2 (a separate
  database) is not chosen; it would need a second datasource, a second Flyway history and cross-database provisioning.
- If a per-database option is ever needed, the `@Table` schema constant and the single `DataSource` are the two
  places to change first. Check both before estimating.
- Dynamic schema: option 1 (`search_path` per transaction) is the design. The EclipseLink spike (option 2) is done and
  not viable (7 Dec 2026). Dynamic work must not start before the schema-per-appspace option is needed.

## Phase 5 pre-work: multi-tenancy without entity code (analysis, 11 Dec 2026)

Status: analysis only. No code changed. The EclipseLink shared-cache test is deferred by user decision (11 Dec 2026).

Question: can the current approach isolate appspaces without changing entity classes?

| Concern | Covered without entity changes? | Basis | Gap |
|---|---|---|---|
| Row reads | Yes | `appspace_isolation_policy` with `FORCE` on `simple.simpleobject` applies to every runtime query (EclipseLink, GraphQL, raw JDBC). | Each new appspace table needs the same policy in a migration. |
| Connection context | Yes | `AppspaceSessionListener` is registered in `application-POSTGRESQL.properties`. Empty context matches no rows. | The appspace value still comes from the default appspace until the request source is wired (phase 5 item 1). |
| Row writes into another appspace | Refused, not stored | `WITH CHECK` refuses a write whose `appspace_id` differs from the context. | `SimpleObject` maps `appspace_id` to the default appspace on persist (interim fix). An insert from appspace B is therefore refused by RLS, not stored under B. |
| Unique constraints | Yes, for `SimpleObject` | Phase 3 keys include `appspace_id`. | Repeat for every new table. |
| Entity discriminator (`@Multitenant`, `@TenantDiscriminatorColumn`) | No | Needs annotations on the entities. Without them, EclipseLink adds no `appspace_id` predicate. | RLS still filters rows, but index use is unverified (phase 7 `EXPLAIN`). |
| Shared cache | No | The EclipseLink shared cache is per EntityManagerFactory, not per connection. `em.find` for an id loaded under appspace A can return that object under B without a query, so RLS is bypassed. | Test not run (deferred). A global persistence property (for example `eclipselink.cache.shared.default=false`) needs no entity change. A per-entity `@Cache` change does. |
| Table schema | No | Entities hard-code `@Table(schema = "simple")`. `search_path` does not move tables. The EclipseLink schema-discriminator option is not viable (7 Dec 2026). | An `orm.xml` metadata override could redefine the schema without editing annotated classes. Untested. Needed only for schema-per-appspace. |

Config-only options: the shared-cache property, and the `orm.xml` override (untested). The listener is already config-only.

Correction to the 11 Dec answer: that answer listed a column `DEFAULT current_setting('app.current_appspace')::uuid` as
already working. It is not. Phase 3 chose no default, so a missing appspace fails. Inserts currently depend on the
interim entity default. A DB default would fix inserts without entity changes, but it reverses the phase 3 decision and
needs a recorded decision first.

Conclusion: the database layer (RLS, the `WITH CHECK` rule, constraints and connection context) isolates reads and
writes without entity changes. Two places depend on ORM configuration: the shared cache (reads can leak across
appspaces, so the cache test comes first) and the table schema (only for schema-per-appspace). The discriminator needs
entity annotations.

Order of checks when work resumes:
1. Shared-cache test (deferred): load the same entity id under appspace A, then under B, on one EntityManagerFactory.
   If B receives A's object, disable the shared cache globally, or isolate it, before relying on RLS for reads.
2. Insert source decision: a DB default versus the entity-sourced `appspace_id` (see correction above).
3. `EXPLAIN` check with `appspace_id` leading (phase 7).
4. `orm.xml` schema spike, only if schema-per-appspace is required.

## Open items

All 15 items in the decision table are closed (decided 8 Dec 2026). The table and the break-glass decision are now in
"Resolved open items".

Deferred items are listed below. Each item appears once, in one of the two tables. Status values: **Deferred** means
a decision was made to postpone; **Open build work** means it is not decided, only not done.

### Deferred decisions

| Item | Group | Decided | Source | Reason | Reopens when |
|---|---|---|---|---|---|
| Appspace roles (identity section step 7) | Phase 4B | 12 Dec 2026 | Phase 4B step 5 result | Pilot uses Secman authorities plus membership only | A role model is needed per appspace |
| `external_subject` column and IdP mapping (open item 2) | Phase 4B | 12 Dec 2026 | Open item 2 | Needed only when an external IdP is adopted | An external IdP is adopted |
| Break-glass approval workflow (option ii) | Phase 4B | 8 Dec 2026; accepted risk 16 Dec 2026 | Break-glass decision (open item 7) | Option B: no approval step in the pilot. Accepted risk with a named owner and a logged review cadence | A second client goes live, or an auditor requires segregation of duties (then option ii, with approver role `approle_approver`) |
| EclipseLink shared-cache isolation test (step 1) | Phase 5 pre-work | 11 Dec 2026 | User decision | Reads may cross appspaces through the cache until the test runs | Phase 5 work resumes |
| Jib push to `docker.io` | Platform/other | 9 Dec 2026 | User decision | The Jib build is local only | A registry push is needed |
| SQL Server break-glass TRUNCATE trigger and role split | Platform/other | 9 Dec 2026 | User decision | Not covered by the PostgreSQL-only break-glass runbook | The `SQLSERVER` profile is brought into scope |

### Deferred build work

| Item | Status | Reason |
|---|---|---|
| Dynamic per-appspace schema | Open build work | `search_path` is set per connection with a configurable default (9 Dec 2026, step 5). Per-appspace schemas are not built (section "Making the schema dynamic"). |
| `SQLSERVER` profile | Open build work | Unchanged and not covered by this plan. |
| Plan step 6 (Jib build) | Done, push deferred | The build is local. The push is listed above. |
| Plan step 7 (`rename-verify` stack) | Done | The `rename-verify` stack is absent. |
| Expiry and grace check in Admin UI selection | Done, 16 Dec 2026 | `AdminAppspaceSelection` refuses `expired` past `valid_until` + `grace_days` and allows selection within grace. Unit tests: `AdminAppspaceSelection_Test` (11 pass). Live check not yet run. |
| Break-glass named owner (4B open items) | Open, gated on production | Login `appuser_auditor` is decided (16 Dec 2026). The owner is a role to be filled when needed, not a named person yet (17 Dec 2026). The named person must be recorded before production go-live. Not a blocker for the dev/pilot build. |
| Bridge behavioural test (4B step 4) | Open build work | `CausewayBearerAuthenticator_Test` has six behavioural tests (exact match, unlocked and locked users, unknown subject, null name, bearer-only). Open: the trust boundary is checked by `bridgeIsNotVisibleOutsideThePackage`, which checks modifiers only. No test calls the bridge from outside the package or through the filter. Package review is the only control. |
| Membership query cost (4B step 5) | Open build work | One membership query per visible or usable check. Not measured. |
| Sudo and perspective bypass enforcement (4B step 5) | Open build work | Causeway allows `causeway.sudo` and perspective members without the authorizor. `check-sudo-perspective.sql` detects a bad grant, is run by hand, and does not prevent one. |
| Cookie `Secure` flag (4B step 6) | Open, deployment requirement | `DOMAINAPP_COOKIE_SECURE` defaults to `false`. Any HTTPS deployment must set it to `true`. |
| Grace and expiry on cookie paths (4C gap, line 231) | Open build work | Grace and expiry gate bearer paths only. Client API cookies are refused with 401, so no cookie access reaches the API. Admin UI selection is gated (16 Dec, unit tests only). |
| RLS isolation script in CI (4B step 8) | Open build work | `05-rls-isolation-test.sql` passed 9 of 9 on 16 Dec 2026. It is run by hand; no Maven or CI job runs it. |

## Resolved open items

Re-verified on 6 Dec 2026. These items are closed and kept here with the evidence.

### Decisions recorded 8 Dec 2026 (open items 1 to 15)

Decisions are needed on the items below. Each row lists the options, the recommendation and the decision field.
Recommendations are not decisions until the Decision column is filled in.

| # | Item | Options | Recommendation | Decision |
|---|---|---|---|---|
| 1 | Membership model (`ATPATH`, identity section step 12) | (a) map each appspace to one `ATPATH` root; (b) replace `ATPATH` with membership; (c) keep both and check each | (c) | Chosen: (c), 8 Dec 2026 |
| 2 | Identity source | (i) local Secman passwords for the pilot (current); (ii) external OIDC provider mapped through `external_subject` | (i) for the pilot, (ii) later | Chosen: (i) for the pilot, (ii) later, 8 Dec 2026 |
| 3 | Wicket scope (phase 4B step 6) | (i) enabled everywhere (current); (ii) `ADMIN_UI` profile only; (iii) separate internal `admin` service, plus (ii) | (ii) with (iii) | Chosen: (ii) with (iii), 8 Dec 2026 |
| 4 | Cross-appspace operators | (i) none; (ii) platform role with an audited bypass policy; (iii) platform role lists appspaces but cannot read their data | (i) | Chosen: (i), 8 Dec 2026 |
| 5 | Admin UI writes | (i) psql script only (current); (ii) UI calls through `SECURITY DEFINER` functions; (iii) admin API | (i) now | Chosen: (i) now, 8 Dec 2026 |
| 6 | Admin database role | (i) separate `approle_admin`; (ii) reuse `appuser_runtime` with a listing function | (i) | Chosen: (i), 8 Dec 2026 |
| 7 | Break-glass (explained below) | (i) none; (ii) time-limited, audited, approved by a second operator; (iii) time-limited and audited, no approval | (i) | Chosen: (i), 8 Dec 2026 |
| 8 | Operator MFA and lockout values (phase 4B, Admin UI, B2) | Proposal: TOTP required; lock after 5 failures in 15 minutes for 15 minutes. Or other values | Proposal as written | Chosen: proposal as written, 8 Dec 2026 |
| 9 | Membership check (identity section step 4) | (i) per-request lookup; (ii) cache keyed by `(user, appspace, membership_version)` | (i) | Chosen: (i), 8 Dec 2026 |
| 10 | Token lifetime and refresh (identity section steps 1, 5) | Access token 5 or 15 minutes; refresh rotates on each use; reuse of an old refresh token revokes the session (yes or no) | 5 minutes; revoke on reuse | Chosen: 5 minutes; revoke on reuse, 8 Dec 2026 |
| 11 | Default appspace seed | (i) keep the fixed-UUID `default` row; (ii) remove it after moving all rows (foreign key is `ON DELETE RESTRICT`) | (i) | Chosen: (i), 8 Dec 2026 |
| 12 | Status semantics (phase 2 step 5) | Meanings as proposed (`PENDING`, `ACTIVE`, `SUSPENDED`, `ARCHIVED`). Open detail: `SUSPENDED` returns 403 or 404 | 403 | Chosen: meanings as proposed; `SUSPENDED` returns 403, 8 Dec 2026 |
| 13 | Reserved slug list (phase 2 step 4) | Confirm the list. Source: (i) Java constant; (ii) SQL; (iii) both, kept in sync | (iii) (current) | Chosen: (iii), 8 Dec 2026 |
| 14 | Slug routing | (i) path segment (current API design); (ii) subdomain only (wildcard DNS and TLS); (iii) both | (i) | Chosen: (i), 8 Dec 2026 |
| 15 | Provisioning interface | (i) psql script (current); (ii) admin API later | (i) now | Chosen: (i) now, 8 Dec 2026 |
| 16 | Default appspace slug | (i) keep `default`; (ii) `appspace000` (slug only; the UUID is unchanged) | (ii) | Chosen: (ii), 18 Dec 2026. Migration `V2026.12.18.10.00` renames the slug. Not a schema name |
| 17 | Schema per appspace | Separate decision. `appspace000` and `appspace001` are slugs for now and do not name schemas | Not decided here | Recorded 18 Dec 2026. Stays open until a customer needs it |

### Break-glass (open item 7)

**What it is.** A break-glass path would let a platform operator act inside an appspace they are not a member of, for
example to repair data during an incident. The app has no such path today. Under open item 4 (decided: none) and the
Admin UI rule in section C, an operator cannot act inside an appspace without membership.

**Options.**
- (i) None. No one acts in an appspace without membership. An urgent fix is a DBA action run with `psql` as the
  migrator role, outside the app. It is the same route provisioning uses (item 15).
- (ii) Time-limited, audited, approved by a second operator. Needs a grant table with expiry, an approval workflow,
  and a UI or script for approvals. None of this exists, and admin writes are psql-only (item 5).
- (iii) Time-limited and audited, self-granted. Faster in an incident, but one operator can reach any appspace's data,
  which weakens the separation the plan is built on.

**Decision (8 Dec 2026): option (i).** The pilot has no approval workflow, and an emergency path with no approval is a
standing risk. Option (ii) can be added later as a new decision if a real incident needs it.

**Decision (16 Dec 2026): option B, accepted risk.** The pilot keeps option (i): no approval step. The single-DBA route
is accepted as a standing risk, on these conditions:
- **Owner (decided 16 Dec 2026):** login `appuser_auditor`, a member of group role `approle_auditor` (chosen over `appuser_reviewer`). The owner is responsible for
  the review cadence below and for this acceptance. The owner is a role to be filled when needed (17 Dec 2026). The
  named person who uses this login must be recorded here before production go-live. Dev and pilot use may proceed without it.
- **Review cadence (decided 16 Dec 2026):** monthly. The owner reviews every `BREAK_GLASS_SQL` row in
  `appspaces_directory.break_glass_audit`, and each ticket behind it, using the query in the runbook ("Owner review"). The
  review is logged in the plan with the date, reviewer and outcome.
- **Approver role (reserved name, not created):** `approle_approver`. It is the role an option (ii) approval step would
  use. No migration creates it, and no code reads it. Creating it is part of the decision to move to option (ii).
- **Reopen trigger:** a second client goes live, or an auditor requires segregation of duties. At that point option (ii)
  becomes necessary and is a new decision.
- **Scope unchanged:** the controls above (gated migrator policy, audit table, runbook limits) still apply. This decision
  does not widen break-glass use.

**Required controls for the emergency DBA route:**
- Run as the migrator role, with a written reason, the appspace UUID and slug, and the ticket or incident reference.
- Record each action in the append-only audit table (`appspaces_directory.break_glass_audit`, identity section step 8)
  with the named DBA as operator (not a shared account), action `BREAK_GLASS_SQL`, and the reason. The INTENT row is
  written in the same transaction as the fix. The migrator policy requires it, so this is enforced, not optional.
- Keep the change to the smallest statement that fixes the problem. Do not disable RLS or `FORCE` as part of the fix.
- Review the change after the incident. Record the review in the revision log.

**Definition (9 Dec 2026).** Break-glass is a documented, audited, human-initiated exception. A named DBA runs one SQL
statement as the migrator role to restore service during an incident. It is not a normal path. It does not cover
routine data changes, provisioning, schema or role changes, or bypassing the audit table. Each use is enabled per
transaction by an INTENT audit row, uses the smallest fix, and never disables RLS or `FORCE`.

**Implementation (9 Dec 2026).** Runbook: `webapp/db/postgres/BREAK_GLASS_RUNBOOK.md`. Script:
`webapp/db/postgres/break-glass-fix.sql`. Database controls: migrations `V2026.12.09.10.00` (audit table, both
profiles) and `V2026.12.09.10.05` (gated migrator policy, PostgreSQL). Applied to the live PostgreSQL database on 9 Dec
2026 (see the revision log). The procedure is limited to the PostgreSQL profile.
The migrator policy covers `simple.simpleobject` only. The runbook and this section are reviewed after each use.

### Earlier resolved items

- 16 Dec 2026: sudo and perspective bypass (step 5) resolved by option 1: keep Causeway's behaviour and enforce the rule by
  provisioning control. `indeftly/indeftly-appspace/indeftly-appspace-causeway-secman-core/db/postgres/check-sudo-perspective.sql` lists every Secman user holding `causeway.sudo` or a
  perspective role, with their membership count. It is read-only and run by hand. Run on the dev database on 16 Dec 2026:
  0 rows. The perspective match is a name match (`%perspective%`); Causeway's perspective membership source was not confirmed
  in code, so confirm the name before relying on an empty result. No code changed; the bypass is not removed.
- 16 Dec 2026: automated RLS isolation check (step 8) run against the dev database: 9 of 9 pass, rolled back (`webapp/db/postgres/05-rls-isolation-test.sql`). The script is run by hand, not in CI.
- 16 Dec 2026: GraphQL non-member denial in a second appspace (steps 5 and 8) re-run live on port 38080: 11 of 11 (`graphql-denial-test.sh`).
- 15-minute idle re-run (design B4): closed 15 Dec 2026. Timeout `15m` (`0e3c375`), run at the default setting with 960 s
  idle; the session redirected to `/wicket/signin` (`2026-12-15-idle-expiry-default-timeout`).
- Appspace source: closed in phase 4. The scoped access token is adopted, and the path option is kept for
  multi-appspace views (phase 4).
- Registry schema location (6 Dec 2026): option 1 (separate schema, same database) is chosen and implemented as
  `appspaces_directory`. Evidence: the rolled-back transaction test described in the revision log. The "storage model"
  and "registry" items above are the decisions this creates.
- Causeway REST authentication (bearer-token support): closed by the running spike (phase 4B, step 1). A filter reads
  the bearer token ahead of Causeway, and a custom `AuthenticationRequest` authenticates it without a password. This
  covers Restful Objects only. GraphQL and the app's own endpoints are still tested under phase 4B, steps 6 and 8.
- Endpoint prefix `/api/v1/appspaces` (7 Dec 2026): confirmed. No `/api` mapping exists in `webapp/src`; the only
  custom route is `/custom/simpleObjects`. Live check on the running app: `/api/v1/appspaces` returns 404, so the
  prefix is free; `/restful/` returns 401 and `/custom/simpleObjects` returns 200. The exchange endpoint is not built yet.
- Rename verification on the running webapp: closed (6 Dec 2026). All checks in 4B step 1 matched on a fresh volume
  (`rename-verify_postgres-data`, created empty). The existing volume was not touched.
- Dynamic schema, EclipseLink discriminator spike (7 Dec 2026): closed as a spike. Causeway 3.6.0 uses EclipseLink 4.0.9,
  and `SchemaPerMultitenantPolicy` does not qualify table names, so option 2 is not viable. Evidence: 4.0.9 sources jar
  and class javadoc. Not run at runtime. The `search_path` design (option 1) remains open for build (see "Open items").
- Schema per appspace or database per appspace (7 Dec 2026): deferred by user decision on 6 Dec 2026. Not chosen until
  a customer requires one. Dynamic schema work stays off (see "Making the schema dynamic").
- Tenancy storage model, shared database and shared schema with RLS as the default: confirmed (6 Dec 2026). Basis:
  the recommendation in the tenancy section and the phase 2 to 7 build. Schema-per-appspace and database-per-appspace
  are deferred. The `storage_kind` column is added (see the decisions section).
- Role creation on a fresh database: closed. Compose init scripts (applied) were chosen over a guarded `CREATE ROLE`
  in a migration. Evidence (6 Dec 2026): volume `simplemultitenancy_postgres-data` was created at 00:09:55 UTC, and
  `appuser_migrator` and `appuser_runtime` exist. All seven migrations were recorded at 00:10:17 UTC, on the same
  volume. Both roles are non-superuser and have `BYPASSRLS` off. The "Skipping initialization" log line is from the
  08:15 restart, not the first start.

- Bridge trust boundary (8 Dec 2026): reviewed `BearerAuthenticator`, `BearerTokenAuthenticationStrategy`,
  `BearerTokenFilter` and `BearerAuthenticationRequest`. The request record is package-private and only the strategy
  constructs it. The filter attribute `auth.verifiedUser` is set server-side and cannot be set by a client. Roles are
  empty, so a bridged user gets no roles from the bridge. Accepted for the pilot. Condition (met 9 Dec 2026): `PilotTokenVerifier`
  (a static token table, `spike-token-secman-admin`) had to be replaced by real token verification before any deployment. It was
  replaced by `BearerTokenVerifier` (JWKS, RS256); see the 9 Dec 2026 entry, step 3.
- Causeway system schemas (8 Dec 2026, user decision): kept unchanged. No `appspace_id` and no RLS on
  `causewayExtSecman`, `causewayExtAuditTrail`, `causewayExtCommandLog`, `causewayExtExecutionLog`,
  `causewayExtExecutionOutbox` and `causewayExtSessionLog`. Intended exposure: internal admin UI, or very limited
  secured access only. Evidence: `V2026.12.02.10.05` (no `appspace_id`). Gap found in review: `03-grants.sql` steps 4 and 5
  give `appuser_runtime` SELECT, INSERT, UPDATE and DELETE on all tables in these schemas, so the client runtime role
  can reach them, including `ApplicationUser` (password column). Exception decided on 8 Dec 2026 (user): these runtime
  grants are kept. The exposure is accepted and documented, not restricted.
- Migration bypass rule (8 Dec 2026): the rule is in the header of `V2026.12.05.10.05`. The owner is subject to RLS once
  FORCE is set, so there is no role bypass. Backfills run before RLS is enabled, and later data migrations call
  `set_config('app.current_appspace', ..., true)` themselves.

Re-verification of still-open items (6 Dec 2026):

- Clean-volume condition: met for rename verification, which was re-run on the fresh volume `rename-verify_postgres-data`
  (see 4B step 1 result). The older `simpleapp-webapp_postgres-data` (4 Dec, before the compose init fix) was not
  initialized and is not used by the current compose project.
- Basic auth: the 5 Dec check returned 200 for Basic (before the change). On 7 Dec the strategy was changed to refuse Basic
  for Restful Objects, and the rebuilt app returns 401 for Basic and no auth. The client-deployment profile change is still open.
- Dynamic schema, EclipseLink discriminator spike (7 Dec 2026): closed as a spike. Causeway 3.6.0 uses EclipseLink
  4.0.9. Its `SchemaPerMultitenantPolicy` (enabled by `eclipselink.multitenant.strategy=external`) does not qualify table
  names; the schema must come from the datasource, and the policy excludes entities with a schema. Evidence: the
  4.0.9 sources jar (`SchemaPerMultitenantPolicy.getTableName`, `.getTable`, `EntityManagerSetupImpl.updateTenancy`)
  and the class javadoc. Not run at runtime. The `search_path` option (option 1) is the design to use.
- Wicket login after the Basic-auth change (7 Dec 2026): sign-in as `sven` succeeds (POST to `/wicket/signin` redirects to
  `/wicket/`, then to an authenticated object page). The sign-in form needs a `timezone` option index (for example 453
  for Europe/London). Wicket is not affected by the Basic-auth change.
- The `/api/v1/appspaces` prefix is not in the webapp source yet (no exchange endpoint). It was confirmed on 7 Dec (see "Resolved open items").
