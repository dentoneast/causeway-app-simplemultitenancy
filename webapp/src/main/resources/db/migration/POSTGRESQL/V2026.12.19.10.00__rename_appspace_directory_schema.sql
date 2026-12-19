-- Renames the appspace directory schema from appspaces_control to the configured name.
--
-- The configured name is the Flyway placeholder appspaceDirectorySchema, set from indeftly.appspace.directory.schema
-- (default appspaces_directory, see application-POSTGRESQL.properties). Migrations V2026.12.06 to V2026.12.18 (app and
-- core) create objects under the historical name appspaces_control, so this migration must come after them. Versions are unique across both
-- locations.
--
-- ALTER SCHEMA does not rewrite the text of functions. Their bodies, SET search_path clauses and any other literal
-- references still name the old schema. So after the rename, every function in the schema is re-created with the new
-- name. CREATE OR REPLACE keeps the owner, grants and SECURITY DEFINER of each function.
--
-- Triggers, RLS policies, grants, foreign keys and views refer to objects by OID, so they need no change.
--
-- Idempotent. It does nothing once appspaces_control no longer exists, or when the configured name is appspaces_control.
-- Runs as the migrator (the owner of the schema).
DO $$
DECLARE
    v_old  constant text := 'appspaces_control';
    v_new  constant text := '${appspaceDirectorySchema}';
    v_path text;
    v_fn   record;
BEGIN
    IF v_new !~ '^[a-z_][a-z0-9_]{0,62}$' OR v_new = 'public' OR v_new LIKE 'pg\_%' THEN
        RAISE EXCEPTION 'indeftly.appspace.directory.schema "%" is not allowed', v_new;
    END IF;

    IF v_new <> v_old AND to_regnamespace(v_old) IS NOT NULL THEN
        IF to_regnamespace(v_new) IS NOT NULL THEN
            RAISE EXCEPTION 'both schemas % and % exist; resolve this by hand before migrating', v_old, v_new;
        END IF;

        EXECUTE format('ALTER SCHEMA %I RENAME TO %I', v_old, v_new);

        -- Qualified names in pg_get_functiondef depend on search_path, so make every user schema qualify.
        v_path := current_setting('search_path');
        PERFORM set_config('search_path', 'pg_catalog', true);

        FOR v_fn IN SELECT p.oid FROM pg_proc p WHERE p.pronamespace = to_regnamespace(v_new) LOOP
            EXECUTE replace(pg_get_functiondef(v_fn.oid), v_old, v_new);
        END LOOP;

        PERFORM set_config('search_path', v_path, true);
    ELSIF v_new <> v_old AND to_regnamespace(v_new) IS NULL THEN
        RAISE EXCEPTION 'schema % not found; the core migrations that create it must run first', v_old;
    END IF;
END
$$;
