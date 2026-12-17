-- Phase 5, item 4 of docs/POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md: a new row takes the appspace of the connection.
--
-- AppspaceSessionListener sets app.current_appspace on every checkout (the verified appspace of the request or job,
-- or the default appspace). Before this migration the entity wrote the default appspace from Java, so a request in
-- another appspace could not insert (WITH CHECK refused it).
--
-- No fallback: when the setting is unset or empty the default is NULL and NOT NULL refuses the insert (fail closed).
-- WITH CHECK still verifies the value on insert.
ALTER TABLE simple.simpleobject
    ALTER COLUMN appspace_id SET DEFAULT NULLIF(current_setting('app.current_appspace', true), '')::uuid;
