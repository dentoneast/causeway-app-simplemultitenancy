# Proposal: indeftly-appspace-causeway-secman-core sub-project

Status: option B and decisions S1 to S3 confirmed, 18 Dec 2026. Not yet moved; the move is step 7. Parent: [POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md](POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md). Related: [APPSPACE_CAUSEWAY_BEARER_SPIKE.md](APPSPACE_CAUSEWAY_BEARER_SPIKE.md).

## 1. Finding

- `indeftly-appspace-core` has no compile-time Secman dependency. Its Java mentions of Secman are comments, plus the
  port `UnlockedUserCheck`, which `causeway-core` implements. Core's SQL is different: `db/postgres/membership-grant.sql`
  and its templates query `causewayextsecman.applicationuser`, so they need Secman tables at runtime.
- `indeftly-appspace-causeway-core` is where Secman is used in Java: three Secman Maven dependencies, five main files
  that mention Secman, and four test classes. Of the five, three use Secman types (`CausewayBearerAuthenticator`,
  `CausewayBearerAuthenticatorConfig`, `CausewaySecmanUnlockedUserCheck`). `CausewayAppspaceAuthorizor` and its config only
  name the bean `Secman`, and the Causeway SPI types they use (`Authorizor`, `AuthorizorChooser`) are not Secman types.
- Causeway's authorization model is Secman (roles, permissions and the `Secman` authorizor). So Secman stays a hard
  dependency of the webapp. The split can isolate only the identity-store adapter, not Secman itself.

## 2. Inventory

| Item | Location | Coupling | Proposed home (option B) |
|---|---|---|---|
| `CausewaySecmanUnlockedUserCheck` (+ `_Test`) | causeway-core `causeway/access` | SQL on `causewayextsecman.applicationuser` | secman-core |
| `CausewayUnlockedUserConfig` | causeway-core `causeway/access` | wires the check above | secman-core |
| `CausewayBearerAuthenticator` (+ `_Test`) | causeway-core `causeway/auth` | `ApplicationUserRepository`, `ApplicationUserStatus` | split: the port stays in core, the Secman lookup moves |
| `CausewayBearerAuthenticatorConfig` | causeway-core `causeway/auth` | imports `ApplicationUserRepository` | secman-core |
| `CausewayAppspaceAuthorizor` (+ `_Test`) | causeway-core `causeway/access` | none at compile time (Causeway SPI; delegates to the bean named `Secman`) | stays in core |
| `CausewayAppspaceAuthorizorConfig` | causeway-core `causeway/access` | none at compile time (qualifier name only) | stays in core |
| `CausewayAppspaceAutoConfiguration_Test` | causeway-core | Secman beans in context | secman-core (or stays, with the bean stubbed) |
| Maven deps: `causeway-extensions-secman-applib`, `-integration`, `-persistence-jpa` | causeway-core `pom.xml` (lines 58, 62, 86) | compile | secman-core `pom.xml` |
| `check-sudo-perspective.sql` | causeway-core `db/postgres` | queries `causewayextsecman` | secman-core `db/postgres` |
| `membership-grant.sql` and `templates/*` | core `db/postgres` | queries `causewayextsecman` | secman-core `db/postgres` (S3, moved) |
| `webapp/db/postgres/03-grants.sql`, `04-verify.sql` | webapp | grants and checks on `causewayext*` (shared with Causeway) | stay in webapp (app-owned grants) |
| `webapp/pom.xml`: `causeway-extensions-secman-encryption-spring` | webapp | app choice of password encryption | stays in webapp |
| Secman seed: `SeedSecurityService`, `CustomRolesAndUsers`, `AppManifest` | webapp `application/seed`, `AppManifest` | app data | stay in webapp |
| Flyway: `V2026.12.02.10.00`, `10.05`, `10.20` (Causeway tables and schemas) | webapp `db/migration/POSTGRESQL` | Causeway system tables, not Secman-only | stay in webapp |
| Flyway: `V2026.12.12.11.05` (job user), `V2026.12.12.11.10` (job grant) | webapp `db/migration/POSTGRESQL` | Secman data for `appusersm_jobrunner` | stay in webapp (app data) |
| `webapp/src/main/resources/config/application.properties` | webapp | Secman and bearer settings | stays in webapp |
| Test-evidence logs and scripts under `indeftly-appspace-core/docs/test-evidence` | core docs | evidence of past runs | do not move (keep where run) |
| Secman references in plans and READMEs | app docs and core docs | text | keep; update paths when a file moves |

## 3. Dependency direction (proposed)

```
webapp  ──►  indeftly-appspace-causeway-secman-core  ──►  indeftly-appspace-causeway-core  ──►  indeftly-appspace-core
             (Secman adapters, Secman SQL)                 (Causeway bridge, authorizor,         (token, filter, gate,
                                                            port: BearerUserResolver)             UnlockedUserCheck port)
```

- `indeftly-appspace-core` depends on nothing Secman. No change.
- `indeftly-appspace-causeway-core` depends on no Secman artifact. It defines a port (name to confirm, for example
  `BearerUserResolver`) that returns the verified, unlocked username for a token subject. The bridge keeps the request type
  and authenticator, so the package-private trust boundary (test `bridgeIsNotVisibleOutsideThePackage`) stays intact.
- `indeftly-appspace-causeway-secman-core` implements the port and `UnlockedUserCheck` with Secman queries, and holds the
  Secman SQL scripts. It depends on the three Secman artifacts.
- `webapp` depends on the new module, so the pilot runs unchanged.

## 4. Options

- **A. Move every Secman-touching class, keeping the package `indeftly.appspace.causeway.auth`.** Smallest code change.
  But the module boundary is then a package split, and the package-private request type must move with the
  authenticator. Makes causeway-core keep the Secman-free classes only by accident.
- **B. Port and adapter (recommended).** Add the port in causeway-core. Move the Secman adapters, their config, the three
  Secman dependencies, and the Secman SQL scripts. Core and causeway-core stay free of Secman artifacts. An OIDC change
  later would replace the adapter, not the bridge.
- **C. Documentation and scripts only.** Move `check-sudo-perspective.sql` and `membership-grant.sql` into a
  `secman` folder, and leave the Java where it is. Lowest risk, but causeway-core keeps its Secman dependencies.

## 5. Risks and trade-offs

- The bridge classes are package-private. Option B keeps them together in causeway-core, so their visibility is unchanged.
  Option A would need the package name to match across modules, which Java allows but which hides the boundary.
- If the secman module is absent, the Causeway authorizor fails at startup, because the bean named `Secman` is missing.
  This is the intended fail-closed behaviour, but the message should say so.
- Paths in the parent plan and READMEs refer to `indeftly/indeftly-appspace/indeftly-appspace-causeway-secman-core/db/postgres/check-sudo-perspective.sql`
  and to `membership-grant.sql`. They need updating when a file moves.
- Flyway: moving migration files is safe only if the file names and content stay the same (history is keyed by version,
  and checksums are of content). The proposal keeps them in the webapp, so nothing changes.
- The split adds one module and one port. For the pilot it removes no dependency from the webapp.

## 6. Decisions (confirmed 18 Dec 2026)

- **S1: option B.**
- **S2: port `BearerUserResolver`; new module package `indeftly.appspace.causeway.secman`.**
- **S3: `membership-grant.sql` and its templates move to the Secman module.** The generator reads the template path from the module.
- **D6 (confirmed):** token code stays in `indeftly-appspace-core`. `indeftly-appspace-causeway-core` extends it. The app repo keeps only config and route wiring.
- **F3:** approved as a separate small change. Done in `indeftly-appspace-causeway-core`, commit `0d0f303`.

## 7. Steps (confirmed, not yet run)

1. Add `indeftly-appspace-causeway-secman-core` to the `indeftly-appspace` parent POM modules.
2. Add the port to causeway-core and change `CausewayBearerAuthenticator` to use it. Run its tests.
3. Move the Secman adapters, their configs and tests. Move the three Secman dependencies from causeway-core's POM.
4. Move the Secman SQL scripts and update the references in the parent plan and READMEs.
5. Run `mvn -o test` in `indeftly-appspace`, then in the webapp. Expected: the same test counts as before the move.
6. Live check on the running stack: bearer for an unlocked user returns 200; a locked user and an unknown subject return 401 or 403;
   `SampleJob` still runs when configured. Record the result in the parent plan.
