# Multitenancy implementation recipe (Causeway, PostgreSQL RLS, appspaces)

> Naming note (18 Dec 2026): the directory schema `appspaces_control` is renamed to `appspaces_directory` (migration `V2026.12.19.10.00`, PostgreSQL only). The text uses the current name. References to the old name are historical (dated 6 to 17 Dec 2026): commits, migration file names, and the SQL Server profile, which is not renamed.

## Status of this document

This recipe is based on the `causeway-app-simplemultitenancy` webapp. It is a living document. It is updated as
Phase 4B and later phases of `docs/POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md` are implemented. Each step below states
its status as of the last update.

- Last updated: 12 Dec 2026, after commit `4806761` (`main`), with Phase 4C added.
- Source of truth for decisions and status: `docs/POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md`.
- Source of truth for the token and access model: `docs/SECURITY_TOKEN_INFRASTRUCTURE.md`.
- Source of truth for the commit trail: `git log` on `main`. Commit hashes below are cited from it.

**Pilot scope.** "Done for the pilot" means a step works within the pilot limits: one webapp with local Secman users,
a bearer-token API for clients, the Admin UI only under the `ADMIN_UI` profile, and psql scripts for admin writes.
Deferred beyond the pilot: external OIDC identities (`external_subject`), appspace roles, an approval workflow for
break-glass access (accepted as a standing risk on 16 Dec 2026, with a named owner still to be recorded; see section 4),
and automated RLS isolation tests. The definition is also in the plan
(Phase 4B). It does not mean production-ready.

Status terms: **Done** (built and verified), **Done for tested paths** (built, verified on some paths only),
**Partial** (part built; gap listed), **Not built**, **Deferred** (decided by the user, not started).

## 1. Scope

The recipe covers how to add appspace (tenant) isolation to a Causeway application that has several modules:

- a shared schema per application, with an `appspace_id` column on each application table;
- PostgreSQL row-level security (RLS) as the enforcement layer;
- a registry of appspaces in its own schema;
- separate database roles for schema migration (owner) and for runtime (DML only, RLS applies);
- an identity and token boundary that decides which appspace a request is bound to;
- a Causeway-side bridge so that Causeway sees the same user and appspace as the token.

It does not cover per-appspace schemas or per-appspace databases. Those are recorded as options (section 9).

Not in scope for this recipe: SQL Server TRUNCATE triggers and role split (deferred), the Jib push to `docker.io`
(deferred), and dynamic datasource selection (deferred).

## 2. Architecture decisions

| Decision | Recorded in | Status |
|---|---|---|
| Shared schema with `appspace_id` and RLS is the default storage model | Plan, "Tenancy storage model" (analysis `9e0a498`) | Done (Phase 3, `2a27781`) |
| Per-appspace schema and per-appspace database are options, not built | Plan, "Tenancy storage model" | Not built |
| Registry of appspaces is in `appspaces_directory`, not in the application schema | `49e7a55` (6 Dec 2026) | Done |
| Runtime resolves an appspace only through `appspaces_directory.func_resolve_appspace(slug)` and checks access only through `appspaces_directory.func_check_access(username, appspace_id)` | Plan, Phase 2, Phase 4C and Phase 7 | Done |
| Appspace is taken from a scoped access token (path option kept for multi-appspace views, header option rejected) | Plan, Phase 4 (decision record, no code) | Decided; token issuance (exchange endpoint) not built |
| Causeway authority is not changed. Membership is checked by the bridge; Secman permissions still apply globally | Plan, Phase 4B | Pilot done (step 5 `AppspaceAuthorizor`; appspace roles deferred for the pilot) |
| Admin UI (Wicket) is disabled for client deployments and enabled only with the `ADMIN_UI` Spring profile | `34420b4`, `0ea20fe`, `33ba497` | Done |
| Basic auth is disabled for Restful Objects | `f234c1e` (7 Dec 2026) | Done (401 on the running app, 12 Dec) |
| Local Secman identity for the pilot; no cross-appspace operator view by default | Plan, Phase 4B decisions (8 Dec) | Done as decided |

## 3. Phase recipe

Each phase lists the files, the verification, and the commit where it was done. Phase numbers follow the plan.

### Phase 1: roles and database

- Files: `webapp/db/postgres/01-roles.sql`, `02-database.sql`, `03-grants.sql`, `04-verify.sql`, `setup.sh`, `README.md`.
- Create two roles: an owner or migrator role (`appuser_migrator`, runs Flyway DDL) and a runtime role
  (`appuser_runtime`, DML only, `NOBYPASSRLS`, no DDL).
- Keep the application off the superuser account. Superusers bypass RLS, so a superuser connection means RLS is not
  enforced.
- Commits: `49de882` (role and grant scripts), `5938733` (compose init for roles).
- Verification: `setup.sh verify` (`04-verify.sql`); runtime DDL is denied.
- Pitfall found (Dec 2026): the `postgres` image ignores `/docker-entrypoint-initdb.d/*` unless the scripts are
  mounted there. `01-roles.sql` was not run, so Flyway failed with `role "appuser_runtime" does not exist`. Fixed by
  mounting `./db/postgres` and `setup.sh` in `docker-compose.yml`. Init scripts run only on an empty data directory,
  so the volume must be reset or `setup.sh init` run once. See plan, Phase 6 item 4.

### Phase 2: appspace registry

- Files: Flyway `V2026.12.05.10.00__create_table_appspace_registry.sql`,
  `V2026.12.06.10.00__add_storage_kind_appspace_registry.sql`,
  `V2026.12.06.10.05__move_appspace_registry_to_appspaces_control.sql`; `indeftly/indeftly-appspace/indeftly-appspace-core/db/postgres/appspace-provision.sql`.
- Registry columns: `appspace_id` (UUID), display name, URL-safe unique `slug` (a `CHECK` rejects uppercase, spaces and
  a leading hyphen), status (`ACTIVE`, `SUSPENDED`, `ARCHIVED`), and `storage_kind`.
- The registry lives in `appspaces_directory`. The runtime role may only `EXECUTE` `func_check_access` and `func_resolve_appspace`.
- Reserved slugs are rejected by the application, not the database.
- Commits: `c848d0b` (registry migration and provisioning), `49e7a55` (move to `appspaces_control`).
- Verification (plan Phase 7): duplicate slug and id rejected; `func_resolve_appspace` returns one row for a known
  slug and none for an unknown one; runtime cannot read or write the registry table directly.

### Phase 3: schema and RLS on application tables

- Files: Flyway `V2026.12.05.10.05__add_appspace_rls_simple_SimpleObject.sql`,
  `V2026.12.09.10.05__add_break_glass_migrator_policy_simple_SimpleObject.sql`.
- The migration adds `appspace_id` (backfilled to the default appspace
  `00000000-0000-0000-0000-000000000001`), a foreign key to the registry, a composite primary key
  `(appspace_id, id)`, and an RLS policy `appspace_isolation_policy` that uses `app.current_appspace`.
- Use `USING` and `WITH CHECK` on the policy, so writes with another appspace's id fail.
- Use a composite key. The same natural id may exist in two appspaces.
- Commit: `2a27781`. Interim column mapping before this was `3369cea` and `8a4436a`.
- Verification: rows of A are not visible with B set; unset setting returns no rows; cross-appspace write fails.
- Pitfall: the PostgreSQL JDBC URL needs `stringtype=unspecified` so that EclipseLink binds the UUID to `uuid`, not
  `varchar`. Without it, inserts fail (`8a4436a` and plan revision log).
- Pitfall: table names are case-sensitive once quoted. Unquoted names fold to lower case, for example
  `simple.simpleobject`, not `simple.SimpleObject`.

### Phase 4: appspace source (decision record)

- Decision: the appspace is taken from a scoped access token issued per appspace. Path (`/api/v1/appspaces/...`) is
  kept for multi-appspace views. A request header is rejected.
- Endpoint prefix checked: the webapp mounts Causeway at `/restful`, `/wicket`, `/graphql`, `/graphiql` and
  `/swagger-ui`. No `/api` collision (`553d717`).
- Status: decision recorded (`e2219f5` links it). The exchange endpoint that issues tokens is not built.

### Phase 4B: Causeway integration

Causeway 3.6 exposes `Authenticator` and `Authorizor` SPIs. The webapp uses the Secman user store and excludes
`causeway-security-spring`. The Restful Objects viewer has no bearer strategy in the stock build, so a custom
strategy is registered.

Files, after the module split (15 Dec 2026, Phases 1 to 4 of the extraction plan):

- `indeftly-appspace-core` (`indeftly.appspace`, sub-packages `auth`, `filter`, `access`, `admin`, `job`, `context`):
  framework-neutral bearer verification, servlet filters, the access gate and store, and `AppspaceRequestContext`.
  The store's unlocked-user check is the `UnlockedUserCheck` port; core supplies no implementation.
- `indeftly-appspace-causeway-core` (`indeftly.appspace.causeway`, sub-packages `auth`, `access`, `admin`, `context`, `job`):
  the Causeway bindings (`CausewayBearerTokenAuthenticationStrategy`, `CausewayBearerAuthenticator`,
  `CausewayAppspaceAuthorizor`, `CausewayGraphQlUserMementoProvider`, and the admin appspace selection). It has no Secman
  dependency. The bearer identity lookup is the `BearerUserResolver` port.
- `indeftly-appspace-causeway-secman-core` (`indeftly.appspace.causeway.secman`): the Secman adapters.
  `CausewaySecmanBearerUserResolver` implements the `BearerUserResolver` port and `CausewaySecmanUnlockedUserCheck`
  implements `UnlockedUserCheck` (the Secman `applicationuser` lookup, `UNLOCKED` only). Also the Secman SQL and its templates.
  There is no explicit Secman configuration: Secman's auto-configuration registers the password authenticator.
- `indeftly-appspace-eclipselink-core` (`indeftly.appspace.eclipselink`): `AppspaceSessionListener`, selected by
  `eclipselink.session-event-listener`.
- `webapp`: `custom/auth/GraphQlVerifiedUserInterceptor.java` (needs spring-graphql), `custom/restapi/CustomController.java`,
  and migration `V2026.12.11.10.00__create_membership_and_access_audit.sql`.

The old `domainapp.webapp.custom.{auth,appspace}` classes are deleted from the webapp. The live checks on the
14 Dec scripts were re-run on the new layout on 15 Dec 2026 (see `indeftly-appspace/indeftly-appspace-core/docs/APPSPACE_CORE_EXTRACTION_PLAN.md`, Phase 5), and again after the
store split (`1fce79c`) with the same results. Dated entries below
keep the class names used on their date. For example, `BearerAuthenticator` is now `CausewayBearerAuthenticator`.

Commit trail:

- `de9fa24` spike as-is, `8d66815` renamed to the `auth` package (pilot stub kept), `019ada6` and `2660816` plan
  notes (5 Dec 2026).
- `91d5047` replaces the pilot token with JWKS bearer verification and splits the runtime and migrator datasources.
- `b5c93b0` break-glass audit table and gated migrator policy (9 Dec 2026).
- `34420b4` appspace membership, access audit, token wiring and live verification notes (11 Dec 2026).
- `16a5002`, `33ba497`, `0ea20fe`, `3df6ffd` plan updates for the live run, the `/wicket/` explanation, the runtime
  `ADMIN_UI` action and the step status table (11 Dec 2026).
- `e2219f5` security and token infrastructure document (11 Dec 2026).

Status per step (from the plan, 12 Dec 2026 table; reproduced here as of 11 Dec 2026):

| Step | Status | Gap |
|---|---|---|
| 1 Spike | Done | None for the tested paths |
| 2 Identity mapping | Done for the pilot | Exact, case-sensitive match of the token `sub` to the unique Secman `username`; locked and unknown users refused. `BearerAuthenticator_Test`. No `external_subject` (deferred until an external IdP) |
| 3 Token filter | Done for the pilot | RS256/JWKS, `iss`, `aud`, `exp`, `sub`, `appspace_id` verified. Deny by default: unlisted paths return 404 and are audited. No membership version claim (decision 9: per-request lookup). `BearerTokenFilter_Test` |
| 4 Causeway bridge | Done for the pilot | The filter binds the verified appspace with the identity and clears it in `finally`. Causeway's interaction filter owns the interaction. `BearerAuthenticator` is package-private (`bridgeIsNotVisibleOutsideThePackage`). No async code; `SampleJob` is outside the bridge. Live re-run 15 Dec 2026 (split build): bearer and cookie 16/16 |
| 5 Appspace-aware Authorizor | Done for the pilot | `AppspaceAuthorizor`, selected by the `AuthorizorChooser` in `AppspaceAuthorizorConfig`: Secman's answer AND membership in the bound appspace. Unbound work (Quartz job, Admin UI) is decided by Secman alone. Appspace roles deferred for the pilot (trigger: a client needs a UI or action split by role). Sudo role and perspective members bypass it (Causeway behaviour, kept); provisioning control `indeftly/indeftly-appspace/indeftly-appspace-causeway-secman-core/db/postgres/check-sudo-perspective.sql` (16 Dec 2026, 0 rows on dev). `AppspaceAuthorizor_Test` |
| 6 Close other paths | Done for the pilot (14 Dec 2026) | Basic is 401 (also with the correct password). Wicket is 404 without `ADMIN_UI`. A session cookie alone gets 401 on `/restful`, `/graphql` and `/custom`. Admin UI cookies are `SameSite=Strict` and `HttpOnly`; `Secure` is set by `DOMAINAPP_COOKIE_SECURE=true` (required for HTTPS). A valid bearer with a cookie uses the bearer identity and ignores the cookie: 16/16 on `/custom`, `/graphql` and `/restful` on both apps. Session fixation is refused (ID regenerated at login). Idle expiry checked at 60 s on a test app, and at the default 15 minutes on 15 Dec 2026 (960 s idle, redirect to sign-in). `server.servlet.session.timeout=15m` is set in code (design B4). Evidence: `indeftly-appspace/indeftly-appspace-core/docs/test-evidence/2026-12-14-session-and-client-api/`. |
| 7 Connection and RLS | Done for tested paths | A-then-B on `/custom`, `/graphql` (11 Dec) and `/restful` `listAll` (12 Dec) |
| 8 Tests | Done for the pilot (14 Dec 2026) | Automated (webapp suite 109 pass): cookie-only 401; Basic with a session cookie 401; the bridge returns no identity for refused requests; a membership removed mid-session is refused on the next request; one audit row per outcome on client paths (`BearerTokenFilter_Test`, 5 new tests). Live (14 Dec): bearer plus cookie 16/16 per app; cookie reuse across appspaces 11/11 per app; fixation; idle expiry at 60 s. Gap: cross-appspace isolation through the full stack with Postgres RLS is checked live only. Scripts and output: `indeftly-appspace/indeftly-appspace-core/docs/test-evidence/2026-12-14-session-and-client-api/`. |

Live checks run on 11 Dec 2026 (recorded in the plan, step 8): the membership matrix for REST and GraphQL, A-then-B
isolation, revoke and re-grant, and the access audit rows (GRANTED and REFUSED). Refusal after revocation applies on
the next request.

Pitfall (found 11 Dec 2026): Causeway hides actions when the Secman user has no roles, even if the appspace
membership is valid. GraphQL then fails with `DataFetchingException`, and the app log shows
`hides[... listAll()] -> Not authorized to view`. Row-level security and Causeway authorization are two separate
layers. Both must be configured. The membership grant and the Secman role grant are both needed (`16a5002`).

Pitfall (12 Dec 2026): `/wicket/` returns 404 by default. This is intended. `AdminUiGateFilter` hides `/wicket/**`
unless the `ADMIN_UI` profile is active. To enable it at runtime, set `SPRING_PROFILES_ACTIVE=POSTGRESQL,ADMIN_UI` on
the `app` service and recreate it. Do not change the Maven activation value in `webapp/pom.xml` (line 280,
`POSTGRESQL`): it selects the `jdbc-postgresql` profile (driver and Flyway PostgreSQL module), and changing it would
drop the driver from a plain `-Dspring.profiles.active=POSTGRESQL` build (`0ea20fe`).

### Phase 4C: plans, expiry and grace (implemented 12 Dec 2026, not yet verified on the running stack)

- Migration `V2026.12.12.10.00`: `appspace_plan` (limits NULL until set), and `plan_code`, `valid_until`, `grace_days`
  on the registry. `func_check_access` and `func_resolve_appspace` are recreated to return them.
- `AppspaceAccessGate`: after `valid_until`, reads are granted for `grace_days` and writes are refused ("write refused
  in grace period"). Past the grace period, requests are refused ("expired"). `PENDING` is refused ("not yet
  provisioned"). The method is passed from `BearerTokenFilter`. Unit tests: `AppspaceAccessGate_Test` (17 pass).
- Provisioning: `indeftly/indeftly-appspace/indeftly-appspace-core/db/postgres/appspace-generate.sh` writes SQL, instructions and a manifest for one appspace to
  a git-ignored folder. Verified on a fresh database built from all 14 migrations (generated registry, membership,
  verify, activation, and expiry with grace).
- Plan user limits are enforced by default (`enforce_limits=on` in `membership-grant.sql`). The record limit is enforced
  by a trigger on `simple.simpleobject`: the function is in `indeftly-appspace-core` (`V2026.12.17.10.00`), and the
  triggers are in this app (`V2026.12.17.10.05`).

### Phase 5: EclipseLink hook and caching

Status: partial. Recorded in the plan.

- Dynamic schema spike (7 Dec 2026): EclipseLink 4.0.9 `SchemaPerMultitenantPolicy` does not qualify table names and
  conflicts with `@Table(schema)`. The `search_path` option is kept.
- `search_path` is built per connection with a configurable default (9 Dec 2026, `91d5047`).
- Appspace context is set per connection (`91d5047`).
- Not built: the `@Multitenant` entity mapping and the EclipseLink shared-cache isolation test. The cache test is
  deferred (decided 11 Dec 2026). Until it is run, `em.find` may return another appspace's object from the shared
  cache.

### Phase 6: Docker deployment

Status: done for the compose stack (9 Dec 2026, plan step 6, `572818c`). Verified on a clean volume (6 Dec 2026,
`ca75ac8`).

- `docker-compose.yml`: mounts `./db/postgres` at `/db-scripts` and `setup.sh` into `/docker-entrypoint-initdb.d`.
- `.env.example` lists the migrator and runtime passwords. `.env` is git-ignored. Secrets must not be copied into docs.
- The app connects as the runtime role; Flyway connects as the migrator role.
- For an existing volume: `docker compose exec postgres /db-scripts/setup.sh init` once, then `setup.sh grants` after
  each migrating deployment.
- Provisioning of an appspace is run by hand with the migrator role (`appspace-provision.sql`). It is not automatic.
- The Dockerfile and Jib base image are aligned to Java 17 (`e6c26b7`, `c142f8e`). The Jib push is deferred.

### Phase 7: verification

Status: partial. The plan records the checks; the live checks are listed in section 5.

## 4. Database provisioning

- Roles: `appuser_migrator` (owner, DDL through Flyway) and `appuser_runtime` (DML, `NOBYPASSRLS`).
- Order: `01-roles.sql`, `02-database.sql`, `03-grants.sql`, then Flyway migrations, then `04-verify.sql`.
- Break-glass: `webapp/db/postgres/BREAK_GLASS_RUNBOOK.md` and `break-glass-fix.sql` (`6beb7d9`, `b5c93b0`). The
  break-glass audit table is `V2026.12.09.10.00__create_table_break_glass_audit.sql`. Use only under the runbook; it is
  not a normal runtime path.
- Break-glass approval (decided 16 Dec 2026, option B): no approval step in the pilot. The single-DBA route is accepted as
  a standing risk. Conditions: a named owner (NOT YET NAMED; required before pilot sign-off), a monthly owner review of
  `appspaces_directory.break_glass_audit` (proposed cadence, query in the runbook, "Ownership and owner review"), and the
  reopen trigger (a second client goes live, or an auditor requires segregation of duties). The reserved approver role
  name for that case is `approle_approver`; it is not created. Plan: "Break-glass (open item 7)".- Membership and access audit: `V2026.12.11.10.00__create_membership_and_access_audit.sql`, and
  `indeftly/indeftly-appspace/indeftly-appspace-causeway-secman-core/db/postgres/membership-grant.sql`. Table `appspaces_directory.access_audit` records GRANTED and REFUSED rows.
- Sequence access for the runtime role: `V2026.12.09.10.10__grant_public_sequence_runtime.sql`.

## 5. Verification checklist

Use this list for each new Causeway multi-module app. Mark each item when run, with the date and commit.

1. Fresh volume: init scripts run; `setup.sh verify` matches the policy; Flyway succeeds as the migrator.
2. Runtime DDL denied; runtime cannot read or write the registry table directly; `func_resolve_appspace` works.
3. RLS: with A set, only A rows; with nothing set, no rows; cross-appspace insert and update fail.
4. Two appspaces with the same natural key are allowed.
5. Pool reuse: A then B on one connection; the second sees only B (`/custom`, `/graphql`, `/restful` all run, 11 and 12
   Dec 2026).
6. Token: wrong issuer, audience, expired, missing `appspace_id`, unknown subject each refused (see
   `docs/SECURITY_TOKEN_INFRASTRUCTURE.md`). An unlisted path (for example `/home`) returns 404 and is audited.
7. Membership: granted user passes; revoked user refused on the next request; audit row written each time.
8. Causeway authorization: membership alone is not enough; Secman roles are required for actions.
9. Basic auth refused (401). Wicket 404 without `ADMIN_UI`; 302 with it.
10. Cookie reuse across appspaces: run 14 Dec 2026 on the default and 60-second apps, 11/11 each. One session cookie
    replayed with default, second-appspace and non-member tokens sees only the bearer's appspace, and a cookie without a
    bearer gets 401 (`indeftly-appspace/indeftly-appspace-core/docs/test-evidence/2026-12-14-session-and-client-api/`). Not yet run: EclipseLink shared-cache
    isolation (deferred).

## 6. Multi-module adaptation

To apply this recipe to another Causeway multi-module application:

1. Put the registry and the roles in the database provisioning scripts, not in an application module.
2. Add `appspace_id` and the composite key to every application table in the shared schema. Keep Causeway system tables
   out of RLS.
3. Put the bridge (`BearerTokenFilter`, `AppspaceAccessGate`, `AppspaceRequestContext`) in the web module that owns
   the servlet container, not in a domain module. Domain modules see only the appspace context.
4. Configure the Secman user store and roles per deployment. Membership in one module does not grant Secman roles.
5. Keep the Maven profile activation values unchanged. Enable the Admin UI at runtime.
6. Run section 5 against each module's tables. Record results in that application's plan.

## 7. Pitfalls (consolidated)

- Superuser connection bypasses RLS. Never run the app or Flyway as the superuser in a deployed stack.
- Init scripts run only on an empty volume.
- Roles must exist before Flyway runs.
- Case: quoted identifiers keep their case; unquoted ones fold to lower case.
- `stringtype=unspecified` is needed for UUID binds through EclipseLink.
- Causeway hides actions for users without roles, even with valid membership.
- The shared EclipseLink cache can cross appspaces until the isolation test is run.
- A `ThreadLocal` appspace binding must be cleared in a `finally`. The filter does this (step 4, 12 Dec 2026).
- `/wicket/` 404 is the expected default, not a bug.

## 8. Known gaps

- Phase 4B steps 6 and 8 are partial (see the 4B table). Steps 2 to 5 are done for the pilot; `external_subject`
  is deferred and the membership version claim is not used (decision 9).
- Appspace roles (identity section, step 7) are not built, so step 5 checks membership only. When no appspace is
  bound (Quartz `SampleJob`, Admin UI), Secman alone decides; refusing unbound work would stop the job. The sudo role
  and perspective members bypass the authorizor (Causeway behaviour). Client users must not hold the sudo role or a
  perspective role; `indeftly/indeftly-appspace/indeftly-appspace-causeway-secman-core/db/postgres/check-sudo-perspective.sql` is the provisioning check (run by hand).
- Token issuance (exchange endpoint) is not built; the pilot token stub was replaced by JWKS verification (`91d5047`).
- `webapp/.env.example` does not list the `INDEFTLY_APPSPACE_AUTH_*` variables (not changed; documented in
  `docs/SECURITY_TOKEN_INFRASTRUCTURE.md`).
- Nimbus defaults (JWKS cache, refetch limit, clock skew) are not measured.
- Cookie access: a session cookie alone is refused on the API paths (14 Dec 2026). Admin UI cookie attributes are set (`SameSite=Strict`, `HttpOnly`, and `Secure` when `DOMAINAPP_COOKIE_SECURE=true`), verified live on 14 Dec 2026. A valid bearer with a cookie uses the bearer identity and ignores the cookie (16/16 on `/restful`, `/graphql` and `/custom`, both apps, live on 14 Dec 2026).
- Phase 4C expiry and grace checks apply to bearer-protected paths and, since 16 Dec 2026, to Admin UI appspace selection (`AdminAppspaceSelection`, unit tests pass; live check not yet run). Plan record limits are not enforced.

## 9. Deferred and options (not started)

- Per-appspace schema (`search_path` is kept; schema per appspace not built).
- Per-appspace database.
- Dynamic datasource selection.
- EclipseLink shared-cache isolation test (deferred 11 Dec 2026).
- SQL Server TRUNCATE trigger and role split (deferred 9 Dec 2026).
- Jib push to `docker.io` (deferred 9 Dec 2026).

## 10. Update log

- 11 Dec 2026: initial version, based on commits `6abe7b8` to `e2219f5`. Phase 4B status as recorded on 12 Dec 2026
  in the plan, with the statuses above reproduced as of 11 Dec 2026.
- 12 Dec 2026: Phase 4C (plans, expiry, grace, provisioning generator) recorded. Migration `V2026.12.12.10.00`.
- 12 Dec 2026: Phase 4B step 2 (identity mapping) done for the pilot. `BearerAuthenticator` opens the interaction for the
  stored Secman username. Test: `BearerAuthenticator_Test`. Decision: `username` is the stable column; `external_subject`
  is deferred until an external IdP is adopted.
- 12 Dec 2026: Phase 4B step 3 (token filter) done for the pilot. Deny by default: `BearerTokenFilter` refuses unlisted
  paths with 404 and audits them. Swagger UI is no longer public. Membership version not used (decision 9). Test:
  `BearerTokenFilter_Test`.
- 12 Dec 2026: Unattended work and the Admin UI (plan, "Appspace for unattended work"): J1 (one trigger per appspace)
  and A2 (selection after sign-in) confirmed. The job runs as the Secman role `approlesm_jobrunner` with a membership
  in each appspace it runs in. Accepted issue: one identity spans all appspaces. Built in order: J1, then A2.
- 12 Dec 2026: J1 built for the pilot. `AppspaceJobRunner` refuses a run without membership in an ACTIVE appspace and
  audits each run. `SampleJob` runs per appspace from `causeway.jobs.appspace-ids` (empty by default: no job runs).
  Tests: 94 pass.
- 12 Dec 2026: `appusersm_jobrunner` provisioned by migration `V2026.12.12.11.05` (the one exception to manual
  provisioning): Secman user (UNLOCKED, no password), role, `APPSPACE_MEMBER` in `appspace000` only (the default appspace; slug `default` when the migration ran). Migration
  `V2026.12.12.11.10` grants the role `MEMBER VIEWING ALLOW` on `SimpleObjects#listAll`, the only permission `SampleJob`
  needs. Other appspaces need a manual membership row. Verified on a copy of the dev schema; the second run changes
  nothing. `mvn -o test` passes.
  PostgreSQL only: SQL Server has no membership tables.
- 12 Dec 2026: A2 (Admin UI appspace selection after sign-in) built for the pilot. `AdminAppspaceSelectPage` at
  `/wicket/admin/appspace` lists the operator's memberships through `appspaces_directory.func_list_memberships` (SECURITY
  DEFINER, runtime role EXECUTE only). The server re-checks each choice. `AdminAppspaceFilter` re-checks the stored
  selection on every request. The session selection is the third source of `AppspaceRequestContext.verifiedAppspace()`.
  Tests: webapp suite 101 pass; `Smoke_IntegTest` and `ValidateDomainModel_IntegTest` boot. Migration verified in a
  rolled-back transaction on scratch Postgres. Committed as `feaae09`; run live over HTTP on 13 Dec 2026 (no browser).
- 12 Dec 2026: Phase 4B step 4 (Causeway bridge) done for the pilot. The filter binds the verified appspace when it
  publishes the identity and clears it in a `finally` around the chain. Causeway's interaction filter owns the
  interaction lifetime. `BearerAuthenticator` is package-private. Test: `BearerTokenFilter_Test` (15), and the
  `bridgeIsNotVisibleOutsideThePackage` check in `BearerAuthenticator_Test` (7).
- 12 Dec 2026: Phase 4B step 5 (appspace-aware Authorizor) done for the pilot. `AppspaceAuthorizor` returns Secman's
  answer AND a membership check on the bound appspace. `AppspaceAuthorizorConfig` selects it with an
  `AuthorizorChooser`. Design change from the first draft: unbound work is decided by Secman alone, because refusing
  it would stop `SampleJob` and the Admin UI. Appspace roles are not built. Test: `AppspaceAuthorizor_Test` (11).
  Webapp suite 80 pass; `ValidateDomainModel_IntegTest` and `Smoke_IntegTest` boot with the new beans. Not run live.