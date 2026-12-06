-- Tenancy storage model (docs/POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md, "Tenancy storage model").
--
-- storage_kind records how an appspace's data is stored. SHARED (shared schema with RLS) is the
-- confirmed default. SCHEMA (schema per appspace) and DATABASE (database per appspace) are deferred;
-- they are accepted by the CHECK so that a later migration does not need to change the constraint
-- for a value that is already part of the model, but nothing in the application creates them yet.
--
-- Runs as the migrator (table owner). The runtime role's grants on the registry are unchanged
-- (none; see webapp/db/postgres/03-grants.sql), so no grant change is needed here.

ALTER TABLE simple.appspace_registry
    ADD COLUMN storage_kind VARCHAR(16) NOT NULL DEFAULT 'SHARED',
    ADD CONSTRAINT appspace_registry_storage_kind_chk
        CHECK (storage_kind IN ('SHARED', 'SCHEMA', 'DATABASE'));
