-- Phase 4C of docs/POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md: attach the plan record limit to simple.simpleobject.
--
-- The enforcement function is in the indeftly-appspace-core library (V2026.12.17.10.00 in db/appspace/POSTGRESQL).
-- This migration only attaches it to this application's tenant table. Runs as the migrator (table owner).
-- Requires V2026.12.17.10.00 (the function).
--
-- Scope: simple.simpleobject, the one tenant table in this app. A new tenant table needs the same two triggers.

CREATE TRIGGER simpleobject_record_limit_before
    BEFORE INSERT ON simple.simpleobject
    FOR EACH STATEMENT
    EXECUTE FUNCTION appspaces_control.func_enforce_record_limit();

CREATE TRIGGER simpleobject_record_limit_after
    AFTER INSERT ON simple.simpleobject
    FOR EACH STATEMENT
    EXECUTE FUNCTION appspaces_control.func_enforce_record_limit();
