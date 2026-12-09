-- Break-glass audit table (docs/POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md, "Break-glass (open item 7)"; identity step 8).
--
-- Runs as the table owner (the migrator once phase 6 is in place). Requires appspaces_control.appspace_registry
-- (V2026.12.06.10.05).
--
-- Append-only, enforced in three layers:
--   1. No UPDATE, DELETE or TRUNCATE for the runtime role or the migrator. The runtime role has no access at all.
--   2. A trigger rejects UPDATE, DELETE and TRUNCATE. It also applies to the table owner, whose privileges can be
--      re-granted, so it is the second layer.
--   3. The migrator policy on simple.simpleobject (V2026.12.09.10.05) accepts a row only when an INTENT row exists
--      for the same transaction. This table is therefore the gate for break-glass access, not a session setting.
--
-- Write order for a break-glass fix (runbook): INTENT row, then the fix, then APPLIED row, then COMMIT.
-- A ROLLBACK removes all three rows, because they belong to the same transaction. A rolled-back attempt therefore
-- leaves no row here. It is reported on the operator's terminal and must be recorded on the incident ticket.

CREATE TABLE appspaces_control.break_glass_audit (
    id                  bigint       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    occurred_at         timestamptz  NOT NULL DEFAULT clock_timestamp(),
    xact_id             xid8         NOT NULL DEFAULT pg_current_xact_id(),
    db_session_user     name         NOT NULL DEFAULT session_user,
    client_addr         inet                  DEFAULT inet_client_addr(),
    operator            text         NOT NULL CHECK (length(btrim(operator)) > 0),
    action              text         NOT NULL CHECK (action IN ('BREAK_GLASS_SQL')),
    reason              text         NOT NULL CHECK (length(btrim(reason)) > 0),
    appspace_id         uuid         NOT NULL
                        REFERENCES appspaces_control.appspace_registry (appspace_id) ON DELETE RESTRICT,
    statement_or_ticket text         NOT NULL CHECK (length(btrim(statement_or_ticket)) > 0),
    outcome             text         NOT NULL CHECK (outcome IN ('INTENT', 'APPLIED')),
    rows_affected       integer,
    CONSTRAINT break_glass_audit_rows_chk CHECK (
        (outcome = 'INTENT'  AND rows_affected IS NULL) OR
        (outcome = 'APPLIED' AND rows_affected IS NOT NULL AND rows_affected >= 0)
    )
);

-- Identity sequence: the migrator inserts rows, so it needs USAGE on the sequence even when another role owns the table.
DO $$
DECLARE
    v_seq text := pg_get_serial_sequence('appspaces_control.break_glass_audit', 'id');
BEGIN
    EXECUTE format('REVOKE ALL ON SEQUENCE %s FROM PUBLIC, appuser_runtime', v_seq);
    EXECUTE format('GRANT USAGE ON SEQUENCE %s TO appuser_migrator', v_seq);
END
$$;

-- Privileges. Nothing is granted to PUBLIC or to the runtime role.
REVOKE ALL ON TABLE appspaces_control.break_glass_audit FROM PUBLIC, appuser_runtime;
GRANT SELECT, INSERT ON TABLE appspaces_control.break_glass_audit TO appuser_migrator;
REVOKE UPDATE, DELETE, TRUNCATE ON TABLE appspaces_control.break_glass_audit FROM appuser_migrator;

-- Trigger: rejects UPDATE, DELETE and TRUNCATE for every role, including the owner.
CREATE FUNCTION appspaces_control.func_break_glass_audit_append_only()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog
AS $$
BEGIN
    RAISE EXCEPTION 'appspaces_control.break_glass_audit is append-only (% on %)', TG_OP, TG_TABLE_NAME
        USING ERRCODE = 'insufficient_privilege';
END
$$;

REVOKE ALL ON FUNCTION appspaces_control.func_break_glass_audit_append_only() FROM PUBLIC;

CREATE TRIGGER break_glass_audit_no_update_delete
    BEFORE UPDATE OR DELETE ON appspaces_control.break_glass_audit
    FOR EACH ROW EXECUTE FUNCTION appspaces_control.func_break_glass_audit_append_only();

CREATE TRIGGER break_glass_audit_no_truncate
    BEFORE TRUNCATE ON appspaces_control.break_glass_audit
    FOR EACH STATEMENT EXECUTE FUNCTION appspaces_control.func_break_glass_audit_append_only();
