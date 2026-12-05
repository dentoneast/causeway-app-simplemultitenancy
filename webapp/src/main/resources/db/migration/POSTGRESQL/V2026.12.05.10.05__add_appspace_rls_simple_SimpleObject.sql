-- Phase 3 of docs/POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md: appspace column and row-level security.
--
-- Runs as the migrator (table owner). Requires the phase 2 migration (simple.appspace_registry)
-- and the roles created by webapp/db/postgres/01-roles.sql (appuser_runtime must exist for the policy).
--
-- Order matters:
--   1. The backfill runs before RLS is enabled. The owner is subject to RLS once FORCE is set, and
--      this policy applies only to appuser_runtime, so the migrator would see no rows afterwards.
--   2. Future data migrations run as the migrator are filtered by the policy too (FORCE). They must
--      set app.current_appspace themselves (set_config(..., true)) before touching appspace tables.
--
-- The runtime role's writes are checked by WITH CHECK. The foreign key check runs with the table
-- owner's rights and ignores RLS, so the runtime role does not need SELECT on the registry.

-- 1. Column (no default: a missing appspace must fail, not silently use the default appspace)
ALTER TABLE simple.simpleobject ADD COLUMN appspace_id UUID;

-- 2. Backfill existing rows with the default appspace seeded in the phase 2 migration
UPDATE simple.simpleobject
   SET appspace_id = '00000000-0000-0000-0000-000000000001'
 WHERE appspace_id IS NULL;

ALTER TABLE simple.simpleobject ALTER COLUMN appspace_id SET NOT NULL;

ALTER TABLE simple.simpleobject ADD CONSTRAINT simpleobject_appspace_fk
    FOREIGN KEY (appspace_id) REFERENCES simple.appspace_registry (appspace_id) ON DELETE RESTRICT;

-- 3. Keys include appspace_id, leading. PostgreSQL unique checks ignore RLS, so a key on name alone
--    would let one appspace detect another's data through duplicate-key errors.
--    These constraints also provide the (appspace_id, ...) indexes the RLS predicate uses.
ALTER TABLE simple.simpleobject DROP CONSTRAINT simpleobject__name__unq;
ALTER TABLE simple.simpleobject DROP CONSTRAINT simpleobject_pkey;

ALTER TABLE simple.simpleobject ADD CONSTRAINT simpleobject_pkey PRIMARY KEY (appspace_id, id);
ALTER TABLE simple.simpleobject ADD CONSTRAINT simpleobject__appspace_name__unq UNIQUE (appspace_id, name);

-- 4. Row-level security. ENABLE alone does not apply to the table owner; FORCE does.
ALTER TABLE simple.simpleobject ENABLE ROW LEVEL SECURITY;
ALTER TABLE simple.simpleobject FORCE ROW LEVEL SECURITY;

-- Fail-closed: when app.current_appspace is unset or empty, the predicate is NULL and no rows match.
CREATE POLICY appspace_isolation_policy ON simple.simpleobject
    FOR ALL TO appuser_runtime
    USING      (appspace_id = NULLIF(current_setting('app.current_appspace', true), '')::uuid)
    WITH CHECK (appspace_id = NULLIF(current_setting('app.current_appspace', true), '')::uuid);
