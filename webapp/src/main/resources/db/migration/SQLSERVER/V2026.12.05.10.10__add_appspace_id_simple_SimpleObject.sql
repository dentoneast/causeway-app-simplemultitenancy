-- Interim alignment with the PostgreSQL profile (docs/POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md, phase 3).
-- The SimpleObject entity maps appspace_id, so the column must exist here too.
-- SQL Server has no appspace registry and no row-level security; the column is backfilled with the
-- default appspace GUID and the entity sets it on insert.

ALTER TABLE [simple].[SimpleObject] ADD [appspace_id] [uniqueidentifier] NULL;
GO

-- GO separates the batches: SQL Server resolves column names per batch, so the UPDATE must not share
-- a batch with the ADD (otherwise "Invalid column name 'appspace_id'"). Flyway also splits on GO.
UPDATE [simple].[SimpleObject]
   SET [appspace_id] = '00000000-0000-0000-0000-000000000001'
 WHERE [appspace_id] IS NULL;
GO

ALTER TABLE [simple].[SimpleObject] ALTER COLUMN [appspace_id] [uniqueidentifier] NOT NULL;
