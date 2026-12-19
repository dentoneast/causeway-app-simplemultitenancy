# Identity and token integration: phased implementation plan (proposal)

Status: Phases 0 (100%), 1 (90%) and 2 (90%) DONE (19 Dec 2026). Phases 3 to 7 not started. Parent document:
[POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md](POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md), section "Identity and token integration
(proposals)" (steps 1 to 13). This plan turns those steps into phases, with the decisions each phase needs.

Naming: the directory schema is `appspaces_directory` (renamed from `appspaces_control` on 18 Dec 2026). Old names
in historical migration files stay as they are.

## 1. Understanding and scope

- Clients are separate web, iOS and Android apps. They call a REST API with a bearer token. The server keeps no
  HTTP session for an appspace.
- A token is scoped to one appspace. The token exchange `POST /api/v1/appspaces/{slug}/token` is the only place a
  slug becomes an appspace UUID.
- The app enforces identity and membership. RLS (phase 5 of the parent plan) enforces that a query sees only its own
  appspace. The database does not know users.
- Roles inside an appspace are deferred (parent step 7). Causeway's own roles and permissions still decide actions.

### 1.1 What already exists (from the parent plan, to be confirmed in phase 0)

The identity section says "None of the steps is decided yet", but Phase 4B has built part of it. The table below
reconciles the two so the phases do not repeat finished work.

| Parent step | Proposed in the identity section | Built today (per parent plan and migrations) | Change needed |
|---|---|---|---|
| 1 Token issuance | OIDC with PKCE, rotating refresh tokens | Pilot uses local Secman passwords (decision 2 (i)). No PKCE flow | Decide the pilot issuer (phase 1) |
| 2 Token exchange | `POST /api/v1/appspaces/{slug}/token` | Bearer path via `CausewayBearerAuthenticator` (indeftly-appspace-causeway-core). Exchange endpoint not built; `/api/v1/appspaces` is free (live 404, 7 Dec 2026) | Build (phase 2) |
| 3 Membership | `simple.appspace_membership` keyed by `user_id` | `appspaces_directory.appspace_membership` (migration `V2026.12.11.10.00`), keyed by `username`, read through `func_check_access` | Update the parent text. Do not create a second table |
| 4 Per-request check | Verify claim against membership | Not built on the API path (access gate covers bearer paths) | Build (phase 3) |
| 5 Revocation | Membership version checked per request | `membership_version` column exists. Not checked per request | Build (phases 3 and 4) |
| 6 Switching | New exchange per appspace | Not built | Build (phase 2 and tests) |
| 7 Roles | Deferred | `role` column exists, unread | None (deferred) |
| 8 Audit | Append-only table in a separate schema, not under RLS | `appspaces_directory.access_audit` with append-only triggers and `func_record_access` | Wire exchange and refresh refusals into it (phase 5) |
| 9 Enforcement point | App plus RLS | As described | None |
| 10 CORS and transport | Allow-list, `Authorization` only | None found in app or core (spike section 7) | Build (phase 6) |
| 11 Causeway REST spike | Confirm bearer validation | Not done | Phase 0 |
| 12 Secman interaction | Option (c), both checks | Chosen (c), 8 Dec 2026 | None |
| 13 Tests | List in parent | Partly (RLS and access tests) | Build (phase 7) |

## 2. Decisions needed before build

| # | Decision | Options | Recommendation | Needed by |
|---|---|---|---|---|
| D1 | Pilot token issuer | (a) Causeway-issued JWT from a login endpoint, using Secman passwords; (b) external OIDC now (needs `external_subject`) | **Decided 18 Dec 2026: (a).** Causeway-issued JWT, Secman passwords. OIDC later | Phase 1 |
| D2 | Login flow for pilot clients | (a) password login over HTTPS to a token endpoint; (b) PKCE flow (needs an authorization server) | **Decided 18 Dec 2026: (a).** Password login over HTTPS for the pilot. OIDC with PKCE later. Record the weaker login as an accepted pilot risk (section 4) | Phase 1 |
| D3 | Signing | (a) asymmetric key (RS256 or ES256), public key published for verification; (b) symmetric HS256 shared secret | **Decided 18 Dec 2026: (a) asymmetric keys.** Key rotation with a `kid` header | Phase 0 |
| D4 | Token lifetimes | Access 10 minutes; refresh 14 days with rotation | Access 10 min (within the 5 to 15 minute range); refresh 14 days | Phase 1 |
| D5 | Per-request check | (a) lookup on every request; (b) cache keyed by `(username, appspace_id, membership_version)` | (a) now. Measure first (open item "membership query cost") | Phase 3 |
| D6 | Where the exchange and login endpoints live | (a) `indeftly-appspace-causeway-core` (framework-level); (b) the app repo | **Decided 18 Dec 2026: split.** Framework-neutral token code (issuing, signing, refresh rotation, audit calls) lives in `indeftly-appspace-core`. Causeway-specific wiring (bearer authenticator, filter, endpoint registration) lives in `indeftly-appspace-causeway-core` and extends the core code. The app repo keeps only app configuration and route wiring | Phase 0 |
| D7 | Refresh token storage | Table in `appspaces_directory` with a hash of the token, family ID and `used_at` | Yes; store only a hash | Phase 1 |
| D8 | Cookie use | Client API uses no cookies (the cookie path is refused with 401) | Keep it. Admin UI cookies keep `Secure` (parent open item) | Phase 6 |

## 3. Phases

Each phase has a goal, the work, the files likely to change (confirmed in phase 0), and a done condition. Phases run in
order. Phases 1 and 2 can be built in parallel after phase 0 if D1 and D2 are decided.

### Phase 0: reconcile and spike — DONE (100%)

Status (18 Dec 2026): DONE, 100%. Spike note `APPSPACE_CAUSEWAY_BEARER_SPIKE.md`. D1, D3 and D6 recorded. Parent steps 3 and 8
corrected. Found: the verifier requires `appspace_id` (conflicts with phase 1), `membership_version` does not reach the
request (phase 2), and the `AuthenticationManager` map leak (F3) was live in the current code; fixed in causeway-core
`0d0f303` (`CausewayBearerSessionFilter`), with the live load run still open.

Verified 19 Dec 2026 (second pass, no code changed): the F3 commit and `CausewayBearerSessionFilter` exist; every source
file in spike section 8 exists at the path given; `closeSession` has one caller (`UserResourceServerside`, REST logout).
Remaining before sign-off: the user review of the spike note.

Goal: confirm how Causeway validates bearer tokens and fix the open decisions D1, D3 and D6.

Work:
1. Read how `CausewayBearerAuthenticator` and the Causeway security layer validate a bearer token for Restful
   Objects and for the app's own endpoints. Record whether a custom claim (`appspace_id`, `membership_version`) can
   reach the request.
2. Check whether Causeway assumes a server session anywhere in the REST path (parent step 11). If it does, write the
   workaround before phase 2 starts.
3. Correct the parent identity text for steps 3 and 8 (table in section 1.1).
4. Record D1, D3 and D6.

Files (confirmed 19 Dec 2026): `indeftly-appspace-core` `auth/BearerTokenVerifier`, `filter/BearerTokenFilter`,
`access/AppspaceAccessGate`, `access/JdbcAppspaceAccessStore`, `AppspaceAutoConfiguration`; `indeftly-appspace-causeway-core`
`auth/CausewayBearerTokenAuthenticationStrategy`, `CausewayBearerAuthenticator`, `CausewayBearerAuthenticatorConfig`,
`CausewayBearerSessionFilter`. The app has no Spring Security config (spike section 8).

Done when: a written spike note exists in this folder, D1, D3 and D6 are recorded, and the parent text is corrected.
Met (18 Dec 2026, re-checked 19 Dec 2026).

### Phase 1: pilot token issuance and refresh — DONE (90%)

Goal: issue short-lived access tokens and rotating refresh tokens for the pilot, without appspace binding yet.

Work:
1. Login endpoint that checks Secman credentials and issues a login token with `sub` (the Causeway username), `iss`,
   a login audience (for example `indeftly-appspace-login`), `iat`, `exp` (10 minutes) and `kid`. The login token has
   no `appspace_id`. This conflicts with the current `BearerTokenVerifier`, which requires `appspace_id` and a single
   `aud` (spike finding F1). So the verifier change is part of this phase, not a side effect:
   - accept the login audience only on the exchange and refresh paths, which verify the token and skip the access gate
     (there is no appspace yet);
   - refuse a login token on every other `/api/**` path, and refuse an appspace token on the exchange and refresh paths.
   The verifier keeps two audiences (or two verifiers) and keeps rejecting `aud` values it does not know. Phase 2 issues
   the appspace token, which carries `appspace_id`.
2. Refresh token: random value, stored as a hash in a new `appspaces_directory.refresh_token` table (username,
   family ID, issued_at, used_at, revoked_at, expires_at). Migration in core (`db/appspace/POSTGRESQL`), owned by the
   migrator, with no runtime access except through `SECURITY DEFINER` functions.
3. Rotation: each refresh issues a new token and marks the old one used. Reuse of a used token revokes the whole family.
4. Key handling: signing key from configuration (no key in the repo), `kid` in the header, rotation procedure in a
   runbook.

Files (likely): `indeftly-appspace-core` (token service, signing, refresh rotation, core migrations in
`db/appspace/POSTGRESQL`); `indeftly-appspace-causeway-core` (Causeway filter and login endpoint wiring); app config.

Done when: login, refresh, rotation and reuse detection each have a passing test, a login token is refused on an API path
and an appspace token is refused on the exchange path (F1), and no refresh token is stored in clear.

Status (19 Dec 2026): DONE, 90%. Built and tested. Open: the JDBC refresh store has not run against a live application database, and the login rate limit is per process.
- Core `indeftly-appspace-core`: 130 tests pass (`mvn -o test`). Includes `TokenSigner_Test`, `LoginService_Test`
  (login, refusals, rate limit, rotation, reuse, expiry, hash-only storage), and filter tests for F1.
- Causeway core `indeftly-appspace-causeway-core`: 33 tests pass. Includes `CausewayAuthTokenController_Test`
  (status mapping, `Cache-Control: no-store`, credential check with session close).
- Migration `V2026.12.19.11.00`: applied to a scratch PostgreSQL 18 cluster as the migrator's schema. Checked as the
  runtime role: rotation returns OK, a used token returns REUSED and revokes its family, a rotated-out or revoked token
  returns REVOKED, an expired token returns EXPIRED, an unknown hash returns UNKNOWN, and direct SELECT is denied. This
  check found a `varchar`/`text` mismatch in the function, now fixed.
- Webapp `simplemultitenancy-webapp`: builds, 13 tests pass. Signing key, issuer and retired keys are set from
  environment variables in `application.properties`. The key is unset by default, so login and refresh return 503.
- Runbook: `APPSPACE_SIGNING_KEY_RUNBOOK.md`.

Deviations from the work list above:
- Refresh takes the refresh token in the JSON body and accepts no bearer token. The login token is not needed on the
  refresh path in Phase 1. The token endpoints (`/api/v1/auth/login`, `/refresh`, `/jwks`) refuse any request that
  carries a bearer token, which covers F1 for the paths that exist now. The exchange path, where a login token is
  presented, is Phase 2; its audience rule is added there.
- The verifier keeps one audience. When the signing key is set, it trusts the local public keys (`BearerTokenVerifier.withKeys`),
  and a login token fails on audience and on the missing `appspace_id`.

Open after Phase 1: the JDBC refresh store has no test against a live database (the migration was checked directly);
the login rate limit is per process (F4).

### Phase 2: appspace token exchange and switching — DONE (95%)

Goal: one token per appspace, obtained only through the exchange (parent steps 2 and 6).

Work:
1. `POST /api/v1/appspaces/{slug}/token` with the access token from phase 1 in `Authorization`.
2. Resolve the slug with `appspaces_directory.func_resolve_appspace`. Refuse an unknown slug.
3. Check membership with `appspaces_directory.func_check_access(username, appspace_id)`. Refuse when `is_member` is
   false or `appspace_status` is not `ACTIVE`.
4. On success, issue an appspace token: same `sub`, plus `appspace_id` (the verified UUID) and `membership_version`
   (from the membership row, so the exchange returns it; the function must be extended to return the version).
5. Write one `access_audit` row for every exchange, granted or refused (phase 5 wires this).
6. Switching is a new exchange. The API never reads the appspace from a URL or header alone for an authorized call.
   The client drops cached data from the previous token (client guidance).

Files (likely): `indeftly-appspace-core` token service; `indeftly-appspace-causeway-core` endpoint; core migration to extend `func_check_access` to return
`membership_version` (new migration, the old one is not edited); app route wiring.

Done when: exchange tests in phase 7 for "no membership", "suspended appspace" and "unknown slug" pass.

Status (19 Dec 2026): DONE, 90%. Built and tested offline.
- Core `indeftly-appspace-core`: `AppspaceTokenService` (exchange, grant and refusal paths, one audit row before signing,
  fail closed on audit error), `LoginTokenVerifier`, `BearerTokenFilter` exchange branch, `JdbcAppspaceAccessStore` reads
  `membership_version`. Tests in `AppspaceTokenService_Test` cover no membership, suspended, pending, unknown slug, locked
  user, expired beyond grace, grace, audit failure and blank slug. `BearerTokenFilter_Test` covers F1 on the exchange path.
  Migration `V2026.12.19.12.00` extends `func_check_access` with `membership_version`.
- Causeway core `indeftly-appspace-causeway-core`: `AppspaceTokenController` (`POST /api/v1/appspaces/{slug}/token`,
  200 with `Cache-Control: no-store`, refusals as 403 `ACCESS_DENIED`, fail closed without the login attribute). Shares the
  refusal mapping with `AuthTokenController`. 36 tests pass.
- Secman core: 14 tests pass (`CausewayAppspaceAutoConfiguration_Test` now provides an `AppspaceTokenService` bean).
- Webapp: 13 tests pass.

Migration `V2026.12.19.12.00` verified on a scratch PostgreSQL 18 cluster as the runtime role (evidence in
`indeftly-appspace-core/docs/test-evidence/2026-12-19-phase2-migration-scratch/`). Before the migration `func_check_access`
returns 4 columns; after it returns `membership_version` (member 3, non-member NULL read as 0). Owner, SECURITY DEFINER,
pinned search_path, PUBLIC execute revoked, runtime execute granted.

Open after Phase 2:
- Migration `V2026.12.19.12.00` has not been run on the live application database yet.
- Switching: the client guidance (drop cached data from the previous appspace token) is not yet written down. It belongs
  with the Phase 6 client notes.
- The uniform `ACCESS_DENIED` for unknown slug and no membership is a deliberate trade-off: the reason is only in the audit row.

### Phase 3: per-request check

Goal: a token is valid only while the membership still matches (parent steps 4 and 5).

Work:
1. Verify signature, `exp`, `aud` and `iss` on each request.
2. Read `appspace_id` from the token and check membership with `func_check_access` (D5 option a). Refuse when not a member,
   when the appspace is not `ACTIVE`, or when `membership_version` differs from the token's version (forces a new exchange).
3. Pass the verified UUID to the phase 5 hook (`AppspaceRequestContext`), which sets `app.current_appspace` for the
   transaction. RLS then enforces the rest. No per-query check in Java.
4. Measure the cost of the lookup on the seed data and record it (open item "membership query cost").

Files (likely): core filter or authenticator; `AppspaceRequestContext` wiring in `indeftly-appspace-eclipselink-core`.

Done when: a membership removed mid-session is refused on the next request (test in phase 7), and the lookup cost is recorded.

### Phase 4: refresh and revocation

Goal: a removed user or suspended appspace cannot get a new token (parent step 5).

Work:
1. Refresh for an appspace token: the refresh endpoint checks membership and status again before issuing. A refused
   refresh is audited with reason `REVOKED` or `SUSPENDED`.
2. Removing a membership does not need to revoke the refresh family for the other appspaces, but the refresh for that
   appspace must fail. Decide whether the refresh token is per appspace (recommended) or per user.
3. Access tokens still valid for up to 10 minutes are covered by phase 3 (per-request check), so revocation is immediate
   while the lookup is used.

Files (likely): core refresh service; core migration only if D7 changes the table.

Done when: revocation tests in phase 7 pass for both membership removal and appspace suspension.

### Phase 5: audit

Goal: every exchange, refresh refusal and refused access is recorded (parent step 8).

Work:
1. Call `appspaces_directory.func_record_access` for each exchange (granted and refused), each refused refresh and each
   refused request. Fields: username (NULL when the token cannot be verified), requested slug or UUID in
   `requested_path`, outcome, reason, appspace status, client address.
2. Keep the existing append-only triggers. Add a test that the runtime role cannot update or delete audit rows.
3. Confirm that the audit path does not run under RLS (it is in the directory schema, not in `simple`).

Files (likely): core services; no schema change needed unless a reason code needs a check constraint.

Done when: the audit rows for the refused-exchange test are written, and the append-only test passes.

### Phase 6: CORS and transport

Goal: only known web origins call the API, and tokens are not leaked by caches or cookies (parent step 10 and D8).

Work:
1. CORS allow-list from configuration (no wildcard). Allowed headers: `Authorization`, `Content-Type`, `Accept`.
   Credentials are not allowed.
2. Responses that depend on the token send `Cache-Control: private` and `Vary: Authorization`.
3. HTTPS is required for every deployment that serves tokens. `DOMAINAPP_COOKIE_SECURE` must be `true` there (parent
   open item "Cookie Secure flag").
4. Mobile clients are not subject to CORS. The check is that the server does not depend on CORS for them.

Files (likely): app `webapp` web config; app config properties.

Done when: a request with a missing or foreign `Origin` is refused by CORS (test in phase 7), and the caching headers
are present in a response test.

### Phase 7: tests and verification

Goal: the parent step 13 list, plus the RLS isolation script run automatically.

Work:
1. Tests (each one maps to a phase):
   - no membership is refused at exchange (phase 2);
   - membership removed mid-session is refused on the next request and on refresh (phases 3 and 4);
   - suspended appspace is refused at exchange for members (phase 2);
   - a token for appspace A is refused against appspace B's data (phase 3, with RLS);
   - a switch returns only the new appspace's rows (phase 2);
   - a missing or foreign `Origin` is refused by CORS (phase 6);
   - the audit row is written for a refused exchange (phase 5).
2. Bridge trust boundary: add a behavioural test that calls the bridge from outside the package and through the filter
   (parent open item "Bridge behavioural test").
3. Run `05-rls-isolation-test.sql` in CI (parent open item "RLS script in CI"). There is no `.github` workflow in either repo yet.

Done when: all tests pass in the Maven build and in CI, and the parent open items for the bridge test and RLS script are
closed in the parent document.

## 4. Risks

- The Causeway REST layer may assume server sessions (parent step 11). If so, phase 0 can change the approach for
  phases 2 and 3.
- A password login for mobile clients (D2 option a) is weaker than PKCE. Accept this only for the pilot, and record it.
- A per-request lookup adds a database call to every request. Measure before choosing a cache (D5).
- Two token types (login token and appspace token) can be confused. Use different `aud` values and reject a login
  token at the API.

## 5. Out of scope

- Appspace roles (parent step 7, deferred).
- External OIDC and `external_subject` (open until an external IdP is adopted).
- Schema per appspace and database per appspace (parent "Tenancy storage model").
- Break-glass approval workflow.

## 6. Open items for the user

1. D1, D2, D3 and D6 are recorded as decided (18 Dec 2026). Phase 1 is unblocked once phase 0 confirms the Causeway
   bearer behaviour.
2. Confirm that phase 0 may start, with the Causeway REST spike (read-only, no code change) and the D6 split above.
