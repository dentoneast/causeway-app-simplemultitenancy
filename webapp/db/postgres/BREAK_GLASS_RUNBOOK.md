# Break-glass runbook: DBA route (open item 7, option i)

Source decision: `docs/POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md`, "Break-glass (open item 7)". The app has no
break-glass path. An urgent data fix inside an appspace is a logged DBA action run with `psql` as the migrator role.

**Status: NOT EXECUTABLE AS WRITTEN.** Two blockers, see "Known blockers" below. Do not use this runbook for an
incident until both are resolved. Do not work around them by disabling RLS or `FORCE`.

## When to use

- An incident where data in one appspace must be corrected and the application cannot do it.
- Not for routine changes. Provisioning (create, rename, suspend, archive an appspace) uses `appspace-provision.sql`.

## Rules

- Run as `appuser_migrator`, through a named DBA login. Never use the `postgres` superuser or `appuser_runtime`.
- Credentials come from the password store. Never put them in the repository, a script, or a shell history.
- Make the smallest change that fixes the problem, in one transaction.
- Do not run any of the following as part of a fix:
  - `ALTER TABLE ... DISABLE ROW LEVEL SECURITY`, `NO FORCE ROW LEVEL SECURITY`
  - `DROP POLICY`, or a policy change
  - `ALTER ROLE ... BYPASSRLS`, or any change that lets a role skip RLS
  - any grant to `appuser_runtime`

## Procedure

1. **Record the reason first.** Write down:
   - the incident or ticket reference;
   - the reason for the change;
   - the target appspace UUID and slug;
   - the expected number of rows affected.

2. **Confirm the target appspace** (as the migrator):

   ```sql
   SELECT appspace_id, slug, status
     FROM appspaces_control.appspace_registry
    WHERE slug = :'slug';
   ```

3. **Connect as the migrator:**

   ```bash
   PGPASSWORD="$PG_MIGRATOR_PASSWORD" psql -X -h <host> -U appuser_migrator -d simplemultitenancy
   ```

4. **Open a transaction and set the appspace context** (transaction-local, so it ends at commit or rollback):

   ```sql
   BEGIN;
   SELECT set_config('app.current_appspace', '<appspace-uuid>', true);
   ```

   Note: setting this value does not by itself let the migrator see rows. See blocker 1.

5. **Make the smallest fix.** Run one statement with a `WHERE` clause that includes `appspace_id`, for example:

   ```sql
   UPDATE simple.simpleobject
      SET name = '<corrected value>'
    WHERE appspace_id = '<appspace-uuid>'
      AND id = <id>;
   ```

   Check the row count against the expected value from step 1. If it differs, run `ROLLBACK;`.

6. **Write the audit row in the same transaction.** Target: the append-only audit table from the identity section,
   step 8. **That table does not exist yet (blocker 2).** Once it exists, the row must hold:

   | Field | Value |
   |---|---|
   | operator | `DBA` (the action's operator, per the plan) |
   | action | `BREAK_GLASS_SQL` |
   | target appspace | UUID and slug |
   | reason | the reason and ticket reference from step 1 |
   | statement | the SQL that changed the data (or a reference to this session) |
   | rows affected | the count from step 5 |
   | client address | the DBA workstation or bastion address |
   | result | `COMMITTED` or `ROLLED_BACK` |
   | time | the commit time (UTC) |

   Do not commit without the audit row.

7. **Commit or roll back:**

   ```sql
   COMMIT;   -- or ROLLBACK;
   ```

8. **Verify.** Re-run the check in step 2 and the data query from step 5. Confirm the change matches the intent.

9. **Post-incident review.** Within the review period set by the incident process:
   - compare the audit row with the ticket;
   - confirm no other rows changed;
   - record the review in the plan's revision log.

## Known blockers

### Blocker 1: the migrator cannot see or change appspace rows

The policy `appspace_isolation_policy` on `simple.simpleobject` is `FOR ALL TO appuser_runtime`. The table has
`FORCE ROW LEVEL SECURITY`, so the table owner (`appuser_migrator`) is subject to RLS. No policy applies to the
migrator, so it gets no rows, and its `UPDATE` and `DELETE` match nothing. The plan records this result
(phase 3, "Consequence"). Setting `app.current_appspace` does not change it, because the policy does not name the
migrator.

So step 5 cannot reach the data as written. Options, none chosen:

- (a) The DBA sets the role for the fix with `SET ROLE appuser_runtime` (needs a grant from the migrator to the runtime
  role, or a superuser session). The fix then runs as the runtime role, not the migrator. This departs from the
  "run as migrator" rule and must be recorded as a decision.
- (b) Add a second policy `TO appuser_migrator` with a narrow `USING` clause. This adds access for the migrator, so it is a
  policy change, which the rules above forbid during an incident. It would need its own decision and review.
- (c) Break-glass is not usable for row fixes. The fix is to correct the application, or to run a planned migration with
  the appspace context set, outside an incident.

Decision needed before this runbook is used.

### Blocker 2: the audit table does not exist

Identity section, step 8 (append-only audit table in a separate schema, not under RLS) is not built. Step 6 cannot
write the required `BREAK_GLASS_SQL` row until the table exists. Until then, a break-glass action has no audit row,
which the plan requires.

## Change log

- Draft created (runbook). Not reviewed. Not tested on a running database.
