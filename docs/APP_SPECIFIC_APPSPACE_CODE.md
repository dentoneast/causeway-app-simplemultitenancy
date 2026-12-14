# App-specific appspace code

Status: documentation of current code, 14 Dec 2026. Nothing here changes behaviour.

This document covers the appspace-related code that is specific to this application (`webapp`), and the SQL and
test scripts that go with it. It is the companion to `APPSPACE_CORE_EXTRACTION_PLAN.md`. The extraction plan decides
which classes move into `indeftly-appspace-core`, `indeftly-appspace-causeway-core` and
`indeftly-appspace-eclipselink-core`. This document explains the code that is not covered there, and the artifacts
the other modules depend on.

The explained code samples are in `resources/app-specific/`. Each file there is a verbatim copy of the file at the
source path shown, taken at the commit that adds this document. The source file is the one to change. Re-copy the
sample when the source changes.

## 1. Index

"Planned home" is the location in the extraction plan (section 2), or a proposal where the plan does not yet assign
the class. Items marked "not assigned" are open decisions. See section 3.

| Item | Source | Sample | Planned home |
|---|---|---|---|
| Unattended job runner | `custom/auth/AppspaceJobRunner.java` | `java/AppspaceJobRunner.java.txt` | Not assigned (proposed: core) |
| Job interaction port | `custom/auth/JobInteraction.java` | `java/JobInteraction.java.txt` | Not assigned (proposed: core, with the runner) |
| Causeway job interaction | `quartz/CausewayJobInteraction.java` | `java/CausewayJobInteraction.java.txt` | App (Causeway-bound) |
| Sample job | `quartz/job/SampleJob.java` | `java/SampleJob.java.txt` | App |
| Job scheduler | `quartz/QuartzModule.java` | `java/QuartzModule.java.txt` | App |
| Admin UI selection (model) | `custom/auth/AdminAppspaceSelection.java` | `java/AdminAppspaceSelection.java.txt` | Not assigned (proposed: core) |
| Admin UI selection filter | `custom/auth/AdminAppspaceFilter.java` | `java/AdminAppspaceFilter.java.txt` | Not assigned (proposed: core) |
| Admin UI selection page | `custom/auth/AdminAppspaceSelectPage.java` | `java/AdminAppspaceSelectPage.java.txt` | `CausewayAdminAppspaceSelectPage` (causeway-core) |
| Admin UI selection wiring | `custom/auth/AdminAppspaceSelectionInitializer.java` | `java/AdminAppspaceSelectionInitializer.java.txt` | `CausewayAdminAppspaceSelectionInitializer` (causeway-core) |
| GraphQL verified-user copy | `custom/auth/GraphQlVerifiedUserInterceptor.java` | `java/GraphQlVerifiedUserInterceptor.java.txt` | Not assigned (proposed: causeway-core, it needs spring-graphql) |
| Sample REST endpoint | `custom/restapi/CustomController.java` | `java/CustomController.java.txt` | App |
| Module marker | `custom/CustomModule.java` | `java/CustomModule.java.txt` | App |
| EclipseLink connection context | `custom/appspace/AppspaceSessionListener.java` | `java/AppspaceSessionListener.java.txt` | `indeftly-appspace-eclipselink-core` |
| Job role provisioning | `db/migration/POSTGRESQL/V2026.12.12.11.05__…sql` | `sql/V2026.12.12.11.05__…sql` | App (Flyway, this database) |
| Job role grant | `db/migration/POSTGRESQL/V2026.12.12.11.10__…sql` | `sql/V2026.12.12.11.10__…sql` | App (Flyway, this database) |
| Appspace provisioning | `db/postgres/appspace-provision.sql` | `sql/appspace-provision.sql` | App (DB operations) |
| Plan change | `db/postgres/appspace-plan-change.sql` | `sql/appspace-plan-change.sql` | App (DB operations) |
| Membership grant | `db/postgres/membership-grant.sql` | `sql/membership-grant.sql` | App (DB operations) |
| Break-glass fix | `db/postgres/break-glass-fix.sql` | `sql/break-glass-fix.sql` | App (DB operations) |
| Setup runner | `db/postgres/setup.sh` | `scripts/setup.sh` | App (DB operations) |
| Per-appspace generator | `db/postgres/appspace-generate.sh` | `scripts/appspace-generate.sh` | App (DB operations) |
| Test: job runner | `test/.../AppspaceJobRunner_Test.java` | `java/AppspaceJobRunner_Test.java.txt` | Moves with the class |
| Test: session listener | `test/.../AppspaceSessionListener_Test.java` | `java/AppspaceSessionListener_Test.java.txt` | Moves with the class |
| Live test fixtures | `docs/test-evidence/2026-12-14-session-and-client-api/` | `scripts/mk.py`, `scripts/start-app.sh` | App (test only) |
| Live test scripts | same folder | `scripts/bearer-cookie-test.sh`, `admin-cookie-test.sh`, `cookie-reuse-test.sh`, `fixation-test.sh`, `idle-test.sh` | App (test only) |

Not copied, but related (see the source paths): `db/postgres/README.md`, `db/postgres/BREAK_GLASS_RUNBOOK.md`,
`db/postgres/01-roles.sql` to `04-verify.sql` (roles, database, grants, verify), `db/postgres/templates/`,
`db/postgres/generated/` (generated output, git-ignored), `config/application-POSTGRESQL.properties`, the
`SampleJob_Test`, `QuartzModule_Test` and `AppspaceJobRunner_Test` tests in `webapp/src/test`.

## 2. Unattended jobs (plan 4B, J1)

### 2.1 `AppspaceJobRunner` (`java/AppspaceJobRunner.java.txt`)

Runs one piece of work in one appspace, as the job identity `appspace_jobrunner` (`JOB_USER`). It has no framework
imports other than Spring `@Component`, and it depends on `AppspaceAccessStore`, `AppspaceRequestContext`, and the
`JobInteraction` port.

Checks, in order. Any failure is audited as REFUSED with the reason, throws `IllegalStateException`, and does not run
the work:

1. The job user is unlocked (`isUnlockedUser`).
2. The appspace exists (`lookup`).
3. The job user has a membership in it.
4. The appspace is `ACTIVE`.

Success writes a GRANTED row, binds the appspace with `AppspaceRequestContext.bind`, and runs the work through
`JobInteraction.callAs`. The binding is cleared in a `finally`. A refused run never falls back to another appspace.

Sample: the work passed in is the only thing that changes between jobs. Each job name is recorded in the audit path as
`job:<name>`.

### 2.2 `JobInteraction` and `CausewayJobInteraction`

`JobInteraction` is the port. `CausewayJobInteraction` (`quartz/`, `java/CausewayJobInteraction.java.txt`)
implements it over Causeway's `InteractionService` with `InteractionContext.ofUserWithSystemDefaults`, and runs the
work in a transaction. This is the only Causeway-bound part of the job path. It is why the runner is testable
without Causeway, using the `DirectInteraction` test double.

### 2.3 `SampleJob` (`quartz/job/SampleJob.java.txt`)

A Quartz `Job` that lists `SimpleObjects` in one appspace. Its appspace comes from the job data key `appspaceId`. A
missing or invalid appspace throws `JobExecutionException`, so the job never runs without one. There is no default
appspace for jobs. The job logs the count and does not write.

### 2.4 `QuartzModule` (`quartz/QuartzModule.java.txt`)

Reads `causeway.jobs.appspace-ids`, a comma-separated list of UUIDs, and schedules one `SampleJob` per appspace on
`ApplicationReadyEvent`:

| Setting | Value |
|---|---|
| Property | `causeway.jobs.appspace-ids` (default empty: nothing is scheduled) |
| Job identity | `sample-<appspace UUID>` |
| First run | 20 s after start (`START_DELAY_SECS`) |
| Repeat | every 60 s (`REPEAT_INTERVAL_SECS`) |
| Invalid UUID | application fails at startup |

### 2.5 Job identity: database and Secman

Both migrations are Flyway files in `src/main/resources/db/migration/POSTGRESQL/`. They are the one exception to the
manual provisioning rule (decided 12 Dec 2026).

- `V2026.12.12.11.05__add_appspace_jobrunner_secman_user.sql` (sample: `sql/`). Creates the Secman user
  `appspace_jobrunner` (UNLOCKED, no password, so it cannot sign in interactively), the role `appspace_jobrunner`,
  and an `APPSPACE_MEMBER` membership in the `default` appspace only. It is idempotent.
- `V2026.12.12.11.10__grant_appspace_jobrunner_list_simple_objects.sql` (sample: `sql/`). Grants one permission:
  `MEMBER VIEWING ALLOW` on `SimpleObjects#listAll`. Any further permission must be a new migration, one row at a time.

Other appspaces need a membership row. Add it with `membership-grant.sql` (section 4) and not with a migration.

## 3. Admin UI appspace selection (plan 4B, A2)

The operator chooses an appspace after sign-in. The selection is stored in the Wicket session. It is checked again on
every request.

### 3.1 `AdminAppspaceSelection` (`java/AdminAppspaceSelection.java.txt`)

The model. `select` checks the user is unlocked, the appspace exists, the user is a member, and the appspace is
`ACTIVE`. It writes GRANTED or REFUSED to the audit trail under `admin:select`. `stillAllowed` re-runs the same checks
on a stored selection and writes REFUSED with "selection ended: ..." when it fails. This class imports only core
types. It is a candidate for the core library (not assigned in the extraction plan).

### 3.2 `AdminAppspaceFilter` (`java/AdminAppspaceFilter.java.txt`)

A servlet filter at `@Order(HIGHEST_PRECEDENCE + 10)`. It calls `stillAllowed` on every request that has a selection.
A selection that fails is removed from the session, so the session is unbound from that request on. This is how a
revoked membership ends the Admin UI selection at the next request. Like 3.1, it is a candidate for core.

### 3.3 `AdminAppspaceSelectPage` and `AdminAppspaceSelectionInitializer`

`AdminAppspaceSelectionInitializer` (`java/AdminAppspaceSelectionInitializer.java.txt`) stores the store and user
service in Wicket application metadata and mounts the page at `/wicket/admin/appspace`. `AdminAppspaceSelectPage`
(`java/AdminAppspaceSelectPage.java.txt`) shows a drop-down of the user's memberships. Each choice is checked again
by `AdminAppspaceSelection.select` on submit, so a client-posted value is not trusted. Both are Causeway/Wicket-bound.

Known gap (plan 4B, "Admin UI" gap item): the expiry and grace rules are enforced on bearer paths only. This page checks
`ACTIVE` but not `valid_until` or grace. An expired appspace stays selectable in the Admin UI. Reads only, because
Admin UI writes are psql-only.

## 4. Database operations (psql, migrator role)

These scripts run as `appuser_migrator`. They are not run by the application. The `db/postgres/README.md` has the
order of operations.

| Script | Sample | Purpose | Notes |
|---|---|---|---|
| `setup.sh` | `scripts/setup.sh` | Runner for `01`–`04`: `init`, `grants`, `verify` | Reads `PG_MIGRATOR_PASSWORD` and `PG_RUNTIME_PASSWORD` from the environment. Passwords are not stored. |
| `appspace-provision.sql` | `sql/appspace-provision.sql` | Registers an appspace in `appspaces_control.appspace_registry` | Required: `slug`, `display_name`. Reserved slugs are refused. Slugs are never changed here. |
| `appspace-plan-change.sql` | `sql/appspace-plan-change.sql` | Changes plan, expiry, grace or status | Only the variables given are changed. |
| `membership-grant.sql` | `sql/membership-grant.sql` | Grants or revokes a user's membership | Membership is checked on every request. |
| `appspace-generate.sh` | `scripts/appspace-generate.sh` | Writes per-appspace scripts and instructions to `generated/<slug>/` | Calls the three scripts above with `\ir`. Output is git-ignored. Environment variable names only, never values. |
| `break-glass-fix.sql` | `sql/break-glass-fix.sql` | One break-glass fix in one transaction | Copy per incident and edit only the `FIX` statement. Must give the operator, ticket, reason, appspace and `expected_rows`. Other counts roll back. The procedure is in `db/postgres/BREAK_GLASS_RUNBOOK.md`. |

Operator steps for a new appspace, with the generator: see `db/postgres/README.md`. The generator's `INSTRUCTIONS.md`
for an example slug is in `db/postgres/generated/acme-test/`.

## 5. Other app-specific code

### 5.1 `GraphQlVerifiedUserInterceptor` (`java/GraphQlVerifiedUserInterceptor.java.txt`)

Copies the verified user and appspace from the servlet request attributes into the GraphQL context. The context
travels with the execution, so `GraphQlUserMementoProvider` can read it on any thread. It runs only when both values
are present. It is plan 4B step 6.

### 5.2 `CustomController` (`java/CustomController.java.txt`)

`GET /custom/simpleObjects`. It returns 401 when there is no verified user (a second guard, after `BearerTokenFilter`).
It runs `SimpleObjects.listAll` in an interaction for the verified user. The appspace comes from the connection context.
It is a sample endpoint for the bearer tests and not a pattern for production endpoints.

### 5.3 `CustomModule` (`java/CustomModule.java.txt`)

A marker `@Configuration @ComponentScan` that `AppManifest` lists. It exists so that the `custom` package is scanned.

### 5.4 `AppspaceSessionListener` (`java/AppspaceSessionListener.java.txt`)

An EclipseLink `SessionEventAdapter`. On each connection acquired from the pool, it sets `app.current_appspace` (the
verified appspace, or `eclipselink.appspace.default-id`) and `search_path`, both with `set_config(..., false)`. It resets
them on release. If it cannot set the appspace, it fails closed. It is registered by
`eclipselink.session-event-listener` in `config/application-POSTGRESQL.properties`. Planned home:
`indeftly-appspace-eclipselink-core`.

Configuration:

| Property | Default in `application-POSTGRESQL.properties` |
|---|---|
| `eclipselink.appspace.default-id` | `${APPSPACE_DEFAULT_ID:00000000-0000-0000-0000-000000000001}` |
| `eclipselink.appspace.search-path` | `${APPSPACE_SEARCH_PATH:simple, public}` |

Not built: one schema per appspace. Every entity still has `@Table(schema = "simple")`, so `search_path` does not move
any table. See the plan, section "Making the schema dynamic".

## 6. Live test scripts

Saved outputs and the 14 Dec 2026 results are in `docs/test-evidence/2026-12-14-session-and-client-api/README.md`. The
scripts in this document are copies. The originals are the ones that ran.

| Script | Checks | Expected result (14 Dec, 38080 / 38082) |
|---|---|---|
| `mk.py` | Creates a throwaway RS256 key, writes the JWKS, mints tokens (`mk.py jwks`, `mk.py token SUB APPSPACE`) | n/a |
| `start-app.sh` | Starts the jar with `POSTGRESQL,ADMIN_UI` on a port. Reads the env file, not copied | n/a |
| `bearer-cookie-test.sh` | Bearer plus session cookie on `/custom`, `/graphql`, `/restful` | 16/16 and 16/16 |
| `admin-cookie-test.sh` | `secman-admin` cookie with bearers for each appspace | see saved output |
| `cookie-reuse-test.sh` | One login cookie replayed across appspaces (recipe item 10) | 11/11 and 11/11 |
| `fixation-test.sh` | A client-chosen `JSESSIONID` is replaced at login | regenerated: yes on both |
| `idle-test.sh` | Session ID changes at login; idle expiry after `WAIT` seconds (default 75 on a 60 s app) | 38082: redirect to `/wicket/signin` after 75 s |

The 15-minute idle re-run is deferred. See the plan, section 4B deferred decisions.

Secrets: the scripts read the throwaway login password from `/tmp/b4/throwaway-login.pw` and the datasource password
from an env file. No value is in the repository.

## 7. Tests

| Test | Covers | Location |
|---|---|---|
| `AppspaceJobRunner_Test` | Runner refusals and the GRANTED path, using a `DirectInteraction` double. The plan records 8 tests. | sample `java/AppspaceJobRunner_Test.java.txt` |
| `AppspaceSessionListener_Test` | `parseSearchPath`: trimming, plain identifiers accepted, invalid names rejected. The plan records 12 tests. | sample `java/AppspaceSessionListener_Test.java.txt` |
| `SampleJob_Test`, `QuartzModule_Test` | Per the plan: 3 tests each. Not copied. | source only |

## 8. Open items

1. **Not assigned.** `AppspaceJobRunner`, `JobInteraction`, `AdminAppspaceSelection`, `AdminAppspaceFilter` and
   `GraphQlVerifiedUserInterceptor` are not in the extraction plan. The first three have only core types, so they
   belong in core. The filter needs Spring Web only. The interceptor needs spring-graphql. Decide before step 2 of
   the extraction plan.
2. **Expiry on the Admin UI** (section 3.3). Needs a decision: add the `valid_until` and grace check to
   `AdminAppspaceSelection.refusal`, or accept it with a stated reason.
3. **Job permissions.** Only `SimpleObjects#listAll` is granted. Any new job needs its own migration.
