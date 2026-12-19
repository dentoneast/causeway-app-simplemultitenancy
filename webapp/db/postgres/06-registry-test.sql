\set ON_ERROR_STOP on
--
-- 06-registry-test.sql
--
-- Registry and resolution checks (plan phase 7). Run as the admin login (superuser), connected to the application
-- database, after Flyway migrations and 03-grants.sql. The admin uses SET ROLE to act as the migrator (registry
-- writes) and as the runtime role (access checks). Everything runs in one transaction that is always rolled back,
-- so no rows remain.
--
-- Required psql variables: runtime_role, migrator_role.
-- A failed check raises an exception; psql stops with a non-zero exit status (ON_ERROR_STOP).
--
-- Not covered here: cross-appspace row isolation (05-rls-isolation-test.sql), reserved slugs (provisioning script
-- in indeftly-appspace-core, db/postgres/appspace-provision.sql), and the application's status refusal
-- (AppspaceAccessGate_Test). Those are run separately.
--

BEGIN;

-- Registry names below are unqualified and resolve through search_path, set here to the directory schema.
-- directory_schema: default appspaces_directory; must match indeftly.appspace.directory.schema.
\if :{?directory_schema}
\else
\set directory_schema appspaces_directory
\endif
SELECT set_config('search_path', :'directory_schema' || ', public', true) \g /dev/null

-- ---------------------------------------------------------------------------------------------------------------
-- A. Registry writes, as the migrator (owner of the directory schema).
-- ---------------------------------------------------------------------------------------------------------------
SET ROLE :"migrator_role";

DO $a$
DECLARE
    v_s text;
BEGIN
    INSERT INTO appspace_registry (appspace_id, slug, display_name, status) VALUES
        ('00000000-0000-0000-0000-000000000a01', 'p7-one', 'P7 one', 'ACTIVE'),
        ('00000000-0000-0000-0000-000000000a02', 'p7-two', 'P7 two', 'ACTIVE'),
        ('00000000-0000-0000-0000-000000000a03', 'p7-off', 'P7 suspended', 'SUSPENDED'),
        ('00000000-0000-0000-0000-000000000a04', 'p7-gone', 'P7 archived', 'ARCHIVED');

    -- A1. Duplicate slug is rejected.
    BEGIN
        INSERT INTO appspace_registry (appspace_id, slug, display_name)
        VALUES ('00000000-0000-0000-0000-000000000a05', 'p7-one', 'Dup slug');
        RAISE EXCEPTION 'FAIL A1: duplicate slug accepted';
    EXCEPTION WHEN unique_violation THEN
        RAISE NOTICE 'PASS A1: duplicate slug rejected';
    END;

    -- A2. Duplicate appspace_id is rejected.
    BEGIN
        INSERT INTO appspace_registry (appspace_id, slug, display_name)
        VALUES ('00000000-0000-0000-0000-000000000a01', 'p7-new', 'Dup id');
        RAISE EXCEPTION 'FAIL A2: duplicate appspace_id accepted';
    EXCEPTION WHEN unique_violation THEN
        RAISE NOTICE 'PASS A2: duplicate appspace_id rejected';
    END;

    -- A3. Slugs with upper case, spaces, dots, underscores, or a leading or trailing hyphen are rejected by CHECK.
    FOREACH v_s IN ARRAY ARRAY['Acme', 'my app', '-acme', 'acme-', 'a_b', 'acme.corp'] LOOP
        BEGIN
            INSERT INTO appspace_registry (appspace_id, slug, display_name)
            VALUES (gen_random_uuid(), v_s, 'Bad slug');
            RAISE EXCEPTION 'FAIL A3: slug % accepted', v_s;
        EXCEPTION WHEN check_violation THEN
            NULL;
        END;
    END LOOP;
    RAISE NOTICE 'PASS A3: six invalid slugs rejected by CHECK';

    -- A4. Boundary slugs that match the pattern are accepted.
    INSERT INTO appspace_registry (appspace_id, slug, display_name) VALUES
        ('00000000-0000-0000-0000-000000000a06', 'a', 'One letter'),
        ('00000000-0000-0000-0000-000000000a07', 'a-b-c', 'Hyphenated');
    RAISE NOTICE 'PASS A4: one-letter and hyphenated slugs accepted';

    -- A5. Unknown status is rejected by CHECK.
    BEGIN
        INSERT INTO appspace_registry (appspace_id, slug, display_name, status)
        VALUES ('00000000-0000-0000-0000-000000000a08', 'p7-bogus', 'Bad status', 'BOGUS');
        RAISE EXCEPTION 'FAIL A5: unknown status accepted';
    EXCEPTION WHEN check_violation THEN
        RAISE NOTICE 'PASS A5: unknown status rejected';
    END;

    -- A6. Unknown plan code is rejected by the foreign key.
    BEGIN
        INSERT INTO appspace_registry (appspace_id, slug, display_name, plan_code)
        VALUES ('00000000-0000-0000-0000-000000000a09', 'p7-noplan', 'No plan', 'NO_SUCH_PLAN');
        RAISE EXCEPTION 'FAIL A6: unknown plan code accepted';
    EXCEPTION WHEN foreign_key_violation THEN
        RAISE NOTICE 'PASS A6: unknown plan code rejected by foreign key';
    END;
END
$a$;

RESET ROLE;

-- ---------------------------------------------------------------------------------------------------------------
-- B. Access as the runtime role: resolution allowed, direct registry access denied.
-- ---------------------------------------------------------------------------------------------------------------
SET ROLE :"runtime_role";

DO $b$
DECLARE
    n      integer;
    v_stat text;
BEGIN
    -- B1. Resolution returns the row for an existing slug.
    SELECT count(*), max(status) INTO n, v_stat FROM func_resolve_appspace('p7-one');
    IF n <> 1 OR v_stat <> 'ACTIVE' THEN
        RAISE EXCEPTION 'FAIL B1: resolve p7-one returned % row(s), status %', n, v_stat;
    END IF;
    RAISE NOTICE 'PASS B1: resolve of an existing slug returns its row';

    -- B2. Resolution returns no rows for an unknown slug.
    SELECT count(*) INTO n FROM func_resolve_appspace('no-such-slug');
    IF n <> 0 THEN
        RAISE EXCEPTION 'FAIL B2: resolve of unknown slug returned % row(s)', n;
    END IF;
    RAISE NOTICE 'PASS B2: resolve of an unknown slug returns no rows';

    -- B3. Resolution returns non-ACTIVE statuses too; the application refuses them (AppspaceAccessGate_Test).
    SELECT max(status) INTO v_stat FROM func_resolve_appspace('p7-off');
    IF v_stat <> 'SUSPENDED' THEN
        RAISE EXCEPTION 'FAIL B3: resolve p7-off returned status %', v_stat;
    END IF;
    RAISE NOTICE 'PASS B3: resolve returns SUSPENDED for a suspended appspace';

    -- B4-B7. Direct access to the registry table is denied for every DML verb.
    BEGIN
        PERFORM 1 FROM appspace_registry;
        RAISE EXCEPTION 'FAIL B4: runtime SELECT on registry allowed';
    EXCEPTION WHEN insufficient_privilege THEN
        RAISE NOTICE 'PASS B4: runtime SELECT on registry denied';
    END;
    BEGIN
        INSERT INTO appspace_registry (appspace_id, slug, display_name)
        VALUES (gen_random_uuid(), 'p7-rt', 'Runtime insert');
        RAISE EXCEPTION 'FAIL B5: runtime INSERT on registry allowed';
    EXCEPTION WHEN insufficient_privilege THEN
        RAISE NOTICE 'PASS B5: runtime INSERT on registry denied';
    END;
    BEGIN
        UPDATE appspace_registry SET display_name = 'x' WHERE slug = 'p7-one';
        RAISE EXCEPTION 'FAIL B6: runtime UPDATE on registry allowed';
    EXCEPTION WHEN insufficient_privilege THEN
        RAISE NOTICE 'PASS B6: runtime UPDATE on registry denied';
    END;
    BEGIN
        DELETE FROM appspace_registry WHERE slug = 'p7-one';
        RAISE EXCEPTION 'FAIL B7: runtime DELETE on registry allowed';
    EXCEPTION WHEN insufficient_privilege THEN
        RAISE NOTICE 'PASS B7: runtime DELETE on registry denied';
    END;

    -- B8. Runtime cannot create objects in simple (DDL denied).
    BEGIN
        CREATE TABLE simple.p7_probe (id integer);
        RAISE EXCEPTION 'FAIL B8: runtime CREATE TABLE in simple allowed';
    EXCEPTION WHEN insufficient_privilege THEN
        RAISE NOTICE 'PASS B8: runtime CREATE TABLE in simple denied';
    END;
END
$b$;

RESET ROLE;

-- ---------------------------------------------------------------------------------------------------------------
-- C. Application rows: foreign key to the registry, and uniqueness per appspace (runtime role, RLS applies).
-- ---------------------------------------------------------------------------------------------------------------
SET ROLE :"runtime_role";

DO $c$
BEGIN
    -- C1. Rows for appspace p7-one and p7-two.
    PERFORM set_config('app.current_appspace', '00000000-0000-0000-0000-000000000a01', false);
    INSERT INTO simple.simpleobject (id, name, version, appspace_id) VALUES (9100001, 'p7-a', 0, '00000000-0000-0000-0000-000000000a01');
    RAISE NOTICE 'PASS C1: insert into p7-one accepted';

    PERFORM set_config('app.current_appspace', '00000000-0000-0000-0000-000000000a02', false);
    INSERT INTO simple.simpleobject (id, name, version, appspace_id) VALUES (9100002, 'p7-a', 0, '00000000-0000-0000-0000-000000000a02');
    RAISE NOTICE 'PASS C2: same name in p7-two accepted (unique key is per appspace)';

    -- C3. Same id in another appspace is allowed (primary key is (appspace_id, id)).
    INSERT INTO simple.simpleobject (id, name, version, appspace_id) VALUES (9100001, 'p7-b', 0, '00000000-0000-0000-0000-000000000a02');
    RAISE NOTICE 'PASS C3: same id 9100001 in p7-two accepted';

    -- C4. Duplicate name within one appspace is rejected.
    BEGIN
        INSERT INTO simple.simpleobject (id, name, version, appspace_id) VALUES (9100003, 'p7-a', 0, '00000000-0000-0000-0000-000000000a02');
        RAISE EXCEPTION 'FAIL C4: duplicate name in p7-two accepted';
    EXCEPTION WHEN unique_violation THEN
        RAISE NOTICE 'PASS C4: duplicate name within p7-two rejected';
    END;

    -- C5. Duplicate id within one appspace is rejected.
    BEGIN
        INSERT INTO simple.simpleobject (id, name, version, appspace_id) VALUES (9100002, 'p7-c', 0, '00000000-0000-0000-0000-000000000a02');
        RAISE EXCEPTION 'FAIL C5: duplicate id in p7-two accepted';
    EXCEPTION WHEN unique_violation THEN
        RAISE NOTICE 'PASS C5: duplicate id within p7-two rejected';
    END;

    -- C6. Foreign key: an appspace_id that is not in the registry is refused.
    PERFORM set_config('app.current_appspace', '00000000-0000-0000-0000-0000000000ff', false);
    BEGIN
        INSERT INTO simple.simpleobject (id, name, version, appspace_id) VALUES (9100004, 'p7-x', 0, '00000000-0000-0000-0000-0000000000ff');
        RAISE EXCEPTION 'FAIL C6: row with unregistered appspace_id accepted';
    EXCEPTION WHEN foreign_key_violation THEN
        RAISE NOTICE 'PASS C6: row with unregistered appspace_id rejected by foreign key';
    END;
END
$c$;

RESET ROLE;

ROLLBACK;

\echo 'Registry and resolution checks: all checks passed (transaction rolled back).'
