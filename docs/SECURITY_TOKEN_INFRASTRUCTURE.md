# Security and token infrastructure

> Naming note (18 Dec 2026): the directory schema `appspaces_control` is renamed to `appspaces_directory` (migration `V2026.12.19.10.00`, PostgreSQL only). The text uses the current name. References to the old name are historical (dated 6 to 17 Dec 2026): commits, migration file names, and the SQL Server profile, which is not renamed.

Status: as implemented in the `webapp` module, December 2026. Plan reference: `POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md`, Phase 4B.
This document describes how clients authenticate, how the app verifies tokens and JWKS, how access is decided, and what a client must send. It contains no secrets. Values in `.env` are not reproduced.

## 1. Summary

- Client REST, GraphQL and custom API requests must carry a **bearer JWT** (RS256) in the `Authorization` header.
- The app verifies the signature against a **JWKS** (JSON Web Key Set) published by the identity provider (IdP).
- The token's user must be an **unlocked Secman user**, and that user must have a **membership** in the **appspace** named by the token's `appspace_id` claim.
- Each request is checked on its own. Nothing is cached per session, so revocation takes effect on the next request.
- Every decision (granted or refused) is written to `appspaces_directory.access_audit`.
- Requests without a valid token are refused (401). Requests from a valid user without access are refused (403).
- Paths that are neither a client API nor public are refused (404) and audited. Only the paths listed in section 2 are reachable without a token.
- The Wicket Admin UI is internal only. It returns 404 unless the `ADMIN_UI` profile is active.
- The identity source (which IdP) is not decided yet. The JWKS URI, issuer and audience are the only settings that change when it is.

## 2. Request path

Every request is handled by `BearerTokenFilter` (`@Order(HIGHEST_PRECEDENCE)`) before Causeway runs. The filter denies by default. A path is either a client API (bearer required), a public path (no token), or refused:

| Path prefix | Treatment |
|---|---|
| `/restful` (Restful Objects API) | bearer required |
| `/graphql` (GraphQL API) | bearer required |
| `/custom/` (custom REST controllers) | bearer required |
| `/api/` | bearer required |
| `/`, `/index.html`, `/css/`, `/images/` (landing page and static assets) | public, no token |
| `/graphiql` (GraphiQL IDE; its queries need a bearer on `/graphql`) | public, no token |
| `/actuator/health` | public, no token |
| `/wicket/` (Admin UI) | public to the filter, but hidden by `AdminUiGateFilter` (404) unless `ADMIN_UI` is active |
| anything else, including `/swagger-ui/` | refused with 404, never reaches Causeway, and is audited (`path not mapped to a client API`) |

Steps for a bearer-protected request:

1. `BearerTokenFilter` clears any appspace binding left on the thread by an earlier request.
2. It reads `Authorization: Bearer <token>`. A missing header, or any scheme other than `Bearer`, is refused.
3. `BearerTokenVerifier` verifies the token (section 3).
4. `AppspaceAccessGate` decides access (section 4) and writes an audit row.
5. If granted, the filter sets two request attributes, `auth.verifiedUser` and `auth.verifiedAppspace`. Only this filter sets them.
6. The Restful Objects strategy, the GraphQL interceptor and the custom controllers read those attributes. The appspace is bound to the connection, so PostgreSQL row-level security applies (section 5).

Client-supplied headers cannot set the verified user or appspace. Those attributes are only written by the filter after verification.

## 3. Token verification

`BearerTokenVerifier` accepts a token only if all of these hold:

| Check | Requirement |
|---|---|
| Signature | RS256 only, verified against a key in the JWKS. `alg=none` and HMAC keys are refused. |
| `iss` | Equals `INDEFTLY_APPSPACE_AUTH_ISSUER`. |
| `aud` | Contains `INDEFTLY_APPSPACE_AUTH_AUDIENCE`. |
| `exp` | Present and in the future. Expiry is checked with the library's default clock-skew tolerance. |
| `sub` | Present and not blank. This is the Causeway/Secman username. |
| `appspace_id` | Present. Must be a canonical UUID in lower case, for example `00000000-0000-0000-0000-000000000001`. Upper case or other UUID forms are refused. |

Required claims are `sub`, `iss`, `aud`, `exp` and `appspace_id`. A token missing any of them is refused.

### Identity mapping (`sub` to Secman user)

- The token `sub` is matched exactly (case-sensitive) against the unique `username` of `causewayextsecman.applicationuser`. It matches at most one user. `Alice` does not match `alice`.
- Only an `UNLOCKED` user is accepted. Unknown and locked users are refused.
- Users are global. Appspace membership (section 4) decides which appspaces a user may enter.
- The stable identifier is `username` for the pilot (local Secman users). An `external_subject` column will be added only when an external IdP is adopted; until then the Secman username must equal the token `sub`.
- Tested by `BearerAuthenticator_Test` (6 tests).

**Fail closed:** if `INDEFTLY_APPSPACE_AUTH_JWK_SET_URI`, `INDEFTLY_APPSPACE_AUTH_ISSUER` or `INDEFTLY_APPSPACE_AUTH_AUDIENCE` is empty, every bearer token is refused. The app logs a warning at startup in that case.

Refusals return `401` with `WWW-Authenticate: Bearer`. The response body does not say which check failed. The reason is written to the audit table and to the debug log.

## 4. Access decision

`AppspaceAccessGate` grants a request only when all of these hold. It is evaluated on every request.

1. The user exists in `causewayextsecman.applicationuser` with status `UNLOCKED`. Otherwise: `user unknown or locked`.
2. The appspace exists. Otherwise: `appspace unknown`.
3. The user has a row in `appspaces_directory.appspace_membership` for that appspace. Otherwise: `no membership`.
4. The appspace status is `ACTIVE`. Otherwise: `appspace not active`.

Access is checked through the SECURITY DEFINER function `appspaces_directory.func_check_access`. Audit rows are written through `appspaces_directory.func_record_access`.

A refusal from the gate returns `403` with the body `access denied`. The specific reason is not returned, so a client cannot discover which appspaces exist.

If the access check cannot reach the database, the request is refused with `503`. The app fails closed.

Admin UI selection (A2, 12 Dec 2026): the Admin UI has no bearer token. An operator picks an appspace on
`/wicket/admin/appspace`, and the choice is stored in the Wicket session (`indeftly.appspace.admin.selectedAppspace`). The
server runs checks 1 to 4 again for the chosen appspace on every Admin UI request, through `AdminAppspaceFilter`. If a
check fails, the selection is removed and the request is audited as REFUSED. The membership list shown on the page comes
from `appspaces_directory.func_list_memberships`, a SECURITY DEFINER function that `appuser_runtime` can execute. The
runtime role has no direct read on `appspace_membership`. A selected appspace is the third source of the verified
appspace (after the thread binding and the bearer request attribute).

### Secman roles (action level)

Membership grants access to the appspace. It does not grant permission to run every action. Causeway's authorization also applies to each domain action, through Secman roles.

On 11 Dec 2026 a test user with membership but no Secman roles received a GraphQL `DataFetchingException` for `simple_SimpleObjects/listAll`. The app log showed `hides[...listAll()] -> Not authorized to view`. Granting the roles fixed it.

So a user needs both:

- a membership in the appspace, and
- Secman roles that permit the action. The roles used in testing were `simple-superuser` and `causeway-ext-secman-user`.

These roles are part of provisioning (section 8).

### Appspace check per action (pilot, 12 Dec 2026)

The gate in section 4 checks membership once per request. `AppspaceAuthorizor` also checks it on each action. Causeway
calls one `Authorizor` for every member: `isVisible` hides a member, and `isUsable` disables it and blocks invocation.
`AppspaceAuthorizorConfig` selects `AppspaceAuthorizor` with an `AuthorizorChooser`. Without the chooser, Causeway would
use the first authorizor in the list.

A visible or usable check is granted only when both hold:

- Secman's authorizor (`AuthorizorSecman`) allows the member. Secman is asked first, so a Secman refusal makes no
  database call.
- When an appspace is bound to the work, the user has a membership in it. The binding is the verified `appspace_id`
  from the bearer token. The lookup runs on every check, so a removed membership takes effect on the next action.

When no appspace is bound, Secman alone decides. This covers internal work: the Quartz `SampleJob` (as `sven`) and the
Admin UI. Client requests always carry a binding, because the filter refuses every client request without a valid token
before Causeway runs. Refusing unbound work would stop `SampleJob`, which is why this rule exists.

Not covered by this check:

- Appspace roles. They are not built and have no schema column, so only membership is checked.
- Appspace status and grace period. The gate checks these per request.
- The `causeway.sudo` role and perspective members. Causeway lets them through without calling any authorizor. This is kept
  as Causeway behaviour. Client users must not hold these roles. The control is provisioning: `indeftly/indeftly-appspace/indeftly-appspace-causeway-secman-core/db/postgres/check-sudo-perspective.sql`
  (run by hand, read-only, 16 Dec 2026) lists every holder with their membership count. It is not enforced in code.

A failed membership read propagates, so the member is not granted.

### Unattended jobs (decided 12 Dec 2026)

A scheduled job runs in one appspace per trigger. Its identity is the Secman role `approlesm_jobrunner`, held by the
Secman user `appusersm_jobrunner`, which needs a membership row in each appspace it runs in. The job checks membership
before it binds the appspace, and is refused without it. Each run is audited (GRANTED on start, REFUSED on a
membership failure). The job never uses `sven` and never falls back to the default appspace. Accepted issue: one
identity spans all appspaces; the per-run membership check limits each run to its own appspace.

Provisioning (decided 12 Dec 2026): migration `V2026.12.12.11.05__add_appusersm_jobrunner_secman_user.sql` creates the
Secman user `appusersm_jobrunner` (UNLOCKED, no password, so no interactive sign-in), the role `approlesm_jobrunner`, and an
`APPSPACE_MEMBER` membership in `appspace000` (the default appspace; its slug was `default` before 18 Dec 2026). This is the one exception to manual provisioning. The migration is
idempotent. Migration `V2026.12.12.11.10__grant_appusersm_jobrunner_list_simple_objects.sql` grants the role one
permission: `MEMBER VIEWING ALLOW` on `domainapp.modules.simple.dom.so.SimpleObjects#listAll`, the only call `SampleJob`
makes. Any further grant for a new job needs its own migration. For any other appspace, add an `appspace_membership` row by hand before listing its id in
`causeway.jobs.appspace-ids`. The property is empty by default, so no job is scheduled until it is set. Job-specific
permissions are not granted by the migration and must be added explicitly.

## 5. Row-level security (data level)

The appspace binding also controls which rows the database returns.

- `AppspaceSessionListener` sets `app.current_appspace` on each pooled connection when it is acquired, and sets `search_path`. If it cannot set the context, it fails with `could not set the appspace context on the connection`, and no query runs.
- The runtime login `appuser_runtime` owns no objects and is subject to the policy `appspace_isolation_policy`. It returns only rows whose `appspace_id` matches the bound appspace.
- The migrator login `appuser_migrator` runs Flyway. It is not used by the app's request path.

RLS is a second layer. Even if a request passes the gate, it cannot read another appspace's rows. A wrong appspace in the token gives no rows, not another appspace's data.

## 6. Configuration

| Property (env var) | Purpose | Default in `docker-compose.yml` |
|---|---|---|
| `indeftly.appspace.auth.jwk-set-uri` (`INDEFTLY_APPSPACE_AUTH_JWK_SET_URI`) | URL of the JWKS the app fetches | `${BEARER_JWK_SET_URI:-}` (empty, so bearer is off) |
| `indeftly.appspace.auth.issuer` (`INDEFTLY_APPSPACE_AUTH_ISSUER`) | Expected `iss` | `${BEARER_ISSUER:-}` |
| `indeftly.appspace.auth.audience` (`INDEFTLY_APPSPACE_AUTH_AUDIENCE`) | Expected `aud` value | `${BEARER_AUDIENCE:-}` |
| `SPRING_PROFILES_ACTIVE` | Includes `ADMIN_UI` to show the Admin UI | `POSTGRESQL` |

Notes:

- The compose file reads `BEARER_JWK_SET_URI`, `BEARER_ISSUER` and `BEARER_AUDIENCE` from the environment or `.env`. `webapp/.env.example` does not yet list them. Add them there when a deployment needs bearer.
- The default compose configuration leaves bearer off. Bearer requests then return `401`.
- The app does not accept HTTP Basic for these paths. Basic was disabled on 7 Dec 2026 (`f234c1e`). Basic requests return `401`.
- The JWKS URL must be reachable from the app container. From the host, use `host.docker.internal` (with `extra_hosts: host.docker.internal:host-gateway`) or a compose service name.

## 7. JWKS management

### What the app does with the JWKS

- The app fetches the JWKS from the configured URL with a `RemoteJWKSet` (Nimbus JOSE+JWT 10.0.2). The connect and read timeouts are 2 seconds.
- The app selects the key by the token's `kid` header. There is no static key in the app.
- The keys are cached by the Nimbus library. The library's default cache lifetime is 5 minutes, and it refetches at most once every 30 seconds when a `kid` is unknown. These are library defaults, not values set in this repo. They have not been measured in this project.

### Publishing and rotating keys (IdP side)

1. Generate a new RSA key pair for signing (2048 bits or more) in the IdP. Give it a unique `kid`.
2. **Add** the public key to the JWKS served at `INDEFTLY_APPSPACE_AUTH_JWK_SET_URI`. Keep the old key in place.
3. Wait at least the cache lifetime (5 minutes, plus margin) so the app picks up the new key.
4. Start issuing tokens signed with the new `kid`.
5. Wait longer than the longest token lifetime. Tokens signed with the old key are then expired.
6. **Remove** the old key from the JWKS.

Do not remove the old key before step 5, or tokens still in use will fail with `401`.

Rules for the JWKS document:

- Only public keys. Never publish a private key or a symmetric key.
- Each key must have `kty: RSA`, `use: sig`, `alg: RS256` (or be compatible with RS256), and a unique `kid`.
- The JWKS must be served over HTTPS in production. The local test setup uses plain HTTP inside a private network only.

### Testing without a real IdP

For local verification, a small HTTP server can serve a JWKS, and test tokens can be signed with the matching private key. This was done in December 2026 with a throwaway key set kept outside the repository (in `/tmp`). Those files are not part of the repo and must not be committed. Use a fresh key pair for each test environment, and never reuse test keys in a deployment.

Test checklist for a new JWKS source:

- A token signed with an unknown key returns `401`.
- A token with `alg=none`, or signed with HS256, returns `401`.
- A token with the wrong `iss` or `aud` returns `401`.
- An expired token returns `401`.
- A token whose `appspace_id` is not canonical lower-case returns `401`.
- A valid token for an unknown or locked user returns `403`.
- A valid token for a user with no membership returns `403`.

## 8. Provisioning and revocation

### Grant access to a user

1. Create the Secman user in `causewayextsecman.applicationuser` (username must equal the token `sub` exactly, case-sensitive), with status `UNLOCKED`.
2. Grant the Secman roles needed for the actions the user performs, for example `causeway-ext-secman-user` and the module role. Roles are rows in `causewayextsecman.applicationuserroles`.
3. Add the user to the appspace in `appspaces_directory.appspace_membership`. Role values are `APPSPACE_MEMBER` or `APPSPACE_ADMIN`.
4. Check that the appspace is `ACTIVE`.

The script `indeftly/indeftly-appspace/indeftly-appspace-causeway-secman-core/db/postgres/membership-grant.sql` covers steps 3 and 4. Steps 1 and 2 are not in that script. See `webapp/db/postgres/README.md`.

### Revoke access

- Remove the membership row, or set the Secman user status to a locked state. The next request is refused (`403`). No restart is needed.
- Locking a user does not remove their memberships. Revoking a membership does not lock the user.

### Audit

Every granted and refused request is written to `appspaces_directory.access_audit`, with:

- the username (null for unidentified requests),
- the appspace id,
- the requested path,
- the outcome (`GRANTED` or `REFUSED`),
- the reason (`granted`, `no membership`, `appspace not active`, `user unknown or locked`, `appspace unknown`, `bearer token missing or invalid`, `path not mapped to a client API`),
- the appspace status at the time, and
- the client address.

If the audit write fails, the request is refused. This is fail-closed behaviour, so an unaudited request is never served.

## 9. Client configuration

A client application must:

1. Obtain an access token from the IdP for the audience `INDEFTLY_APPSPACE_AUTH_AUDIENCE`.
2. Include these claims in the token:
   - `iss`: exactly the configured issuer, including any trailing slash.
   - `aud`: contains the configured audience.
   - `sub`: the Secman username of the user.
   - `appspace_id`: the appspace UUID, canonical lower case.
   - `exp`: an expiry time in the future.
3. Sign the token with RS256 using a key whose public part is in the app's JWKS, and set the `kid` header to match.
4. Send it on every request:

   ```
   Authorization: Bearer <access token>
   ```

5. Handle the responses:

| Status | Meaning | Client action |
|---|---|---|
| `200` | Granted | Use the response. |
| `401` | Token missing, invalid, expired, or failed a check | Obtain a new token, then retry once. Do not loop. |
| `403` | Token is valid but the user is locked, not a member, or the appspace is not active | Do not retry. Ask an administrator to check membership. |
| `404` | Path not exposed (for example `/wicket/` without `ADMIN_UI`) | Do not use this path. |
| `503` | Access check unavailable | Retry later with back-off. |

Clients must not:

- send the token in a query string or cookie. Only the `Authorization` header is read,
- send Basic credentials, which are refused,
- rely on a `403` body to learn which appspaces exist (the body is always `access denied`).

### Endpoints that accept bearer

- Restful Objects: `/restful/...` (for example `/restful/services/simple.SimpleObjects/actions/listAll/invoke`, a POST with the bearer header).
- GraphQL: `/graphql` (POST with the bearer header and a GraphQL body).
- Custom REST: `/custom/simpleObjects` (GET).

Verified on 11 Dec 2026 against a fresh database:

- REST and GraphQL return only the rows of the token's appspace. Switching appspaces between requests returns the right rows each time.
- Pending appspace and locked user return `403`. No or wrong bearer returns `401`.
- Revoking a membership returns `403` on the next request. Re-granting returns `200`.

Live check (14 Dec 2026, throwaway database, HTTP only): with a valid Wicket session cookie and no bearer, `/restful/user`, `/graphql` (POST) and `/custom/simpleObjects` all return `401`. The cookie is not read by the API paths. Basic with the correct password also returns `401` alongside the cookie.

Valid bearer with a cookie (same day, throwaway RS256 key served as a local JWKS): a bearer for `sven` plus the `secman-admin` session cookie on `/restful/user` returns `200` with `userName` `sven`. The cookie is ignored. The bearer alone also returns `sven`. The audit has GRANTED rows for `sven` only.

Bearer plus cookie on `/graphql` and `/custom/` (14 Dec 2026, throwaway database, default app and 60-second app; `bearer-cookie-test.sh`, 16 checks each, both pass 16/16): with a `sven` cookie, each bearer returns its own appspace's data. A bearer for a non-member appspace or unknown user returns `403`. A cookie alone, or a malformed bearer, returns `401`. With a `secman-admin` cookie, the admin bearer for the default appspace returns `200` on both APIs, and for the second appspace `403`. The cookie does not change the identity. Not verified: the `/custom/` endpoint under the full membership matrix.

Cookie reuse across appspaces (recipe item 10, `cookie-reuse-test.sh`, 11/11 per app): one login cookie replayed with default, second-appspace and non-member tokens. Each token sees only its own appspace data, the non-member token gets `403`, and the cookie alone gets `401`. The cookie ID does not change across API calls.

Session fixation (`fixation-test.sh`): a client-chosen `JSESSIONID` is replaced at login on both apps.

Idle timeout (`idle-test.sh`, 60-second test app): after 75 seconds idle, a session redirects to `/wicket/signin`. The default 15-minute timeout was also run on 15 Dec 2026: after 960 seconds idle, the session redirects to `/wicket/signin`.

Automated checks (plan 4B step 8, 14 Dec 2026, `BearerTokenFilter_Test`, webapp suite 109 pass): a session cookie alone gets 401 with no identity; Basic with a session cookie gets 401; the Causeway bridge returns no identity for a request the filter refused; a membership removed mid-session gets 403 on the next request; each outcome on a client path writes exactly one audit row.

Scripts and saved outputs: `indeftly-appspace/indeftly-appspace-core/docs/test-evidence/2026-12-14-session-and-client-api/`.

## 10. Admin UI (Wicket)

- The Wicket Admin UI is for internal operators, not clients. It uses a server session, which clients must not have.
- It is hidden by default. `AdminUiGateFilter` returns `404` for `/wicket` and `/wicket/**` unless the `ADMIN_UI` profile is active.
- To enable it, set `SPRING_PROFILES_ACTIVE=POSTGRESQL,ADMIN_UI` on the `app` service and recreate it. The Maven profile in `webapp/pom.xml` is not changed for this.
- With `ADMIN_UI` active, `/wicket/` returns `302` to `/wicket/signin`, as recorded in the spike.
- The Admin UI does not accept bearer tokens. It uses its own login.
- Appspace selection (A2): after sign-in, an operator chooses one of their own appspaces at `/wicket/admin/appspace`.
  Until a choice is made, Admin UI work is unbound and Secman alone decides. Choosing a different appspace, or clicking
  "Clear", changes the session. The selection ends with the Wicket session (logout or timeout), or sooner when a check
  fails (section 4).
- Live check (13 Dec 2026, throwaway database, HTTP only): with no membership the dropdown offered no appspace. After a
  membership was added, a selection was GRANTED and audited. After the membership was removed, the next request ended the
  selection and audited it as REFUSED ("selection ended: no membership"). No browser was used.

## 11. Known gaps

- The identity source (IdP) is not chosen. Token issuance is not part of this app.
- Appspace roles do not exist, so the per-action check (Phase 4B step 5) uses membership only. Unbound internal work
  (`SampleJob`, Admin UI) is decided by Secman alone. The sudo role bypasses the check (Causeway behaviour, kept; controlled by provisioning via `indeftly/indeftly-appspace/indeftly-appspace-causeway-secman-core/db/postgres/check-sudo-perspective.sql`).
  The per-action check has not been exercised live on a second appspace.
- `external_subject` (IdP mapping) is not built. The pilot maps by `username` only.
- Cross-appspace isolation through the full stack (Postgres RLS with the API) is checked live only (11, 12 and 14 Dec 2026). The automated tests cover the filter and the authorizor, not the database. No automated integration test exists for this yet.
- Basic authentication is off. The cookie check on the API paths was run live on 14 Dec 2026 (401 with a session cookie alone, see section 9). A valid bearer combined with a cookie was run on `/restful/user`, `/graphql` and `/custom/` on 14 Dec 2026 (16/16 per app, both apps): the bearer identity is used and the cookie is ignored. The `/custom/` membership matrix is not run in full.
- Session idle timeout: `server.servlet.session.timeout=15m` is now set in `application.properties` (design B4). Re-tested live on 15 Dec 2026 at the default setting: session live before the wait, redirected to `/wicket/signin` after 960 s idle (`2026-12-15-idle-expiry-default-timeout`). Earlier behaviour was verified on a 60-second test app (14 Dec 2026, 75 s idle then redirect to sign-in).
- Admin UI cookies: fixed on 14 Dec 2026. `JSESSIONID` and the Wicket remember-me cookies are `HttpOnly` and `SameSite=Strict`. `AppCookieAttributesFilter` applies these to Wicket's own cookies, which Wicket does not let us configure. `Secure` is set when `DOMAINAPP_COOKIE_SECURE=true`, which is required for any HTTPS deployment (default `false` for local HTTP). Verified live with the flag off and on.
- The SQL Server equivalent (role split and TRUNCATE trigger) is not implemented.
- Per-appspace schemas and dynamic datasource selection are not implemented.
- The EclipseLink shared-cache test and the Jib image push are deferred.
- The JWKS cache lifetime and clock-skew tolerance are library defaults and have not been measured in this project.
- Admin UI appspace selection (A2) was run live once over HTTP on a throwaway database (13 Dec 2026), not in a graphical
  browser. The selection is a page, not a header control (A3 not built). The sign-in page is still Causeway's default.
- Unattended jobs (J1) were run live once against a throwaway Postgres 17 database (12-13 Dec 2026), not the dev
  database. The `appusersm_jobrunner` provisioning migrations (`V2026.12.12.11.05`, `V2026.12.12.11.10`) were applied
  first. With the default appspace listed, the job wrote two GRANTED rows (`job:sample`, ACTIVE). With an ACTIVE
  appspace that has no membership, it wrote a REFUSED row (`no membership`) and the job failed. Both runs used the
  built jar with the PostgreSQL profile on a non-standard port.