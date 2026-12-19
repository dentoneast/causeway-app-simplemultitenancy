\set ON_ERROR_STOP on
--
-- break-glass-fix.sql
--
-- One break-glass fix, in one transaction. See BREAK_GLASS_RUNBOOK.md, "Procedure".
-- Run as appuser_migrator. Copy this file for each incident and edit only the statement marked FIX.
--
-- Required psql variables (all must be given; a missing one stops the script):
--   operator       the DBA's name, as recorded on the bastion
--   ticket         incident or ticket reference
--   reason         why the change is needed (non-empty)
--   appspace       target appspace UUID (confirm the slug first; runbook step 2)
--   expected_rows  the row count the fix must change; any other count is rolled back
--   directory_schema  optional; the appspace directory schema (default appspaces_directory; must match
--                  indeftly.appspace.directory.schema)
--
-- Example:
--   psql -X -h <host> -U appuser_migrator -d simplemultitenancy \
--     -v operator='jane.doe' -v ticket='INC-1234' -v reason='Customer name corrected' \
--     -v appspace='<appspace-uuid>' -v expected_rows=1 \
--     -v new_name='Corrected Name' -v row_id=42 \
--     -f break-glass-fix.sql

\if :{?directory_schema}
\else
\set directory_schema appspaces_directory
\endif

BEGIN;

-- Session context for this transaction only. The migrator policy also needs an INTENT row (written next).
SELECT set_config('app.current_appspace', :'appspace', true);

-- 1. INTENT row, written before the fix. The migrator policy rejects every break-glass row access without it.
INSERT INTO :"directory_schema".break_glass_audit
       (operator, action, reason, appspace_id, statement_or_ticket, outcome)
VALUES (:'operator', 'BREAK_GLASS_SQL', :'reason', :'appspace', :'ticket', 'INTENT');

-- 2. FIX: the smallest statement that restores service. Keep the appspace_id filter.
WITH changed AS (
    UPDATE simple.simpleobject
       SET name = :'new_name'                       -- FIX
     WHERE appspace_id = :'appspace' AND id = :row_id   -- FIX
    RETURNING 1
)
SELECT count(*) AS n FROM changed \gset

-- 3. Row count check. A mismatch rolls back, and the INTENT row goes with it.
SELECT (:n = :expected_rows)::text AS ok \gset
\if :ok
    -- 4. APPLIED row, with the count, before COMMIT.
    INSERT INTO :"directory_schema".break_glass_audit
           (operator, action, reason, appspace_id, statement_or_ticket, outcome, rows_affected)
    VALUES (:'operator', 'BREAK_GLASS_SQL', :'reason', :'appspace', :'ticket', 'APPLIED', :n);
    COMMIT;
    \echo 'COMMITTED: rows changed =' :n
\else
    ROLLBACK;
    \echo 'ROLLED BACK: rows changed =' :n ', expected =' :expected_rows
\endif
