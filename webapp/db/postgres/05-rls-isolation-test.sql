\set ON_ERROR_STOP on
\if :{?directory_schema}
\else
\set directory_schema appspaces_directory
\endif
--
-- 05-rls-isolation-test.sql
--
-- Automated cross-appspace isolation check for simple.simpleobject through PostgreSQL row-level security
-- (plan phase 4B step 8). Runs as the runtime role (SET ROLE) inside one transaction that is always rolled back,
-- so no test rows remain.
--
-- Required psql variables: runtime_role.
-- Requires the appspace slugs 'appspace000' (the default appspace) and 'beta' to exist in :"directory_schema".appspace_registry.
-- A failed check raises an exception; psql stops with a non-zero exit status (ON_ERROR_STOP).
--

BEGIN;

-- Resolve both appspaces through the runtime role's allowed path (EXECUTE on func_resolve_appspace only).
SELECT appspace_id::text AS a FROM :"directory_schema".func_resolve_appspace('appspace000') \gset
SELECT appspace_id::text AS b FROM :"directory_schema".func_resolve_appspace('beta') \gset
-- Pass the ids into the DO block through custom settings (psql does not substitute inside $$ ... $$).
SELECT set_config('rlstest.a', :'a', false) AS a_set, set_config('rlstest.b', :'b', false) AS b_set;

-- Everything below runs as the runtime role, so RLS applies.
SET ROLE :"runtime_role";

DO $check$
DECLARE
    a       uuid := current_setting('rlstest.a')::uuid;
    b       uuid := current_setting('rlstest.b')::uuid;
    n       integer;
BEGIN
    -- 1. Writes as A are accepted.
    PERFORM set_config('app.current_appspace', a::text, false);
    INSERT INTO simple.simpleobject (id, name, version, appspace_id) VALUES (9000001, 'rls-test-a', 0, a);
    RAISE NOTICE 'PASS 1: insert as A accepted';

    -- 2. Writes as B are accepted.
    PERFORM set_config('app.current_appspace', b::text, false);
    INSERT INTO simple.simpleobject (id, name, version, appspace_id) VALUES (9000002, 'rls-test-b', 0, b);
    RAISE NOTICE 'PASS 2: insert as B accepted';

    -- 3. Reads as A see only A's row (count and lookup by key).
    PERFORM set_config('app.current_appspace', a::text, false);
    SELECT count(*) INTO n FROM simple.simpleobject WHERE name LIKE 'rls-test-%';
    IF n <> 1 THEN
        RAISE EXCEPTION 'FAIL 3: A sees % test rows, expected 1', n;
    END IF;
    SELECT count(*) INTO n FROM simple.simpleobject WHERE id = 9000002;
    IF n <> 0 THEN
        RAISE EXCEPTION 'FAIL 3: A can read B row by id';
    END IF;
    RAISE NOTICE 'PASS 3: reads as A do not return B rows';

    -- 4. A cannot insert a row tagged with B's appspace (WITH CHECK).
    BEGIN
        INSERT INTO simple.simpleobject (id, name, version, appspace_id) VALUES (9000003, 'rls-test-x', 0, b);
        RAISE EXCEPTION 'FAIL 4: insert of a B row as A was accepted';
    EXCEPTION WHEN insufficient_privilege THEN
        RAISE NOTICE 'PASS 4: insert of a B row as A rejected';
    END;

    -- 5. A cannot update B's row (USING hides it: zero rows match).
    UPDATE simple.simpleobject SET notes = 'changed by A' WHERE id = 9000002;
    GET DIAGNOSTICS n = ROW_COUNT;
    IF n <> 0 THEN
        RAISE EXCEPTION 'FAIL 5: A updated % row(s) of B', n;
    END IF;
    RAISE NOTICE 'PASS 5: update of B row as A affected 0 rows';

    -- 6. A cannot delete B's row.
    DELETE FROM simple.simpleobject WHERE id = 9000002;
    GET DIAGNOSTICS n = ROW_COUNT;
    IF n <> 0 THEN
        RAISE EXCEPTION 'FAIL 6: A deleted % row(s) of B', n;
    END IF;
    RAISE NOTICE 'PASS 6: delete of B row as A affected 0 rows';

    -- 7. A can reuse B's name: uniqueness is per appspace, so no duplicate-key signal crosses appspaces.
    INSERT INTO simple.simpleobject (id, name, version, appspace_id) VALUES (9000004, 'rls-test-b', 0, a);
    RAISE NOTICE 'PASS 7: A inserts a name already used by B (per-appspace unique key)';

    -- 8. Unset appspace fails closed: no rows visible and no writes accepted.
    PERFORM set_config('app.current_appspace', '', false);
    SELECT count(*) INTO n FROM simple.simpleobject WHERE name LIKE 'rls-test-%';
    IF n <> 0 THEN
        RAISE EXCEPTION 'FAIL 8: with no appspace set, % test rows visible', n;
    END IF;
    BEGIN
        INSERT INTO simple.simpleobject (id, name, version, appspace_id) VALUES (9000005, 'rls-test-n', 0, a);
        RAISE EXCEPTION 'FAIL 8: insert with no appspace set was accepted';
    EXCEPTION WHEN insufficient_privilege THEN
        RAISE NOTICE 'PASS 8: no appspace set: no rows visible, insert rejected';
    END;

    -- 9. Both appspaces' data is intact after the attempts above.
    PERFORM set_config('app.current_appspace', b::text, false);
    SELECT count(*) INTO n FROM simple.simpleobject WHERE id = 9000002 AND notes IS NULL;
    IF n <> 1 THEN
        RAISE EXCEPTION 'FAIL 9: B row was changed or removed';
    END IF;
    PERFORM set_config('app.current_appspace', a::text, false);
    SELECT count(*) INTO n FROM simple.simpleobject WHERE name LIKE 'rls-test-%';
    IF n <> 2 THEN
        RAISE EXCEPTION 'FAIL 9: A sees % test rows, expected 2 (its own rows)', n;
    END IF;
    RAISE NOTICE 'PASS 9: both appspaces keep their rows';
END
$check$;

ROLLBACK;

\echo 'RLS isolation test: all checks passed (transaction rolled back).'
