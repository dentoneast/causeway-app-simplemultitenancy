-- Break-glass audit table, SQL Server profile (docs/POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md, "Break-glass (open item 7)").
--
-- Mirrors appspaces_control.break_glass_audit in the PostgreSQL profile (V2026.12.09.10.00), with these differences:
--   - No RLS, so no migrator policy and no xact_id gate. The rows are written by the DBA, outside the app.
--   - No appspace registry in this profile, so appspace_id has no foreign key.
--   - Append-only by trigger only. This profile has no role split, so there is nothing to revoke from. The trigger
--     does not cover TRUNCATE. Keep write access to this schema to DBAs, and ship the log off the server.
--
-- Write order for a break-glass fix (runbook): INTENT row, then the fix, then APPLIED row, then COMMIT.

IF SCHEMA_ID(N'appspaces_control') IS NULL EXEC(N'CREATE SCHEMA [appspaces_control]');
GO

CREATE TABLE [appspaces_control].[break_glass_audit] (
    [id]                  bigint IDENTITY(1,1) NOT NULL CONSTRAINT [break_glass_audit_pk] PRIMARY KEY,
    [occurred_at]         datetime2(3)     NOT NULL CONSTRAINT [break_glass_audit_occurred_at_df] DEFAULT (SYSUTCDATETIME()),
    [db_session_user]     nvarchar(128)    NOT NULL CONSTRAINT [break_glass_audit_session_user_df] DEFAULT (SUSER_SNAME()),
    [client_addr]         nvarchar(64)     NULL,
    [operator]            nvarchar(128)    NOT NULL CONSTRAINT [break_glass_audit_operator_chk] CHECK (LEN(LTRIM(RTRIM([operator]))) > 0),
    [action]              nvarchar(32)     NOT NULL CONSTRAINT [break_glass_audit_action_chk] CHECK ([action] IN (N'BREAK_GLASS_SQL')),
    [reason]              nvarchar(2000)   NOT NULL CONSTRAINT [break_glass_audit_reason_chk] CHECK (LEN(LTRIM(RTRIM([reason]))) > 0),
    [appspace_id]         uniqueidentifier NOT NULL,
    [statement_or_ticket] nvarchar(2000)   NOT NULL CONSTRAINT [break_glass_audit_ticket_chk] CHECK (LEN(LTRIM(RTRIM([statement_or_ticket]))) > 0),
    [outcome]             nvarchar(16)     NOT NULL CONSTRAINT [break_glass_audit_outcome_chk] CHECK ([outcome] IN (N'INTENT', N'APPLIED')),
    [rows_affected]       int              NULL,
    CONSTRAINT [break_glass_audit_rows_chk] CHECK (
        ([outcome] = N'INTENT'  AND [rows_affected] IS NULL) OR
        ([outcome] = N'APPLIED' AND [rows_affected] IS NOT NULL AND [rows_affected] >= 0)
    )
);
GO

-- Trigger must be the only statement in its batch.
CREATE TRIGGER [appspaces_control].[tr_break_glass_audit_append_only]
ON [appspaces_control].[break_glass_audit]
AFTER UPDATE, DELETE
AS
BEGIN
    SET NOCOUNT ON;
    THROW 51000, N'appspaces_control.break_glass_audit is append-only.', 1;
END;
GO
