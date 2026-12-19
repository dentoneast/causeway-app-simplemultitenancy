# Phase 0 spike: Causeway bearer path (read-only)

Date: 18 Dec 2026. Parent: [POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md](POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md).
Proposal: [APPSPACE_IDENTITY_TOKEN_IMPLEMENTATION_PLAN.md](APPSPACE_IDENTITY_TOKEN_IMPLEMENTATION_PLAN.md), Phase 0.

Scope: read-only. No code, schema or configuration changed. Sources read: `indeftly-appspace-core`,
`indeftly-appspace-causeway-core`, the app `webapp/src/main/resources`, and the Causeway 3.6.0 source jars in the local
Maven cache (extracted to `/tmp/causeway-src-3.6.0`, outside the repos).

## 1. Request path today

Order for a `/restful`, `/graphql`, `/custom` or `/api` request:

1. `BearerTokenFilter` (core, highest precedence). Reads `Authorization: Bearer`. `BearerTokenVerifier` accepts only
   RS256 from a JWKS URL, checks `iss`, a single `aud`, `sub`, `exp`, and a required `appspace_id` canonical UUID.
2. `AppspaceAccessGate.decide(user, appspace, method, path, client)` runs on every request. It calls
   `func_check_access` and refuses unknown or locked users, unknown appspaces, no membership, unprovisioned or
   non-ACTIVE appspaces, expired plans, and writes in grace. So per-request membership and status (D5a) already exist.
3. On a grant the filter sets request attributes `auth.verifiedUser` and `auth.verifiedAppspace`, then
   `AppspaceRequestContext.bind(appspaceId)`.
4. Causeway's `CausewayRestfulObjectsInteractionFilter` calls `CausewayBearerTokenAuthenticationStrategy.lookupValid`,
   which reads only `auth.verifiedUser` and calls `AuthenticationManager.authenticate(...)`.
5. `CausewayBearerAuthenticator` matches the username exactly, requires an unlocked Secman user, and opens an
   interaction. There is no password check.

## 2. Do custom claims reach the request?

| Claim | Reaches the request? | How |
|---|---|---|
| `sub` | Yes | Only as `auth.verifiedUser`. Causeway sees the username, nothing else. |
| `appspace_id` | Yes | Only as `auth.verifiedAppspace` (UUID), read by the filter and the RLS hook. Causeway does not read it. |
| `membership_version` | **No** | `VerifiedToken` has only `(user, appspaceId)`. `func_check_access` returns `(is_member, appspace_status, valid_until, grace_days)` and no version. |
| `iat`, `kid`, other claims | No | Verified (signature, `exp`) but not propagated. |

Conclusion: `membership_version` needs three changes. Extend `VerifiedToken`, extend `func_check_access` in a new
migration (the old one is not edited), and have the gate compare the versions.

## 3. Does Causeway assume a server session on the REST path?

- **HTTP session: no, on the bearer path.** `CausewayRestfulObjectsInteractionFilter` never calls `getSession()`. The
  only `getSession()` in the Restful Objects viewer is in `AuthenticationStrategyAbstract.getHttpSession`, which is used
  by `AuthenticationStrategyUsingSession`. The app sets the strategy to `CausewayBearerTokenAuthenticationStrategy`, so
  that session strategy is not used. `bind()` is a no-op. `invalidate()` sends 401.
- **Causeway's own per-request state: yes.** `AuthenticationManager` keeps a map `userByValidationCode`. Each
  successful `authenticate()` adds an entry. Entries are removed only in `closeSession()`. The only caller of
  `closeSession()` is `UserResourceServerside` (the REST user logout). The bearer path never calls it, so one entry
  stays for each authenticated request until the JVM restarts.
  - Not a session, but a stateful leak on a stateless path.
  - **Verified 18 Dec 2026** against all Causeway 3.6.0 sources in the local Maven cache. `closeSession` has one caller
    (`UserResourceServerside`, the REST logout). `CausewayBearerTokenAuthenticationStrategy.lookupValid` calls
    `authenticate` on every bearer request, so the leak is in the current code, not only a phase 3 item.
    - **Fix (F3, commit `0d0f303` in causeway-core):** `CausewayBearerSessionFilter` calls
      `authenticationManager.closeSession(user)` in `finally`, after the chain has run. The bearer path keeps no state, so
      this is safe. Measured in process (18 Dec 2026, `CausewayBearerSessionFilter_MapGrowth_Test`, real
      `AuthenticationManager`, 10,000 bearer `authenticate()` calls): without the filter the map holds 10,000 entries;
      with the filter it holds 0 after the run and never more than 1 at a time. This is not a live load test against
      the running app or the database; that run is still open.
- **Admin UI (Wicket) sessions** are unaffected. The app sets `server.servlet.session.timeout=15m` and cookie flags for
  them. The bearer path does not use them.

## 4. Login token conflicts with the current verifier

The phase 1 login token has no `appspace_id`, but `BearerTokenVerifier` requires it. `/api/v1/appspaces/{slug}/token` is
under `/api/**`, so the current filter would refuse the exchange request with 401 before the handler runs. The verifier
also accepts only one `aud`.

Change needed (phase 1 and 2):
- Two audiences, or two verifiers: a login audience accepted only by the exchange and refresh paths, and an appspace
  audience accepted by the API. Reject a login token on the API and an appspace token on the exchange.
- The filter needs a branch for the exchange and refresh paths that verifies the login token and skips `gate.decide`
  (there is no appspace yet). All other `/api/**` paths keep the current behaviour.

## 5. Password login (D1, D2)

Causeway 3.6.0 supplies `AuthenticationRequestPassword`. `AuthenticatorSecman` (secman integration) accepts it, requires
an unlocked user, and checks the raw password against the stored encoded password. So the pilot login endpoint can call
`AuthenticationManager.authenticate(new AuthenticationRequestPassword(name, password))`. It gets an `InteractionContext`
or null. The same `userByValidationCode` entry is created, so the login endpoint must also call `closeSession` after the
token is issued.

No login rate limit was found in the code read. Add one in phase 1 (accepted pilot risk, see the proposal section 4).

## 6. Signing keys (D3)

`BearerTokenVerifier` fetches keys from `indeftly.appspace.auth.jwk-set-uri` with `RemoteJWKSet` (2 s timeouts) and
fails closed when the URI, issuer or audience is blank. For tokens Causeway issues itself, phase 1 must publish the
public key(s) at that URI, selected by `kid`. Keep the private key out of the repo, as the proposal says.

## 7. CORS and cache headers (D8, phase 6)

No CORS configuration and no `Cache-Control` or `Vary` handling was found in the app or core code read. Phase 6 starts
from zero.

## 8. Files for later phases (confirmed)

- `indeftly-appspace-core`: `auth/BearerTokenVerifier.java`, `filter/BearerTokenFilter.java`,
  `access/AppspaceAccessGate.java`, `access/JdbcAppspaceAccessStore.java`, `AppspaceAutoConfiguration.java` (registers
  the verifier and filter as beans), and `db/appspace/POSTGRESQL` for the new migrations.
- `indeftly-appspace-causeway-core`: `causeway/auth/CausewayBearerTokenAuthenticationStrategy.java`,
  `CausewayBearerAuthenticator.java`, `CausewayBearerAuthenticatorConfig.java`.
- App: `webapp/src/main/resources/config/application.properties` (strategy class, `jwk-set-uri`, `issuer`, `audience`).
- Correction to the proposal: the app has no Spring Security or web security config class. The filters are registered by
  `AppspaceAutoConfiguration`. The existing `/custom/simpleObjects` endpoint in `CustomController` is reached through
  the filter.

## 9. Findings

| # | Finding | Effect | Phase |
|---|---|---|---|
| F1 | Verifier requires `appspace_id` and one `aud` | Login token refused on the exchange path | 1, 2 |
| F2 | `membership_version` not returned or propagated | Revocation by version cannot be checked | 2, 3 |
| F3 | `AuthenticationManager` map grows per bearer request (`closeSession` never called on the bearer path). Verified 18 Dec 2026 | Memory growth until restart, in the current code | Fixed 18 Dec 2026 in causeway-core commit `0d0f303` (`CausewayBearerSessionFilter`). In-process measurement done (10,000 requests: 10,000 entries without the filter, 0 with it). Live load run still open |
| F4 | No login rate limit | Password guessing on the pilot login | 1 |
| F5 | No CORS or cache headers | Phase 6 starts from zero | 6 |

## 10. Decisions (phase 0 record)

- **D1 and D2:** password login over HTTPS for the pilot, Causeway-issued JWT. Recorded 18 Dec 2026, unchanged.
- **D3:** asymmetric keys with `kid`. Recorded 18 Dec 2026, unchanged. Consistent with the RS256-only verifier.
- **D6:** split. Framework-neutral token code in `indeftly-appspace-core`, Causeway wiring in
  `indeftly-appspace-causeway-core`. Consistent with the current layout: the filter and verifier are in core, and the
  Causeway strategy and authenticator are in causeway-core.
- **F3 fix placement:** approved 18 Dec 2026. Done in causeway-core, not the core filter, because `AuthenticationManager`
  is Causeway-specific (D6). `CausewayBearerSessionFilter` calls `closeSession` in `finally`.

## 11. Other files read (recovery pass, 18 Dec 2026)

- `AppspaceRequestContext`: three sources in order: the thread binding, the verified request attribute, then the Wicket
  session selection (A2). A bearer-verified request is not affected by the session source.
- `AdminUiGateFilter`: returns 404 for `/wicket/**` unless the `ADMIN_UI` profile is active. Highest precedence.
- `CausewayAppspaceAuthorizorConfig`: an `AuthorizorChooser` selects `CausewayAppspaceAuthorizor`. It fails at startup
  when that bean is absent.
- The gate interceptor named in the plan (`GraphQlVerifiedUserInterceptor`) does not exist. The GraphQL bridge is
  `CausewayGraphQlUserMementoProvider` in `indeftly-appspace-causeway-core`.
- No Spring Security or web security config class exists in the webapp (confirmed).
- `CausewayBearerTokenAuthenticationStrategy.bind` is a no-op override (confirmed).

## 12. Done check

- Spike note written (this file).
- D1, D3 and D6 recorded in the proposal.
- Parent steps 3 and 8 corrected (see the parent revision log).
- No code or schema changed in this phase.
- Secman sub-project proposal: `APPSPACE_SECMAN_SUBPROJECT_PROPOSAL.md` (option B and S1 to S3 confirmed 18 Dec 2026;
  nothing moved yet, the move is step 7).
- F3 fix committed in causeway-core `0d0f303`. In-process measurement done (18 Dec 2026). Live load run still open.
