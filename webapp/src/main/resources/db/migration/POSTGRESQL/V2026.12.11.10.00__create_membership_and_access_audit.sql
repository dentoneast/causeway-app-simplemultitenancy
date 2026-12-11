-- Appspace membership and access audit (docs/POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md, Phase 4B steps 2 to 8;
-- identity section steps 3, 4 and 8).
--
-- Runs as the migrator (the owner of appspaces_control). Requires appspaces_control.appspace_registry
-- (V2026.12.06.10.05).
--
-- Membership is control-plane data, like the registry. It is not under the tenant RLS policy and the runtime
-- role has no direct access to it. The runtime role reads it only through appspaces_control.func_check_access,
-- and writes audit rows only through appspaces_control.func_record_access (both SECURITY DEFINER).
--
-- The membership key is the Causeway username (the verified token subject, mapped 1:1 to a Secman ApplicationUser).
-- Users stay global; membership is what scopes a user to an appspace.
--
-- The audit table is append-only for every role (trigger), as the break-glass audit table is.

CREATE TABLE appspaces_control.appspace_membership (
    membership_id       bigint        GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    appspace_id         uuid          NOT NULL
                        REFERENCES appspaces_control.appspace_registry (appspace_id) ON DELETE RESTRICT,
    username            varchar(255)  NOT NULL CHECK (length(btrim(username)) > 0),
    role                varchar(32)   NOT NULL DEFAULT 'APPSPACE_MEMBER'
                        CHECK (role IN ('APPSPACE_ADMIN', 'APPSPACE_MEMBER', 'APPSPACE_VIEWER')),
    membership_version  integer       NOT NULL DEFAULT 0,
    granted_at          timestamptz   NOT NULL DEFAULT now(),
    granted_by          text          NOT NULL DEFAULT session_user,
    CONSTRAINT appspace_membership_user_uk UNIQUE (appspace_id, username)
);

CREATE TABLE appspaces_control.access_audit (
    audit_id        bigint        GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    occurred_at     timestamptz   NOT NULL DEFAULT clock_timestamp(),
    username        text,                       -- NULL when the token could not be verified
    appspace_id     uuid,                       -- no foreign key: the row must also record an unknown appspace
    requested_path  text          NOT NULL,
    outcome         text          NOT NULL CHECK (outcome IN ('GRANTED', 'REFUSED')),
    reason          text          NOT NULL CHECK (length(btrim(reason)) > 0),
    appspace_status varchar(16),
    client_addr     inet
);

-- Identity sequences: the owner inserts rows, so it needs USAGE on the sequences.
DO $$
DECLARE
    v_seq text;
BEGIN
    v_seq := pg_get_serial_sequence('appspaces_control.appspace_membership', 'membership_id');
    EXECUTE format('REVOKE ALL ON SEQUENCE %s FROM PUBLIC, appuser_runtime', v_seq);
    v_seq := pg_get_serial_sequence('appspaces_control.access_audit', 'audit_id');
    EXECUTE format('REVOKE ALL ON SEQUENCE %s FROM PUBLIC, appuser_runtime', v_seq);
END
$$;

-- Table privileges: nothing for PUBLIC or the runtime role. The runtime role uses the functions below only.
REVOKE ALL ON TABLE appspaces_control.appspace_membership FROM PUBLIC, appuser_runtime;
REVOKE ALL ON TABLE appspaces_control.access_audit FROM PUBLIC, appuser_runtime;

-- Membership check. Returns no row for an unknown appspace. is_member is false for a user with no membership.
-- The caller decides what to do with the appspace status (the application accepts only ACTIVE).
CREATE FUNCTION appspaces_control.func_check_access(p_username text, p_appspace_id uuid)
RETURNS TABLE (is_member boolean, appspace_status varchar)
LANGUAGE sql STABLE SECURITY DEFINER
SET search_path = pg_catalog, appspaces_control
AS $$
    SELECT EXISTS (
               SELECT 1
                 FROM appspaces_control.appspace_membership m
                WHERE m.appspace_id = r.appspace_id
                  AND m.username = p_username
           ) AS is_member,
           r.status AS appspace_status
      FROM appspaces_control.appspace_registry r
     WHERE r.appspace_id = p_appspace_id;
$$;

-- Audit write. The runtime role cannot write the table directly; this function is the only write path.
CREATE FUNCTION appspaces_control.func_record_access(
    p_username        text,
    p_appspace_id     uuid,
    p_requested_path  text,
    p_outcome         text,
    p_reason          text,
    p_appspace_status text,
    p_client_addr     text)
RETURNS void
LANGUAGE sql SECURITY DEFINER
SET search_path = pg_catalog, appspaces_control
AS $$
    INSERT INTO appspaces_control.access_audit
        (username, appspace_id, requested_path, outcome, reason, appspace_status, client_addr)
    VALUES
        (p_username, p_appspace_id, p_requested_path, p_outcome, p_reason, p_appspace_status,
         NULLIF(p_client_addr, '')::inet);
$$;

-- Functions are executable by PUBLIC by default. Only the runtime role is granted EXECUTE.
REVOKE ALL ON FUNCTION appspaces_control.func_check_access(text, uuid) FROM PUBLIC;
REVOKE ALL ON FUNCTION appspaces_control.func_record_access(text, uuid, text, text, text, text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION appspaces_control.func_check_access(text, uuid) TO appuser_runtime;
GRANT EXECUTE ON FUNCTION appspaces_control.func_record_access(text, uuid, text, text, text, text, text)
    TO appuser_runtime;

-- Append-only audit: a trigger rejects UPDATE, DELETE and TRUNCATE for every role, including the owner.
CREATE FUNCTION appspaces_control.func_access_audit_append_only()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog
AS $$
BEGIN
    RAISE EXCEPTION 'appspaces_control.access_audit is append-only (% on %)', TG_OP, TG_TABLE_NAME
        USING ERRCODE = 'insufficient_privilege';
END
$$;

REVOKE ALL ON FUNCTION appspaces_control.func_access_audit_append_only() FROM PUBLIC;

CREATE TRIGGER access_audit_no_update_delete
    BEFORE UPDATE OR DELETE ON appspaces_control.access_audit
    FOR EACH ROW EXECUTE FUNCTION appspaces_control.func_access_audit_append_only();

CREATE TRIGGER access_audit_no_truncate
    BEFORE TRUNCATE ON appspaces_control.access_audit
    FOR EACH STATEMENT EXECUTE FUNCTION appspaces_control.func_access_audit_append_only();
