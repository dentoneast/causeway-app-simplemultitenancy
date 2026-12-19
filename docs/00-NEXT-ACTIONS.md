# Next actions (ordered index)

Status: 18 Dec 2026. This is the single queue for the multi-appspace work. Items are listed in the order they should be
resolved. Each item links to the document that holds its detail. No other document is renamed by this index.

How to use: work the lowest-numbered item whose status is `open`. When an item closes, change its status to `done`,
add the date, and add the commit id. When a new task comes up, add it at the end with the next number, or insert it
and renumber the open items below it.

## Queue

| # | Item | Status | Detail (source) | Next step |
|---|---|---|---|---|
| 1 | Accept the phase 0 review (Causeway bearer spike) | open | [APPSPACE_IDENTITY_TOKEN_IMPLEMENTATION_PLAN.md](APPSPACE_IDENTITY_TOKEN_IMPLEMENTATION_PLAN.md) §3 Phase 0, §6; spike note [APPSPACE_CAUSEWAY_BEARER_SPIKE.md](APPSPACE_CAUSEWAY_BEARER_SPIKE.md) | Review the spike note. Fix the §6 wording: item 2 asks to confirm that phase 0 may start, but phase 0 is already marked done, pending review |
| 2 | Build phase 1: pilot token issuance and refresh | open, blocked by 1 | Identity plan §3 Phase 1; decisions D1, D2, D3, D6 recorded in §2 | Login endpoint with Secman credentials; refresh table (hash only, migration in core); rotation and reuse detection; verifier change for finding F1 (login audience accepted only on exchange and refresh paths). D4 (lifetimes) and D7 (refresh storage) are recommended but not recorded as decided: confirm them first |
| 3 | Reconcile the parent open items | open | [POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md](POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md), revision log entries of 16 and 17 Dec 2026 | The 17 Dec entry lists items that the 16 Dec entry already closed or decided (sudo bypass, break-glass, RLS script run). Make one current list. Still open per the 16 Dec entry: `external_subject` (deferred) and the break-glass named owner (not filled in). Also check: membership query cost (not measured), cookie `Secure` default, cookie-path grace and expiry, bridge behavioural test, RLS script in CI (no `.github` workflow) |
| 4 | Fix the stale status in the Secman proposal | open | [APPSPACE_SECMAN_SUBPROJECT_PROPOSAL.md](APPSPACE_SECMAN_SUBPROJECT_PROPOSAL.md) header and §7 | The header says "Not yet moved" and §7 says "not yet run". The move is committed (`4d3cba9`). Update both lines and record the test result from the move |
| 5 | Build phase 2: appspace token exchange and switching | open, after 2 | Identity plan §3 Phase 2 | Exchange endpoint; extend `func_check_access` to return `membership_version` (new migration, do not edit the old one) |
| 6 | Build phase 3: per-request check and membership query cost | open, after 5 | Identity plan §3 Phase 3, decision D5 | Per-request check; measure the lookup cost on seed data and record it (this closes the parent "membership query cost" item) |
| 7 | Build phase 4: refresh and revocation | open, after 6 | Identity plan §3 Phase 4 | Refresh re-checks membership and status; audit refusals |
| 8 | Build phase 5: audit wiring | open, after 7 | Identity plan §3 Phase 5 | Call `func_record_access` for exchanges, refusals and refused refreshes; test that the runtime role cannot change audit rows |
| 9 | Build phase 6: CORS and transport | open, after 8 | Identity plan §3 Phase 6, decision D8 | CORS allow-list from configuration; caching headers; `DOMAINAPP_COOKIE_SECURE=true` where tokens are served |
| 10 | Build phase 7: tests and CI | open, after 9 | Identity plan §3 Phase 7 | Tests listed per phase; bridge behavioural test; run `05-rls-isolation-test.sql` in CI |
| 11 | Decide the client-flow decisions CF1 to CF9 | open | [APPSPACE_CLIENT_FLOWS_PLAN.md](APPSPACE_CLIENT_FLOWS_PLAN.md) §2, §6 | Confirm CF1 (visitor registration) and CF2 (membership grants) for the pilot. Confirm CF9 (mobile code location) before item 17. Recommendations are not decisions |
| 12 | Build client-flow phase C0: read-only spike | open, can run now | Client flows plan §3 Phase C0 | Find what Secman and Causeway already provide for sign-in, registration, reset and lockout. Answer CF1 to CF9 from the findings |
| 13 | Build client-flow phase C1: web UI sign-in and sign-out | open, after 12 and CF4, CF7, CF8 | Client flows plan §3 Phase C1 | Sign-out clears session and remember-me cookie; lockout; same failure message |
| 14 | Build client-flow phase C2: access onboarding | open, after 13 and CF1, CF2 | Client flows plan §3 Phase C2 | Admin creates users and grants memberships through `SECURITY DEFINER` functions; decide whether admin changes need their own audit table |
| 15 | Build client-flow phase C3: password reset | open, after 13 and CF3 | Client flows plan §3 Phase C3 | Single-use hashed reset token; same message for known and unknown accounts; reset revokes refresh tokens |
| 16 | Build client-flow phase C4: appspace selection in the web UI | open, after 13, CF6, and identity item 6 (phase 3) | Client flows plan §3 Phase C4 | List function in `appspaces_directory` (new migration); selection stored in session; switch clears the previous view |
| 17 | Build client-flow phase C5: iOS and Android flows | open, after identity items 2, 5, 6, 7 (phases 1 to 4), CF5, CF7, CF9 | Client flows plan §3 Phase C5 | Keychain or Keystore storage; refresh once on 401; switch discards cached data; manual test evidence in `docs/test-evidence/` |
| 18 | Build client-flow phase C6: error and empty states | open, after C1 to C5 | Client flows plan §3 Phase C6 | One message per state; messages in `translations.po`; a test or recorded check per state |

## Decisions pending (not blocking the queue above)

- **Push the local `indeftly-appspace` commits** `adb8e60` and `29cd108` to origin. Not decided. The commit `4d3cba9` is also local. Confirm the push set.
- **Re-run the live PostgreSQL checks** (`05`, `06`, `07` scripts). The 16 Dec run of `05` passed. The 18 Dec run was reported but its output is not kept in the repo. Re-run only if evidence is needed for item 3.

## Reference documents (not task lists)

- [MULTITENANCY_IMPLEMENTATION_RECIPE.md](MULTITENANCY_IMPLEMENTATION_RECIPE.md): how-to, and §8 "Known gaps".
- [SECURITY_TOKEN_INFRASTRUCTURE.md](SECURITY_TOKEN_INFRASTRUCTURE.md): background.
- [2026-12-02a eclipselink multitenancy with postgresql rls.md](2026-12-02a%20eclipselink%20multitenancy%20with%20postgresql%20rls.md): background.
- [2026-12-04a how to create a postgresql on-superuser application role.md](2026-12-04a%20how%20to%20create%20a%20postgresql%20on-superuser%20application%20role.md): a saved article, not a plan.

## Change log

- 18 Dec 2026: index created with the order proposed in the prior turn. The user confirmed the index and no renames; the order and item 4 were not separately confirmed. No other documents changed.
- 18 Dec 2026: added items 11 to 18 for the new client flows plan (`APPSPACE_CLIENT_FLOWS_PLAN.md`), including the Causeway web UI phases C0 to C6. Items 1 to 10 are unchanged.
