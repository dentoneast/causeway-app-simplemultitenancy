-- Provisions the unattended-job identity `appusersm_jobrunner` (see AppspaceJobRunner.JOB_USER).
--
-- This is the single exception to manual provisioning. Everything else stays manual.
--
-- Secman user : UNLOCKED (AppspaceJobRunner refuses a locked job user), no password,
--               so it cannot sign in interactively.
-- Secman role : `approlesm_jobrunner`, with NO ApplicationPermission rows. Permissions
--               needed by a specific job must be granted explicitly, not here.
-- Membership  : APPSPACE_MEMBER in the `default` appspace only. Other appspaces need
--               manual rows.
--
-- Ids come from the ORM sequence (public.sequence, SEQ_GEN). Three ids are reserved by
-- bumping the counter. The two used ids are strictly below the stored counter, so the
-- ORM never issues them again.
--
-- Idempotent: each insert is skipped or ignored when it already exists.

DO $$
DECLARE
    v_new bigint;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM causewayextsecman.applicationuser WHERE username = 'appusersm_jobrunner')
       OR NOT EXISTS (SELECT 1 FROM causewayextsecman.applicationrole WHERE name = 'approlesm_jobrunner') THEN
        UPDATE public.sequence
           SET seq_count = seq_count + 3
         WHERE seq_name = 'SEQ_GEN'
        RETURNING seq_count::bigint INTO v_new;

        IF NOT EXISTS (SELECT 1 FROM causewayextsecman.applicationuser WHERE username = 'appusersm_jobrunner') THEN
            INSERT INTO causewayextsecman.applicationuser
                (id, accounttype, status, username, version)
            VALUES
                (v_new - 2, 'LOCAL', 'UNLOCKED', 'appusersm_jobrunner', 0);
        END IF;

        IF NOT EXISTS (SELECT 1 FROM causewayextsecman.applicationrole WHERE name = 'approlesm_jobrunner') THEN
            INSERT INTO causewayextsecman.applicationrole
                (id, description, name, version)
            VALUES
                (v_new - 1, 'Unattended job runner (AppspaceJobRunner). No permissions granted.', 'approlesm_jobrunner', 0);
        END IF;
    END IF;
END
$$;

INSERT INTO causewayextsecman.applicationuserroles (roleid, userid)
SELECT r.id, u.id
  FROM causewayextsecman.applicationrole r
  JOIN causewayextsecman.applicationuser u ON u.username = 'appusersm_jobrunner'
 WHERE r.name = 'approlesm_jobrunner'
ON CONFLICT (roleid, userid) DO NOTHING;

INSERT INTO appspaces_control.appspace_membership (appspace_id, username, role)
VALUES ('00000000-0000-0000-0000-000000000001', 'appusersm_jobrunner', 'APPSPACE_MEMBER')
ON CONFLICT (appspace_id, username) DO NOTHING;
