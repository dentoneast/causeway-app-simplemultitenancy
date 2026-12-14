# Appspace core extraction plan

Status: **Phase 0, 1 and 2 done** (Phase 2 uncommitted on branch `extract-core`). Phases 3 to 5 not started. Date: 14 Dec 2026.
Goal: move the appspace and bearer-auth code into shared library projects so other applications can use it.

No code has been moved. Nothing here is committed.

## 1. Current state

- All appspace and bearer code lives in the `webapp` module under `domainapp.webapp.custom` (`appspace`, `auth`). There is no shared module.
- The Postgres appspace schema (`appspaces_control`: `func_check_access`, `func_record_access`, `func_list_memberships`) is in `webapp/db/postgres`, not in Java.
- The existing `indeftly-beantools` project is a precedent for a shared Indeftly library.

## 2. Proposed modules

| Module | Base package | Depends on | Contents |
|---|---|---|---|
| `indeftly-appspace-core` | `indeftly.appspace` | Spring, servlet, JDBC only | Framework-neutral appspace and bearer logic (2.1) |
| `indeftly-appspace-causeway-core` | `indeftly.appspace.causeway` | `indeftly-appspace-core`, Apache Causeway | Causeway-aware implementations (2.2) |
| `indeftly-appspace-eclipselink-core` | `indeftly.appspace.eclipselink` | `indeftly-appspace-core`, EclipseLink | `AppspaceSessionListener` |

Dependency direction: the Causeway and EclipseLink modules depend on core. Core depends on neither. The Causeway and EclipseLink modules do not depend on each other.

### 2.1 Framework-neutral classes in `indeftly.appspace` (core)

| Class | Notes |
|---|---|
| `AppspaceAccessStore` (interface and nested types) | Store contract |
| `JdbcAppspaceAccessStore` | Calls the `appspaces_control` functions |
| `AppspaceAccessGate` | Membership, status, expiry and grace decision |
| `AppspaceRequestContext` | ThreadLocal, cleared in `finally` |
| `BearerTokenVerifier` | RS256 verification against JWKS |
| `BearerTokenFilter` | Sets `VERIFIED_USER_ATTR`, binds appspace, writes audit rows. Holds the logic; no Causeway types |
| `AppCookieAttributesFilter` | Cookie flags |
| `AdminUiGateFilter` | Profile name made configurable, so it is framework-neutral |

Tests that move with them: `AppspaceAccessGate_Test`, `BearerTokenVerifier_Test`, and the parts of `BearerTokenFilter_Test` that do not need Causeway.

Core also provides Spring Boot auto-configuration (`META-INF/spring/...AutoConfiguration.imports`) with `@ConditionalOnMissingBean`, so an application adds the dependency and receives the beans.

### 2.2 Causeway-aware classes in `indeftly.appspace.causeway`

Each Causeway-aware class extends or wires a core type. The core type keeps the logic. The Causeway type holds the framework binding. Every Causeway-bound class takes the `Causeway` prefix, so its module is visible from its name.

| Causeway-aware class | Core type it wraps | Notes |
|---|---|---|
| `CausewayBearerTokenAuthenticationStrategy` | `BearerTokenFilter` (verified user attribute) | Bridges the verified user to Causeway authentication. Returns `null` for non-bearer requests |
| `CausewayBearerAuthenticator`, `CausewayBearerAuthenticationRequest` | `AppspaceAccessGate` | Identity mapping (exact, case-sensitive match to `username`). Refused users produce no identity |
| `CausewayAppspaceAuthorizor` and `CausewayAppspaceAuthorizorConfig` | `AppspaceAccessStore` | Secman answer plus membership on the bound appspace |
| `CausewayAdminUiGateFilter` | `AdminUiGateFilter` | Ties the `ADMIN_UI` profile gate to Wicket |
| `CausewayGraphQlUserMementoProvider` | `AppspaceRequestContext` | Causeway user memento from the bound appspace |
| `CausewaySecmanAuthenticatorConfig` | none | Causeway configuration |
| `CausewayAdminAppspaceSelectionInitializer`, `CausewayAdminAppspaceSelectPage` | `AppspaceRequestContext` | Admin UI appspace selection and Wicket page |

### 2.3 Stays in each application

- `AppspaceJobRunner` and `JobInteraction` (app-specific jobs; they may move later if a second application needs the same runner)
- Application properties and the provisioning scripts in `webapp/db/postgres`

Full inventory, explained code samples and test scripts for these items: `APP_SPECIFIC_APPSPACE_CODE.md` and `resources/app-specific/`. That document also proposes moving `AppspaceJobRunner`, `JobInteraction`, `AdminAppspaceSelection` and `AdminAppspaceFilter` to core, because they use only core types. This conflicts with the bullet above. It is an open decision (see that document, section 8).


`AppspaceSessionListener` moves to `indeftly-appspace-eclipselink-core` (package `indeftly.appspace.eclipselink`). Its only framework dependency is EclipseLink (`SessionEventAdapter`, `Accessor`). It uses `AppspaceRequestContext` from core.

An application that uses neither Causeway nor EclipseLink needs only the core module.

### 2.4 Alternatives considered for the EclipseLink listener

- **A. Separate `indeftly-appspace-eclipselink-core` (chosen).** Keeps core free of EclipseLink. Cost: one more module to version.
- **B. Put it in core with EclipseLink as an optional dependency.** Fewer modules. Core gains an optional dependency, and apps must avoid loading the class when EclipseLink is absent.
- **C. Put it in `indeftly-appspace-causeway-core`.** Couples a non-Causeway hook to Causeway. Not chosen.
- **D. Keep it in each application.** Duplicates session-cleanup logic across apps that share the schema. Not chosen.

## 3. Decisions

| # | Decision | Status |
|---|---|---|
| 1 | Base packages: `indeftly.appspace` (core), `indeftly.appspace.causeway` (Causeway), `indeftly.appspace.eclipselink` (EclipseLink). Rename from `domainapp.webapp.custom.*`. | Decided 14 Dec 2026 |
| 2 | Causeway-aware module `indeftly-appspace-causeway-core` is created now, and depends on core. | Decided 14 Dec 2026 |
| 3 | `AppspaceSessionListener` moves to `indeftly-appspace-eclipselink-core`, which depends on core. | Decided 14 Dec 2026 (option A) |
| 4 | Configuration keys: keep the current key names through Phases 1 to 4, so there is no behaviour change. Current keys: `causeway.auth.bearer.{jwk-set-uri,issuer,audience}`, `domainapp.cookies.secure`, `eclipselink.appspace.{default-id,search-path}`, `eclipselink.session-event-listener`, and the appspace IDs property. Moving them under `indeftly.appspace.*` is a separate change in Phase 5 with its own tests. | Decided 14 Dec 2026 (Phase 0) |
| 5 | Database ownership: the library ships the SQL as versioned, documented resources. Each application applies it through its own Flyway. Applications sharing a database must run the same `appspaces_control` version. | Decided 14 Dec 2026 (Phase 0) |
| 6 | Location and build: groupId `indeftly-appspace`; artifactId equals the project name (`indeftly-appspace-core`, `indeftly-appspace-causeway-core`, `indeftly-appspace-eclipselink-core`). Location `/home/dentoneast/Development/projects/indeftly/<artifactId>`, each with its own parent POM and structure modelled on `fsl-tally-core`. | Decided 14 Dec 2026 (Phase 0) |
| 7 | Classes in `APP_SPECIFIC_APPSPACE_CODE.md` section 8, item 1: `AppspaceJobRunner`, `JobInteraction`, `AdminAppspaceSelection` and `AdminAppspaceFilter` move to core, because they use only core types (Spring Web and servlet are in core's allowed set). `GraphQlVerifiedUserInterceptor` stays in the webapp, because it needs spring-graphql, which core does not allow. This overrides the 2.3 bullet. | Decided 14 Dec 2026 (Phase 0) |

## 4. Migration order

Each step must keep the webapp green.

1. Create `indeftly-appspace-core`. Copy the framework-neutral classes (2.1) and their tests. Run the core tests.
2. Make `webapp` depend on core. Delete the moved copies, rename packages to `indeftly.appspace`, and fix imports. Run the webapp suite. Expected: 109 tests pass, no behaviour change.
3. Add core auto-configuration and simplify the webapp's component scan.
4. Create `indeftly-appspace-causeway-core` with the classes in 2.2. Move the Causeway-bound pieces out of `webapp` and run the webapp suite again.
5. Create `indeftly-appspace-eclipselink-core` with `AppspaceSessionListener`. Run its tests and the webapp suite.
6. Re-run the live bearer, cookie, and appspace checks on the webapp. Results should match the 14 Dec evidence.
7. Update the plan and recipe docs with the new module layout.

## 4a. Phases

Phases group the migration steps in section 4. Each phase ends with a gate. Do not start the next phase until its gate passes.

### Phase 0: Decisions and baseline

- Resolve open decisions 4 (config keys), 5 (database ownership) and 6 (location and build). Done, see section 3.
- Resolve the conflict in 2.3 about `AppspaceJobRunner`, `JobInteraction`, `AdminAppspaceSelection` and `AdminAppspaceFilter`. Done, decision 7.
- Record the baseline: `mvn -pl webapp -am test` gives 109 tests, 0 failures, BUILD SUCCESS (14 Dec 2026).

Gate: decisions 4 to 7 are decided, and the baseline is green. Passed.

### Phase 1: Core library (step 1)

- Create `indeftly-appspace-core` with its parent POM.
- Copy the framework-neutral classes in 2.1 and their tests.

Gate: core tests pass. The webapp is unchanged.

### Phase 2: Webapp adopts core (steps 2 and 3)

- Make `webapp` depend on core. Delete the moved copies, rename packages to `indeftly.appspace`, and fix imports.
- Add core auto-configuration and simplify the webapp component scan.

Gate: webapp suite passes with 109 tests, and there is no behaviour change.

### Phase 3: Causeway module (step 4)

- Create `indeftly-appspace-causeway-core` with the classes in 2.2.
- Move the Causeway-bound pieces out of `webapp`.

Gate: webapp suite passes. Check for duplicate beans (see Risks).

### Phase 4: EclipseLink module (step 5)

- Create `indeftly-appspace-eclipselink-core` with `AppspaceSessionListener`.

Gate: its tests pass, and the webapp suite passes.

### Phase 5: Verification and documentation (steps 6 and 7)

- Re-run the live bearer, cookie and appspace checks. Results must match the 14 Dec evidence.
- Update the plan and recipe docs with the new module layout.

Gate: live checks match, and the docs describe the new layout.

## 5. Risks

- **Security boundaries.** The bearer and appspace checks must keep the same order, the same audit writes, and the same `finally` clearing of `AppspaceRequestContext`. Verify with the existing tests, not by reading the code alone.
- **Bean clashes.** A shared ThreadLocal and Spring component scan can cause duplicate beans. Use `@ConditionalOnMissingBean` or distinct bean names.
- **Version drift.** Applications that share a database must agree on the schema version and on the library versions.
- **Causeway-bound code moves before a second application needs it.** Step 4 is done now, as decided. Keep the webapp suite green as the check.

## 6. Open questions

- Configuration key prefix (decision 4).
- Database ownership of the SQL (decision 5).
- Location and build of the new projects (decision 6).