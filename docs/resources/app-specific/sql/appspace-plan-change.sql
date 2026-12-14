\set ON_ERROR_STOP on
--
-- appspace-plan-change.sql
--
-- Changes the plan, expiry, grace period or status of an existing appspace (plan 4C). Run as the migrator role.
-- Only the variables you give are changed; the others keep their current value. The slug is never changed.
--
-- Required psql variables:
--   slug         the appspace slug in appspaces_control.appspace_registry
-- Optional psql variables (give at least one):
--   plan_code    a code in appspaces_control.appspace_plan, for example INTERNAL, TRIAL, STANDARD
--   valid_until  an ISO 8601 timestamp with offset, for example 2027-06-30T23:59:59Z; or 'none' for no expiry
--   grace_days   0 to 365 days accepted after valid_until (the registry default is 14)
--   status       PENDING, ACTIVE, SUSPENDED or ARCHIVED (PENDING = not yet provisioned; the application refuses it)
--
-- Examples:
--   psql -v slug=acme -v status=ACTIVE -f appspace-plan-change.sql
--   psql -v slug=acme -v valid_until=2027-06-30T23:59:59Z -v grace_days=30 -f appspace-plan-change.sql
--   psql -v slug=acme -v valid_until=none -f appspace-plan-change.sql
--
-- Every change increments the registry version and sets updated_at. The application reads the new values on
-- the next request; no restart is needed.
--

\if :{?plan_code}
\else
\set plan_code ''
\endif
\if :{?valid_until}
\else
\set valid_until ''
\endif
\if :{?grace_days}
\else
\set grace_days ''
\endif
\if :{?status}
\else
\set status ''
\endif

-- Pass values to the DO block through session settings (psql does not substitute inside $$ strings).
SELECT set_config('change.slug', :'slug', false),
       set_config('change.plan_code', :'plan_code', false),
       set_config('change.valid_until', :'valid_until', false),
       set_config('change.grace_days', :'grace_days', false),
       set_config('change.status', :'status', false)
\g /dev/null

DO $$
DECLARE
    v_slug   text := current_setting('change.slug');
    v_plan   text := current_setting('change.plan_code');
    v_until  text := current_setting('change.valid_until');
    v_grace  text := current_setting('change.grace_days');
    v_status text := current_setting('change.status');
    v_rows   integer;
BEGIN
    IF v_plan = '' AND v_until = '' AND v_grace = '' AND v_status = '' THEN
        RAISE EXCEPTION 'nothing to change: give plan_code, valid_until, grace_days or status';
    END IF;
    IF v_plan <> '' AND NOT EXISTS (SELECT 1 FROM appspaces_control.appspace_plan p WHERE p.plan_code = v_plan) THEN
        RAISE EXCEPTION 'plan "%" does not exist in appspaces_control.appspace_plan', v_plan;
    END IF;
    IF v_until NOT IN ('', 'none')
       AND v_until !~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(Z|[+-][0-9]{2}:[0-9]{2})$' THEN
        RAISE EXCEPTION 'valid_until must be an ISO 8601 timestamp with offset, or none; got "%"', v_until;
    END IF;
    IF v_grace <> '' AND v_grace !~ '^[0-9]{1,3}$' THEN
        RAISE EXCEPTION 'grace_days must be a whole number of days; got "%"', v_grace;
    END IF;

    UPDATE appspaces_control.appspace_registry r
       SET plan_code   = CASE WHEN v_plan = '' THEN r.plan_code ELSE v_plan END,
           valid_until = CASE WHEN v_until = '' THEN r.valid_until
                              WHEN v_until = 'none' THEN NULL
                              ELSE v_until::timestamptz END,
           grace_days  = CASE WHEN v_grace = '' THEN r.grace_days ELSE v_grace::integer END,
           status      = CASE WHEN v_status = '' THEN r.status ELSE v_status END,
           updated_at  = now(),
           version     = r.version + 1
     WHERE r.slug = v_slug;
    GET DIAGNOSTICS v_rows = ROW_COUNT;
    IF v_rows = 0 THEN
        RAISE EXCEPTION 'no appspace with slug "%"', v_slug;
    END IF;

    RAISE NOTICE 'appspace % updated', v_slug;
END
$$;

SELECT r.slug, r.status, r.plan_code, r.valid_until, r.grace_days, r.version
  FROM appspaces_control.appspace_registry r
 WHERE r.slug = :'slug';
