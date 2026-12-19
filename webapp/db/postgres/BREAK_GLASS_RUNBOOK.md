# Break-glass runbook (PostgreSQL)

> Naming note (18 Dec 2026): the directory schema `appspaces_control` is renamed to `appspaces_directory` (migration `V2026.12.19.10.00`, PostgreSQL only). The text uses the current name. References to the old name are historical (dated 6 to 17 Dec 2026): commits, migration file names, and the SQL Server profile, which is not renamed.

Plan reference: `docs/POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md`, "Break-glass (open item 7)". Decision: option (i), with
the controls below. Scope: the PostgreSQL profile only. The SQL Server audit table exists in schema `appspaces_control`
(confirmed 9 Dec 2026), but this procedure is not written for SQL Server. Deferred gaps on SQL Server: no TRUNCATE
trigger, and no role split (the trigger rejects UPDATE and DELETE for every login, but TRUNCATE is not covered, so
TRUNCATE rights on that schema must be limited to DBAs).

## Definition

A **break-glass** action is a documented, audited, human-initiated exception. A named DBA runs one SQL statement as the
migrator role to restore service during an incident, in a case the application cannot handle.

It is not a normal path. It is not used for routine data changes, provisioning, schema changes, role changes, or
bypassing the audit table. Each use must:

1. Be initiated by a named DBA. Shared accounts are not allowed.
2. Be enabled per transaction. The migrator policy on `simple.simpleobject` allows a row only when an `INTENT` row
   exists in `appspaces_directory.break_glass_audit` for the same transaction and appspace.
3. Write an audit row (`action = BREAK_GLASS_SQL`, `outcome = INTENT`) before the fix statement runs.
4. Use the smallest statement that restores service.
5. Never disable RLS or `FORCE ROW LEVEL SECURITY` on any table.

## Controls in the database

- `appspaces_directory.break_glass_audit` is append-only. The runtime role has no access. The migrator role has SELECT and
  INSERT only. Triggers reject UPDATE, DELETE and TRUNCATE for every role.
- `break_glass_migrator_policy` on `simple.simpleobject` is the gate. The runtime policy (`appspace_isolation_policy`) is
  unchanged.
- A ROLLBACK removes the INTENT row together with the fix. A rolled-back attempt leaves no row in the audit table. It must
  be recorded on the incident ticket (see Procedure, step 7).

## Preconditions

- Migrations `V2026.12.09.10.00` and `V2026.12.09.10.05` are applied. Check with `04-verify.sql`: the audit triggers
  exist, the migrator has no UPDATE, DELETE or TRUNCATE on the audit table, and the policies are listed.
- psql 15 or later on the bastion (the script uses `\if`).
- An incident or ticket reference. This is not a second-person approval. There is no approval step in the pilot (see
  the plan, "Break-glass (open item 7)", decision of 16 Dec 2026).
- The migrator credentials, taken from the vault for this incident. Do not use the runtime credentials.

## Procedure

Use a copy of `break-glass-fix.sql` for each incident. Edit only the statement marked `FIX`.

1. **Record the reason.** Write the incident reference, the symptom, and the planned statement on the ticket before you
   connect.
2. **Confirm the appspace.** Look up the slug and UUID with the registry (read-only, run as the migrator):

   ```sql
   SELECT appspace_id, slug, status FROM appspaces_directory.appspace_registry WHERE slug = '<slug>';
   ```

   Stop if no row or more than one row comes back.
3. **Check the rows you expect to change.** Run the same `WHERE` clause as a SELECT. Note the count. Set
   `expected_rows` to that count. If the count differs when the fix runs, the transaction rolls back.
4. **Run the script.** Use your named DBA operator name and the ticket reference:

   ```bash
   psql -X -h <host> -U appuser_migrator -d simplemultitenancy \
     -v operator='<named-dba>' -v ticket='INC-1234' -v reason='<one-line reason>' \
     -v appspace='<appspace-uuid>' -v expected_rows=1 \
     -v new_name='<corrected value>' -v row_id=42 \
     -f break-glass-fix.sql
   ```

   The script writes the INTENT row, runs the fix, checks the count, then writes the APPLIED row and commits. On a count
   mismatch it rolls back and prints `ROLLED BACK`.
5. **Read the output.** `COMMITTED: rows changed = n` means the fix is in. `ROLLED BACK` means nothing changed and no
   audit row exists. Fix the inputs and run again, or stop and escalate.
6. **Check the audit trail.** As the migrator, confirm the two rows (INTENT, APPLIED) for this ticket:

   ```sql
   SELECT occurred_at, operator, outcome, rows_affected, statement_or_ticket
   FROM appspaces_directory.break_glass_audit
   WHERE statement_or_ticket = '<ticket>'
   ORDER BY id;
   ```

7. **Record the outcome on the ticket.** Record the committed or rolled-back result, the row count, and the time. For
   a rolled-back attempt, record the attempt and the reason it failed. This is the only record of a rolled-back attempt.
8. **Check the service.** Confirm the app behaves correctly for the affected appspace. Check that other appspaces are
   unaffected.

## Not permitted

- `ALTER TABLE ... DISABLE ROW LEVEL SECURITY`, `NO FORCE ROW LEVEL SECURITY`, or any change to a policy as part of a fix.
- `SET ROLE` to the runtime role, or any role change.
- Editing, deleting or truncating `appspaces_directory.break_glass_audit`. The triggers reject it. Do not try to get
  around them.
- Setting `app.current_appspace` in a session that is not part of a break-glass transaction. This does not open access
  on its own, but it must not be used.
- Changes to other appspaces' data beyond the statement recorded in the audit row.

## Review (after the incident)

Within five working days, a second person who was not part of the fix reviews:

- The audit rows for the ticket: INTENT, APPLIED, `rows_affected`, `operator`.
- The ticket, including any rolled-back attempts.
- Whether the fix was the smallest one, and whether a permanent fix is needed in the application.

Record the review date, reviewer and outcome in the plan's revision log.

## Ownership and owner review (decision 16 Dec 2026)

- **Owner:** login `appuser_auditor`, a member of group role `approle_auditor`. The owner reviews the audit log. The owner is a role to be filled when needed (17 Dec 2026).
  The named person who uses this login must be recorded in the plan before production go-live.
- **Cadence:** monthly. The owner runs the query below as the migrator and reviews each row against its ticket.
  Record the review date, reviewer and outcome in the plan.
- **Approval:** none in the pilot (option B). `approle_approver` is a reserved role name for a future option (ii). It is
  not created.

```sql
SELECT occurred_at, operator, outcome, rows_affected, statement_or_ticket
FROM appspaces_directory.break_glass_audit
WHERE action = 'BREAK_GLASS_SQL' AND occurred_at >= now() - interval '1 month'
ORDER BY occurred_at;
```

Any row without a matching ticket, or with an operator who is not a named DBA, is escalated the same day.

## Known limits

- The migrator policy covers `simple.simpleobject` only. A fix to another table needs its own gated policy first, and
  that is a new decision. Until then, a fix to another table is not covered by the gate.
- The audit table records the transaction. The table does not record attempts that rolled back. The ticket does.
- The operator name is typed by the DBA. It is recorded but not checked against an identity. Named accounts on the
  bastion are the control.
