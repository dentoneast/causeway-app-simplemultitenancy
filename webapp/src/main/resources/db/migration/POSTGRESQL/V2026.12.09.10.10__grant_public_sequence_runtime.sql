-- EclipseLink sequencing table (created by V2026.12.02.10.15) is read and updated by the runtime role.
-- Granted here so the grant is part of the migration history, not only of the grants script.
-- Runs as the migrator, which owns public.sequence (ownership is handed over by db/postgres/03-grants.sql step 8).
-- Idempotent: GRANT on an existing privilege is a no-op.

GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.sequence TO appuser_runtime;
