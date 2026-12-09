-- Break-glass access for the migrator (docs/POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md, "Break-glass (open item 7)").
--
-- Decision 9 Dec 2026: a second policy for the migrator, gated. The policy is additional. It does not change
-- appspace_isolation_policy (runtime role) and does not change FORCE ROW LEVEL SECURITY.
--
-- The migrator sees and changes an appspace's rows only when both hold in the current transaction:
--   a. app.current_appspace is set to that appspace (set_config(..., true) in the runbook), and
--   b. an INTENT row exists in appspaces_control.break_glass_audit for that appspace, written in the same
--      transaction (xact_id = pg_current_xact_id()).
-- Condition (b) is the gate. A session setting alone is not enough, because anyone with the migrator login could
-- set it. The audit row cannot be written without a reason, so the gate cannot be opened silently.
--
-- Normal Flyway migrations are not affected. They write no audit row, so they see no rows through this policy
-- (same as before this migration). Data migrations still set app.current_appspace themselves.

CREATE POLICY break_glass_migrator_policy ON simple.simpleobject
    FOR ALL TO appuser_migrator
    USING (
        appspace_id = NULLIF(current_setting('app.current_appspace', true), '')::uuid
        AND EXISTS (
            SELECT 1
              FROM appspaces_control.break_glass_audit a
             WHERE a.xact_id = pg_current_xact_id()
               AND a.action = 'BREAK_GLASS_SQL'
               AND a.outcome = 'INTENT'
               AND a.appspace_id = NULLIF(current_setting('app.current_appspace', true), '')::uuid
        )
    )
    WITH CHECK (
        appspace_id = NULLIF(current_setting('app.current_appspace', true), '')::uuid
        AND EXISTS (
            SELECT 1
              FROM appspaces_control.break_glass_audit a
             WHERE a.xact_id = pg_current_xact_id()
               AND a.action = 'BREAK_GLASS_SQL'
               AND a.outcome = 'INTENT'
               AND a.appspace_id = NULLIF(current_setting('app.current_appspace', true), '')::uuid
        )
    );
