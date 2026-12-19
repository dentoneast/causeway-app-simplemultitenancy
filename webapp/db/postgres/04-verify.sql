\set ON_ERROR_STOP on
\if :{?directory_schema}
\else
\set directory_schema appspaces_directory
\endif
--
-- 04-verify.sql
--
-- Read-only checks of the roles, ownership and privileges created by 01-03.
-- Required psql variables: app_db, migrator_role, runtime_role
-- Run connected to the application database.
--

\echo '--- roles (runtime must be NOSUPERUSER and NOBYPASSRLS)'
SELECT rolname, rolsuper, rolbypassrls, rolcreatedb, rolcreaterole, rolcanlogin
FROM pg_roles
WHERE rolname IN (:'migrator_role', :'runtime_role')
ORDER BY rolname;

\echo '--- database owner'
SELECT datname, pg_get_userbyid(datdba) AS owner
FROM pg_database
WHERE datname = :'app_db';

\echo '--- schema owners and runtime privileges (runtime: USAGE=t, CREATE=f)'
SELECT n.nspname AS schema,
       pg_get_userbyid(n.nspowner) AS owner,
       has_schema_privilege(:'runtime_role', n.nspname, 'USAGE') AS runtime_usage,
       has_schema_privilege(:'runtime_role', n.nspname, 'CREATE') AS runtime_create
FROM pg_namespace n
WHERE n.nspname IN ('public', 'simple', :'directory_schema', 'causewayextsecman', 'causewayextaudittrail',
                    'causewayextcommandlog', 'causewayextexecutionlog',
                    'causewayextexecutionoutbox', 'causewayextsessionlog')
ORDER BY n.nspname;

\echo '--- runtime table privileges (flyway_schema_history must not appear)'
SELECT table_schema, table_name, string_agg(privilege_type, ', ' ORDER BY privilege_type) AS privileges
FROM information_schema.table_privileges
WHERE grantee = :'runtime_role'
GROUP BY table_schema, table_name
ORDER BY table_schema, table_name;

\echo '--- appspace registry (runtime: no table access; EXECUTE on func_resolve_appspace in the directory schema only)'
SELECT has_table_privilege(:'runtime_role', :'directory_schema' || '.appspace_registry', 'SELECT') AS registry_select,
       has_table_privilege(:'runtime_role', :'directory_schema' || '.appspace_registry', 'INSERT') AS registry_insert,
       has_table_privilege(:'runtime_role', :'directory_schema' || '.appspace_registry', 'UPDATE') AS registry_update,
       has_table_privilege(:'runtime_role', :'directory_schema' || '.appspace_registry', 'DELETE') AS registry_delete,
       has_function_privilege(:'runtime_role', :'directory_schema' || '.func_resolve_appspace(text)', 'EXECUTE') AS resolve_execute;

\echo '--- break-glass audit (runtime: no access; migrator: SELECT, INSERT only; no UPDATE, DELETE, TRUNCATE)'
SELECT has_table_privilege(:'runtime_role', :'directory_schema' || '.break_glass_audit', 'SELECT') AS audit_runtime_select,
       has_table_privilege(:'runtime_role', :'directory_schema' || '.break_glass_audit', 'INSERT') AS audit_runtime_insert,
       has_table_privilege(:'migrator_role', :'directory_schema' || '.break_glass_audit', 'SELECT') AS audit_migrator_select,
       has_table_privilege(:'migrator_role', :'directory_schema' || '.break_glass_audit', 'INSERT') AS audit_migrator_insert,
       has_table_privilege(:'migrator_role', :'directory_schema' || '.break_glass_audit', 'UPDATE') AS audit_migrator_update,
       has_table_privilege(:'migrator_role', :'directory_schema' || '.break_glass_audit', 'DELETE') AS audit_migrator_delete,
       has_table_privilege(:'migrator_role', :'directory_schema' || '.break_glass_audit', 'TRUNCATE') AS audit_migrator_truncate;

\echo '--- break-glass triggers (both must exist and be enabled)'
SELECT tgname, tgenabled
FROM pg_trigger
WHERE tgrelid = (:'directory_schema' || '.break_glass_audit')::regclass
  AND NOT tgisinternal
ORDER BY tgname;

\echo '--- policies on simple.simpleobject (appspace_isolation_policy: runtime; break_glass_migrator_policy: migrator)'
SELECT policyname, roles::regrole[] AS roles, cmd
FROM pg_policies
WHERE schemaname = 'simple' AND tablename = 'simpleobject'
ORDER BY policyname;