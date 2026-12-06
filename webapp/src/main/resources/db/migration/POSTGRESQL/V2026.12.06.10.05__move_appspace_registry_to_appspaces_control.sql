-- Moves the appspace registry into its own schema, appspaces_control
-- (docs/POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md, "Registry schema location").
--
-- The registry is control-plane data, kept apart from tenant tables in simple.
-- Runs as the migrator (the owner of the database and of the registry table).
--
-- The table moves with its constraints, identity sequence and seed row. The foreign key from
-- simple.SimpleObject follows the table by OID. The function is recreated, because its body names
-- the table and would otherwise keep pointing at simple.appspace_registry.
--
-- The runtime role gets USAGE on the schema and EXECUTE on the function only. Its table and
-- sequence privileges are revoked here explicitly, so access is closed at migration time and not
-- only after 03-grants.sql is re-run.

CREATE SCHEMA appspaces_control;

ALTER TABLE simple.appspace_registry SET SCHEMA appspaces_control;

-- Slug resolution. Same contract as before: returns the row for a slug whatever its status.
CREATE FUNCTION appspaces_control.func_resolve_appspace(p_slug text)
RETURNS TABLE (appspace_id uuid, status varchar)
LANGUAGE sql STABLE SECURITY DEFINER
SET search_path = pg_catalog, appspaces_control
AS $$
    SELECT r.appspace_id, r.status
      FROM appspaces_control.appspace_registry r
     WHERE r.slug = p_slug;
$$;

DROP FUNCTION simple.func_resolve_appspace(text);

-- Functions are executable by PUBLIC by default. Only the runtime role is granted EXECUTE.
REVOKE ALL ON FUNCTION appspaces_control.func_resolve_appspace(text) FROM PUBLIC;
GRANT USAGE ON SCHEMA appspaces_control TO appuser_runtime;
GRANT EXECUTE ON FUNCTION appspaces_control.func_resolve_appspace(text) TO appuser_runtime;

-- No direct access to the registry table or its identity sequence.
REVOKE ALL ON TABLE appspaces_control.appspace_registry FROM appuser_runtime;

DO $$
DECLARE
    v_seq text := pg_get_serial_sequence('appspaces_control.appspace_registry', 'registry_id');
BEGIN
    IF v_seq IS NOT NULL THEN
        EXECUTE format('REVOKE ALL ON SEQUENCE %s FROM appuser_runtime', v_seq);
    END IF;
END
$$;
