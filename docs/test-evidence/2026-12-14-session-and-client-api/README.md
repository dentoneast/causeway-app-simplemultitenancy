# Session and client API checks (14 Dec 2026)

Scripts and saved outputs for Phase 4B step 6 and recipe checklist items 9 and 10. All runs used a throwaway
PostgreSQL database and a local RS256 key. No dev database and no production secret was used.

## Fixtures (not part of the application)

| File | Purpose |
| --- | --- |
| `mk.py` | Creates a throwaway RSA key in `/tmp/b4`, writes the public JWKS (`mk.py jwks`), and mints tokens (`mk.py token SUB APPSPACE`). |
| `start-app.sh` | Starts the built webapp jar with the `POSTGRESQL,ADMIN_UI` profiles on a given port. Sources an env file (`/tmp/b4/app.env`, not copied) that holds the datasource password. |
| `bearer-cookie-test.sh` | 16 checks: bearer plus session cookie on `/custom`, `/graphql` and `/restful`. |
| `admin-cookie-test.sh` | `secman-admin` cookie with bearers for each appspace. |
| `cookie-reuse-test.sh` | Recipe item 10: one login cookie replayed across appspaces (11 checks). |
| `fixation-test.sh` | Session fixation: a client-chosen `JSESSIONID` is replaced at login. |
| `idle-test.sh` | Session ID changes at login; idle expiry after `WAIT` seconds (default 75 on a 60-second timeout app). |

Inputs the scripts expect:
- JWKS served on `127.0.0.1:8097` from `/tmp/b4/www` (`mk.py jwks`, then a static server on that port).
- Issuer `https://idp.local.test/`, audience `simplemultitenancy-api`.
- Throwaway PostgreSQL on `127.0.0.1:36433`, database `simplemultitenancy`, seeded with `sven` (members of both
  appspaces `00000000-...-0001` and `...-0002`) and `secman-admin` (default appspace only).
- `/tmp/b4/throwaway-login.pw` holds the throwaway login password (mode 600). It is not stored here.
- `/tmp/jwt-verify/acme.uuid` holds the UUID of an appspace with no membership for `sven`.
- Apps: default timeout on port 38080, and a copy started with `--server.servlet.session.timeout=60s` on port 38082.

## Results

| Output | Script | Default app (38080) | 60-second app (38082) |
| --- | --- | --- | --- |
| `bc-*.txt` | `bearer-cookie-test.sh` | 16/16 | 16/16 |
| `admin-cookie-*.txt` | `admin-cookie-test.sh` | see file | see file |
| `cookie-reuse-*.txt` | `cookie-reuse-test.sh` | 11/11 | 11/11 |
| `fixation-*.txt` | `fixation-test.sh` | regenerated: yes | regenerated: yes |
| `idle-38082.txt` | `idle-test.sh 38082 75` | not run | after 75 s: redirect to `/wicket/signin` |

Notes:
- `alice` in `bearer-cookie-test.sh` is a token subject with no user in the throwaway database. The 403 result
  therefore covers an unknown subject, not a user who exists with no membership.
- The 30-minute default timeout on the default app was not waited out. The code now sets `server.servlet.session.timeout=15m`
  (design B4). The re-run of the idle test on a 15-minute app is deferred; see the security document, section 11.
