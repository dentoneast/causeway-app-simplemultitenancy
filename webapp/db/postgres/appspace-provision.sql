\set ON_ERROR_STOP on
--
-- appspace-provision.sql
--
-- Registers a new appspace in appspaces_control.appspace_registry. Run as the migrator role.
--
-- Required psql variables:
--   slug            URL-safe name: lowercase letters, digits, hyphens; 1-63 chars; no leading/trailing hyphen
--   display_name    shown in the UI (1-120 chars)
-- Optional psql variables:
--   description     shown in the UI (default: empty, stored as NULL)
--   status          PENDING (default), ACTIVE, SUSPENDED or ARCHIVED
--
-- Example:
--   psql -v slug=acme -v display_name='Acme Ltd' -v description='Acme workspace' -f appspace-provision.sql
--
-- Reserved slugs are refused here. The list must be kept in sync with the application's list.
-- Slugs are not changed by this script. Renaming an ACTIVE appspace is a separate provisioning action.
-- Note: the slug rules are also enforced by a CHECK constraint on the table.
--

\if :{?description}
\else
\set description ''
\endif
\if :{?status}
\else
\set status 'PENDING'
\endif

-- Pass values to the DO block through session settings (psql does not substitute inside $$ strings).
SELECT set_config('provision.slug', :'slug', false),
       set_config('provision.display_name', :'display_name', false),
       set_config('provision.description', :'description', false),
       set_config('provision.status', :'status', false)
\g /dev/null

DO $$
DECLARE
    v_slug text := current_setting('provision.slug');
BEGIN
    IF v_slug IN ('www', 'api', 'admin', 'app', 'static', 'assets', 'login', 'logout',
                  'health', 'actuator', 'default') THEN
        RAISE EXCEPTION 'slug "%" is reserved', v_slug;
    END IF;

    INSERT INTO appspaces_control.appspace_registry (appspace_id, slug, display_name, description, status)
    VALUES (gen_random_uuid(),
            v_slug,
            current_setting('provision.display_name'),
            NULLIF(current_setting('provision.description'), ''),
            current_setting('provision.status'));

    RAISE NOTICE 'appspace % provisioned with status %', v_slug, current_setting('provision.status');
END
$$;
