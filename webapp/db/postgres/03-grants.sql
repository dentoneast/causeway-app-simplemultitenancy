\set ON_ERROR_STOP on
--
-- 03-grants.sql
--
-- Application schemas, default privileges and runtime grants.
--
-- Required psql variables: migrator_role, runtime_role
-- Run connected to the application database as a superuser or as the migrator role.
-- Idempotent.
--
-- Run order:
--   1. After 01-roles.sql and 02-database.sql, before Flyway. Creates the schemas (owned by the
--      migrator) and sets default privileges, so tables Flyway creates later are granted automatically.
--   2. After Flyway migrations. Grants on existing objects, including the public.sequence table
--      that the EclipseLink sequencing uses, need those objects to exist. Safe to re-run.
--   3. Before the migrator's first Flyway run on an existing database (step 8 hands ownership to the migrator).
--      Running it again after Flyway is harmless.
--
-- Note: public.flyway_schema_history is deliberately NOT granted to the runtime role.
--

CREATE TEMP TABLE app_schemas (name text PRIMARY KEY);
INSERT INTO app_schemas (name) VALUES
    ('simple'),
    ('causewayextsecman'),
    ('causewayextaudittrail'),
    ('causewayextcommandlog'),
    ('causewayextexecutionlog'),
    ('causewayextexecutionoutbox'),
    ('causewayextsessionlog');

-- 1. Schemas, owned by the migrator
SELECT format('CREATE SCHEMA IF NOT EXISTS %I', name) FROM app_schemas ORDER BY name
\gexec

SELECT format('ALTER SCHEMA %I OWNER TO %I', name, :'migrator_role') FROM app_schemas ORDER BY name
\gexec

-- 2. Public schema: no object creation by PUBLIC (PostgreSQL 15+ default, made explicit)
REVOKE CREATE ON SCHEMA public FROM PUBLIC;

-- 3. Runtime role: connect and use the application schemas
SELECT format('GRANT CONNECT ON DATABASE %I TO %I', current_database(), :'runtime_role')
\gexec

SELECT format('GRANT USAGE ON SCHEMA %I TO %I', name, :'runtime_role') FROM app_schemas ORDER BY name
\gexec

-- 4. Default privileges for objects the migrator creates in the future
SELECT format('ALTER DEFAULT PRIVILEGES FOR ROLE %I IN SCHEMA %I GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO %I',
              :'migrator_role', name, :'runtime_role')
FROM app_schemas ORDER BY name
\gexec

SELECT format('ALTER DEFAULT PRIVILEGES FOR ROLE %I IN SCHEMA %I GRANT USAGE, SELECT ON SEQUENCES TO %I',
              :'migrator_role', name, :'runtime_role')
FROM app_schemas ORDER BY name
\gexec

-- 5. Existing objects in the application schemas (no-op on an empty schema)
SELECT format('GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA %I TO %I', name, :'runtime_role')
FROM app_schemas ORDER BY name
\gexec

SELECT format('GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA %I TO %I', name, :'runtime_role')
FROM app_schemas ORDER BY name
\gexec

-- 6. Public-schema table used by EclipseLink sequencing (created by Flyway; granted only if present)
SELECT format('GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.sequence TO %I', :'runtime_role')
WHERE to_regclass('public.sequence') IS NOT NULL
\gexec

-- 7. Appspace registry (phase 2, moved to the appspace directory schema by V2026.12.06.10.05; renamed by
--    V2026.12.19.10.00).
--    Must run after steps 4 and 5, which would otherwise grant DML on it.
--    The runtime role has no direct access to the registry or its identity sequence. It resolves slugs
--    through func_resolve_appspace in the directory schema only.
--    directory_schema: default appspaces_directory; must match indeftly.appspace.directory.schema.
\if :{?directory_schema}
\else
\set directory_schema appspaces_directory
\endif

SELECT format('ALTER SCHEMA %I OWNER TO %I', :'directory_schema', :'migrator_role')
WHERE to_regnamespace(:'directory_schema') IS NOT NULL
\gexec

SELECT format('GRANT USAGE ON SCHEMA %I TO %I', :'directory_schema', :'runtime_role')
WHERE to_regnamespace(:'directory_schema') IS NOT NULL
\gexec

SELECT format('REVOKE ALL ON TABLE %I.appspace_registry FROM %I', :'directory_schema', :'runtime_role')
WHERE to_regclass(:'directory_schema' || '.appspace_registry') IS NOT NULL
\gexec

SELECT format('REVOKE ALL ON SEQUENCE %s FROM %I', seq, :'runtime_role')
FROM (SELECT CASE WHEN to_regclass(:'directory_schema' || '.appspace_registry') IS NOT NULL
                  THEN pg_get_serial_sequence(:'directory_schema' || '.appspace_registry', 'registry_id') END AS seq) s
WHERE seq IS NOT NULL
\gexec

SELECT format('GRANT EXECUTE ON FUNCTION %I.func_resolve_appspace(text) TO %I', :'directory_schema', :'runtime_role')
WHERE to_regprocedure(:'directory_schema' || '.func_resolve_appspace(text)') IS NOT NULL
\gexec

-- 8. Ownership handover to the migrator. Before the split, the application ran as a superuser, so existing
--    tables and sequences in the application schemas are owned by that login. Flyway, which runs as the migrator,
--    must own them to alter them. Objects already owned by the migrator are not touched.
--    Owner changes are not visible to the runtime role's grants, which stay as they are.
SELECT format('ALTER TABLE %I.%I OWNER TO %I', schemaname, tablename, :'migrator_role')
FROM pg_tables
WHERE schemaname IN (SELECT name FROM app_schemas UNION ALL SELECT :'directory_schema') AND tableowner <> :'migrator_role'
ORDER BY schemaname, tablename
\gexec

SELECT format('ALTER SEQUENCE %I.%I OWNER TO %I', schemaname, sequencename, :'migrator_role')
FROM pg_sequences
WHERE schemaname IN (SELECT name FROM app_schemas UNION ALL SELECT :'directory_schema') AND sequenceowner <> :'migrator_role'
ORDER BY schemaname, sequencename
\gexec

SELECT format('ALTER TABLE public.sequence OWNER TO %I', :'migrator_role')
WHERE to_regclass('public.sequence') IS NOT NULL
\gexec

-- Flyway's history table, written by the migrator on every run. Still not granted to the runtime role.
SELECT format('ALTER TABLE public.flyway_schema_history OWNER TO %I', :'migrator_role')
WHERE to_regclass('public.flyway_schema_history') IS NOT NULL
\gexec