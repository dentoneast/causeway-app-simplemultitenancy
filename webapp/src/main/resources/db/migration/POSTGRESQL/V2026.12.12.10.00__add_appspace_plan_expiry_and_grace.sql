-- Phase 4C of docs/POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md: appspace plans, expiry and grace period.
--
-- Runs as the migrator (the owner of appspaces_control). Requires V2026.12.06.10.05 (registry in
-- appspaces_control) and V2026.12.11.10.00 (func_check_access, which is recreated here).
--
-- Plan limits (max_users, max_records) are stored here but are NOT enforced by this migration.
-- Enforcement is a switch in webapp/db/postgres/membership-grant.sql (off by default).
--
-- The runtime role gets no access to the plan table. It sees expiry and grace through the two
-- SECURITY DEFINER functions, which are dropped and recreated because their return types change.

-- Plan catalogue. Limits are NULL (unlimited) until an operator sets them.
CREATE TABLE appspaces_control.appspace_plan (
    plan_code     varchar(32)   PRIMARY KEY
                  CONSTRAINT appspace_plan_code_chk CHECK (plan_code ~ '^[A-Z][A-Z0-9_]{1,31}$'),
    display_name  varchar(120)  NOT NULL CHECK (length(btrim(display_name)) > 0),
    max_users     integer       CHECK (max_users IS NULL OR max_users >= 0),
    max_records   bigint        CHECK (max_records IS NULL OR max_records >= 0),
    active        boolean       NOT NULL DEFAULT true
);

INSERT INTO appspaces_control.appspace_plan (plan_code, display_name)
VALUES ('INTERNAL', 'Internal (unbilled)'),
       ('TRIAL', 'Trial'),
       ('STANDARD', 'Standard');

-- Per-appspace entitlement. Existing rows (including the seeded default appspace) become INTERNAL.
-- valid_until NULL means no expiry. grace_days is the period after valid_until during which the
-- appspace is still accepted for reads; the application refuses writes in that period (Phase 4C).
ALTER TABLE appspaces_control.appspace_registry
    ADD COLUMN plan_code   varchar(32) NOT NULL DEFAULT 'INTERNAL'
        CONSTRAINT appspace_registry_plan_fk REFERENCES appspaces_control.appspace_plan (plan_code),
    ADD COLUMN valid_until timestamptz NULL,
    ADD COLUMN grace_days  integer     NOT NULL DEFAULT 14
        CONSTRAINT appspace_registry_grace_chk CHECK (grace_days BETWEEN 0 AND 365);

REVOKE ALL ON TABLE appspaces_control.appspace_plan FROM PUBLIC, appuser_runtime;

-- Membership check, now with entitlement. Same contract as before: no row for an unknown appspace.
-- The application decides from status, valid_until and grace_days.
DROP FUNCTION appspaces_control.func_check_access(text, uuid);

CREATE FUNCTION appspaces_control.func_check_access(p_username text, p_appspace_id uuid)
RETURNS TABLE (is_member boolean, appspace_status varchar, valid_until timestamptz, grace_days integer)
LANGUAGE sql STABLE SECURITY DEFINER
SET search_path = pg_catalog, appspaces_control
AS $$
    SELECT EXISTS (
               SELECT 1
                 FROM appspaces_control.appspace_membership m
                WHERE m.appspace_id = r.appspace_id
                  AND m.username = p_username
           ) AS is_member,
           r.status AS appspace_status,
           r.valid_until,
           r.grace_days
      FROM appspaces_control.appspace_registry r
     WHERE r.appspace_id = p_appspace_id;
$$;

REVOKE ALL ON FUNCTION appspaces_control.func_check_access(text, uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION appspaces_control.func_check_access(text, uuid) TO appuser_runtime;

-- Slug resolution, now with plan and entitlement. Returns the row whatever its status.
DROP FUNCTION appspaces_control.func_resolve_appspace(text);

CREATE FUNCTION appspaces_control.func_resolve_appspace(p_slug text)
RETURNS TABLE (appspace_id uuid, status varchar, plan_code varchar, valid_until timestamptz, grace_days integer)
LANGUAGE sql STABLE SECURITY DEFINER
SET search_path = pg_catalog, appspaces_control
AS $$
    SELECT r.appspace_id, r.status, r.plan_code, r.valid_until, r.grace_days
      FROM appspaces_control.appspace_registry r
     WHERE r.slug = p_slug;
$$;

REVOKE ALL ON FUNCTION appspaces_control.func_resolve_appspace(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION appspaces_control.func_resolve_appspace(text) TO appuser_runtime;
