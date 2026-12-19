-- The default appspace is addressed by the slug appspace000 (decision of 18 Dec 2026).
--
-- Slugs appspace000, appspace001, ... are names only. They do not select a schema. Schema per appspace is a
-- separate decision and is not made here: every table stays in simple, and the registry stays in appspaces_control.
--
-- The appspace_id stays 00000000-0000-0000-0000-000000000001. The runtime default (eclipselink.appspace.default-id)
-- is a UUID and is unchanged. Only the slug changes.
--
-- Runs as the migrator (the owner of appspaces_control). The WHERE clause makes it a no-op for any database
-- where the slug was already changed by hand.
UPDATE appspaces_control.appspace_registry
   SET slug       = 'appspace000',
       updated_at = now(),
       version    = version + 1
 WHERE appspace_id = '00000000-0000-0000-0000-000000000001'
   AND slug = 'default';
