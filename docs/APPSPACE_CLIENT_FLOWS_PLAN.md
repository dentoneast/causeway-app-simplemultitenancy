# Client flows: phased plan (proposal)

Status: proposal, 18 Dec 2026. Nothing in this document is implemented. Companion to
[APPSPACE_IDENTITY_TOKEN_IMPLEMENTATION_PLAN.md](APPSPACE_IDENTITY_TOKEN_IMPLEMENTATION_PLAN.md), which covers tokens and
the API. This document covers the user-facing flows: visitor onboarding, sign-in, password reset, appspace selection,
and the screens for the Causeway web UI and the iOS and Android apps. The queue position is in
[00-NEXT-ACTIONS.md](00-NEXT-ACTIONS.md), item 11 (decisions) and item 12 (build).

## 1. Scope and current state

Three client types use the app:

- **Causeway web UI** (Wicket viewer in `webapp`). Uses a server-side session and cookies (HttpOnly, SameSite=Strict).
  The remember-me cookie gets the same attributes from `AppCookieAttributesFilter`. It does not use a bearer token.
  Session cookie `Secure` is set by `DOMAINAPP_COOKIE_SECURE`.
- **iOS app** and **Android app**. Use the bearer tokens from the identity plan (login token, then appspace token).
- **Other web clients** (if any). Follow the same token path as the mobile apps. Decide in C5 whether a separate SPA is
  needed.

What the code shows today (checked in `webapp`, `indeftly-appspace-causeway-core`, `indeftly-appspace-causeway-secman-core`):

- Password sign-in through Secman's authenticator, and session and remember-me cookies.
- Cookie attributes and the `Secure` flag (with a test in `CookieSecureConfig_Test`).

Not found in the code, so they are **not** built:

- Visitor self-registration, invitation, or email verification.
- Password reset.
- Account lockout after failed sign-ins (not confirmed either way; check in C0).
- Membership request or approval. Memberships are rows in `appspaces_directory.appspace_membership`, created by hand.
- An appspace picker after sign-in in the web UI.
- Mobile screens or token storage.

Whether Secman or Causeway already provides sign-in pages, password reset or lockout is **not verified**. C0 checks this first.

## 2. Decisions needed

Recommendations are not decisions. Each one needs a recorded answer before the phase that depends on it.

| # | Decision | Options | Recommendation | Needed by |
|---|---|---|---|---|
| CF1 | Visitor registration | (a) none: an administrator creates the Secman user; (b) invitation link from an administrator; (c) open self-registration with email verification | (a) for the pilot, then (b). Do not open (c) until email delivery and abuse controls exist | C2 |
| CF2 | Who grants membership | (a) platform administrator only; (b) appspace administrator; (c) request and approve | (a) for the pilot. (b) needs the role model (parent step 7, deferred) | C2 |
| CF3 | Password reset | (a) none, administrator resets; (b) emailed single-use link, expires after 30 minutes | (a) for the pilot, (b) before any external user | C3 |
| CF4 | Web UI sign-in mechanism | (a) keep the Causeway server session; (b) move the web UI to bearer tokens | (a). The web UI stays on sessions, and the API uses tokens | C1 |
| CF5 | Mobile token storage | iOS Keychain, Android Keystore; access token in memory only; no tokens in logs, backups or screenshots | Record as a requirement | C5 |
| CF6 | Appspace selection in the web UI | (a) picker after sign-in, stored in the session; (b) appspace in the URL slug | (a) for the session, with the slug only in the API. Decide before C4 | C4 |
| CF7 | Sign-out and session end | Server-side session invalidation; logout revokes the refresh token family | Both. Logout must clear the remember-me cookie | C1, C5 |
| CF8 | Failed sign-in limit | Lock after N failures for M minutes, or delay only | Recommended: lock after 5 failures for 15 minutes, with the same message for a locked and an unknown account | C1 |
| CF9 | Where mobile client code lives | (a) a new repository; (b) a folder in the app repo | Not decided. Needed before C5 starts | C5 |

## 3. Phases

Each phase has a goal, the work, the files likely to change (confirmed in C0), and a done condition. Dependencies are
listed in the header of each phase.

### Phase C0: read-only spike

Depends on: nothing. Can run now.

Goal: find out what Secman and Causeway already provide, so the later phases build on facts.

Work:
1. Check whether Causeway's sign-in page, Secman's authenticator, or any Secman library offers: registration, password
   reset, lockout, and a password change page. Record each as provided, configurable, or absent.
2. List the screens the Causeway Wicket viewer generates for sign-in and sign-out, and what the user sees on failure.
3. Check how the web UI would show a list of appspaces (existing Causeway menus or a custom page).
4. Record answers to CF1 to CF9, or confirm the recommendation.

Done when: a short spike note exists in this folder, and every decision in section 2 is answered or has a
recommendation the user has accepted.

### Phase C1: web UI sign-in and sign-out

Depends on: C0; CF4, CF7, CF8.

Goal: the Causeway web UI signs users in and out safely.

Work:
1. Sign-out invalidates the server session and clears the remember-me cookie.
2. Set a session timeout and confirm the cookie attributes (`Secure` when `DOMAINAPP_COOKIE_SECURE=true`).
3. Apply the lockout rule from CF8, if C0 shows Secman does not already provide it.
4. Use the same message for a wrong password, an unknown user and a locked account.

Files (likely): `webapp` security configuration; `AppCookieAttributesFilter`; Secman configuration if lockout is added there.

Done when: tests show that sign-out ends the session and removes the remember-me cookie; that the user is locked after
N failures and unlocked after M minutes; and that the three failure cases return the same text.

### Phase C2: access onboarding (visitors and memberships)

Depends on: C1; CF1, CF2.

Goal: an administrator can create a user and grant that user access to an appspace, without database access.

Work:
1. For CF1(a): an administrator screen (Causeway action or Wicket page) that creates the Secman user and sets a
   temporary password that must be changed at first sign-in.
2. For CF1(b): an invitation with a single-use token (stored as a hash, expires after 7 days) and an accept page.
3. Membership grant and revoke through a `SECURITY DEFINER` function in `appspaces_directory`, owned by the migrator. The
   runtime role gets execute only. No direct write to `appspace_membership`.
4. Record each grant and revoke. `access_audit` records access decisions, not administrative changes, so decide whether
   a separate admin audit table is needed (new decision, add to section 2 if so).

Files (likely): `webapp` admin pages or actions; `indeftly-appspace-core` (grant and invitation services); core
migration in `db/appspace/POSTGRESQL`.

Done when: a user created by the administrator can sign in and sees only the granted appspace; an invitation is accepted
once and then refused; a revoked membership stops access at the next sign-in and at the next request (identity phase 3).

### Phase C3: password reset

Depends on: C1; CF3.

Goal: a user who forgets a password can set a new one, without revealing which accounts exist.

Work:
1. The request page shows the same message whether or not the account exists.
2. The reset token is random, stored as a hash, single use, and expires after 30 minutes.
3. A successful reset revokes all refresh tokens for the user (identity phase 4).
4. Email delivery is configured outside the code (no credentials in the repo).

Files (likely): `webapp` pages; Secman password change; `indeftly-appspace-core` token store; configuration.

Done when: tests show the same response for a known and an unknown account; a reset token works once and expires; a reset
revokes the user's refresh tokens.

### Phase C4: appspace selection in the web UI

Depends on: C1; CF6; identity phases 2 and 3 (for the API side of the same rules).

Goal: a user who belongs to several appspaces chooses one, and the web UI never shows another appspace's data.

Work:
1. After sign-in, list the appspaces where the user is a member and `ACTIVE`. This needs a list function in
   `appspaces_directory` (new migration), because `func_check_access` checks one appspace at a time.
2. Selecting an appspace stores it in the session and sets `app.current_appspace` for each request (`AppspaceRequestContext`,
   identity phase 3).
3. Switching appspace clears the cached view and any open forms from the previous one.
4. A suspended or removed appspace drops out of the list and any open session on it is refused on the next request.

Files (likely): `webapp` picker page; `indeftly-appspace-causeway-core` session wiring; directory migration.

Done when: a user with two memberships sees only the selected appspace's rows; switching changes the rows; a removed
membership removes the appspace from the list and refuses the next request.

### Phase C5: iOS and Android app flows

Depends on: identity phases 1 to 4 (items 2, 5, 6, 7 in the index); CF5, CF7, CF9.

Goal: the mobile apps sign in, stay signed in, switch appspace and sign out, using the token design in the identity plan.

Work (the same flow on both platforms):
1. Sign-in screen calls the login endpoint (identity phase 1) and stores the refresh token in the Keychain or Keystore
   (CF5). The access token stays in memory.
2. On a `401`, call refresh once. If refresh fails, return to sign-in and clear the stored tokens.
3. Appspace picker calls the exchange endpoint (identity phase 2). On switch, discard all cached data from the previous
   appspace.
4. Sign-out calls the revoke endpoint (CF7), then deletes the stored tokens.
5. Mobile clients are not subject to CORS (identity phase 6). Do not rely on it for security.
6. Keep the same error texts as the web UI (C6).

Files: decided under CF9.

Done when: a manual test script (sign-in, refresh, expiry, switch, removed membership, sign-out) passes on iOS and Android,
and the record is kept in `docs/test-evidence/`.

### Phase C6: error and empty states

Depends on: C1 to C5 for the states they produce.

Goal: each state a user can reach has a clear, consistent message.

States:
- wrong password, unknown user, or locked account (one message);
- no membership in any appspace;
- suspended appspace;
- expired session or refresh token;
- invitation used or expired (C2);
- reset link used or expired (C3).

Work: messages in `translations.po` (the webapp already has it), with a test per state. Do not show whether an account exists.

Done when: each state has a test or a recorded manual check.

## 4. Risks

- **Account enumeration** through registration, reset or lockout messages. Same text and same timing for known and unknown
  accounts (C1, C3).
- **Password sign-in on mobile** is weaker than PKCE (identity plan D2). Lockout (CF8) and reset (CF3) matter more
  because of it.
- **Administrative changes are not audited** by `access_audit` (C2, item 4).
- **Two rule sets:** the web UI and the API must apply the same membership check. Use the same function for both.
- **Scope creep:** self-registration (CF1(c)) brings email delivery, abuse controls and support work. Not for the pilot.

## 5. Out of scope

- Social sign-in and external OIDC (identity plan, later).
- Single sign-on with other systems.
- Marketing or public pages.
- Visual design of the mobile apps.

## 6. Open items for the user

1. Confirm CF1 and CF2 for the pilot (recommended: administrator-created users and administrator-granted memberships).
2. Confirm CF9 (where the mobile client code lives) before C5.
3. Confirm that C0 (read-only spike) may start.
