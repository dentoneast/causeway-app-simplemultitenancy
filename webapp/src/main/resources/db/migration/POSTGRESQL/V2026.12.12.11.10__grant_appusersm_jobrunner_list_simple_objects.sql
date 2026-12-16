-- Grants the job identity `appusersm_jobrunner` the one permission its only job needs.
--
-- SampleJob (quartz/job) runs SimpleObjects.listAll inside an appspace. Nothing else is granted.
-- Any further permission for a new job must be added in a new migration, one row at a time.
--
-- Permission row: MEMBER VIEWING ALLOW on domainapp.modules.simple.dom.so.SimpleObjects#listAll.
--
-- Id comes from the ORM sequence (public.sequence, SEQ_GEN), bumped by one.
-- Idempotent: the grant is skipped when the row already exists.

DO $$
DECLARE
    v_new bigint;
    v_role bigint;
BEGIN
    SELECT id INTO v_role FROM causewayextsecman.applicationrole WHERE name = 'approlesm_jobrunner';
    IF v_role IS NULL THEN
        RAISE EXCEPTION 'role approlesm_jobrunner missing; V2026.12.12.11.05 must run first';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM causewayextsecman.applicationpermission
         WHERE roleid = v_role
           AND featuresort = 'MEMBER'
           AND featurefqn = 'domainapp.modules.simple.dom.so.SimpleObjects#listAll'
    ) THEN
        UPDATE public.sequence
           SET seq_count = seq_count + 1
         WHERE seq_name = 'SEQ_GEN'
        RETURNING seq_count::bigint INTO v_new;

        INSERT INTO causewayextsecman.applicationpermission
            (id, featurefqn, featuresort, mode, rule, version, roleid)
        VALUES
            (v_new, 'domainapp.modules.simple.dom.so.SimpleObjects#listAll', 'MEMBER', 'VIEWING', 'ALLOW', 0, v_role);
    END IF;
END
$$;
