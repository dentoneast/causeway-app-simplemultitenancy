\set ON_ERROR_STOP on
--
-- 07-pool-and-index-test.sql
--
-- Plan phase 7 checks for connection reuse and index use on simple.simpleobject. Run as the admin login (superuser)
-- against the application database, after Flyway migrations and 03-grants.sql. Everything runs in one transaction that
-- is always rolled back, so no rows remain.
--
-- Pool reuse: the application sets app.current_appspace with set_config(..., false) on connection acquire and resets it
-- on release (AppspaceSessionListener). Checkouts are emulated here inside one session. A real pool would run the same
-- set and reset calls, and the session setting is not transactional.
--
-- Index use: planner data is loaded as admin with triggers disabled (session_replication_role = replica), so the
-- record-limit triggers do not apply to the test load. The EXPLAIN checks run as the runtime role, so the RLS predicate
-- is part of the plan.
--
-- Required psql variables: runtime_role.
-- Requires the appspace slugs 'appspace000' (the default appspace) and 'beta' to exist in appspace_registry.
-- A failed check raises an exception; psql stops with a non-zero exit status (ON_ERROR_STOP).
--

BEGIN;

-- Registry names below are unqualified and resolve through search_path, set here to the directory schema.
-- directory_schema: default appspaces_directory; must match indeftly.appspace.directory.schema.
\if :{?directory_schema}
\else
\set directory_schema appspaces_directory
\endif
SELECT set_config('search_path', :'directory_schema' || ', public', true) \g /dev/null

SELECT appspace_id::text AS a FROM appspace_registry WHERE slug = 'appspace000' \gset
SELECT appspace_id::text AS b FROM appspace_registry WHERE slug = 'beta' \gset
SELECT set_config('p7pool.a', :'a', false) AS a_set, set_config('p7pool.b', :'b', false) AS b_set;

-- ---------------------------------------------------------------------------------------------------------------
-- Load planner data as admin, with triggers off (rolled back at the end).
-- ---------------------------------------------------------------------------------------------------------------
SET LOCAL session_replication_role = replica;

INSERT INTO simple.simpleobject (id, name, version, appspace_id)
SELECT 20000000 + g, 'idx-a-' || g, 0, :'a'::uuid FROM generate_series(1, 20000) g;
INSERT INTO simple.simpleobject (id, name, version, appspace_id)
SELECT 20000000 + g, 'idx-b-' || g, 0, :'b'::uuid FROM generate_series(1, 20000) g;
ANALYZE simple.simpleobject;

-- Everything below runs as the runtime role, so RLS applies.
SET ROLE :"runtime_role";

DO $pool$
DECLARE
    a     uuid := current_setting('p7pool.a')::uuid;
    b     uuid := current_setting('p7pool.b')::uuid;
    n     integer;
BEGIN
    -- Seed one row per appspace, written in that appspace's context.
    PERFORM set_config('app.current_appspace', a::text, false);
    INSERT INTO simple.simpleobject (id, name, version, appspace_id) VALUES (31000001, 'pool-a', 0, a);
    PERFORM set_config('app.current_appspace', '', false);
    PERFORM set_config('app.current_appspace', b::text, false);
    INSERT INTO simple.simpleobject (id, name, version, appspace_id) VALUES (31000002, 'pool-b', 0, b);
    PERFORM set_config('app.current_appspace', '', false);

    -- D1. Checkout as A: sees only A's pool row.
    PERFORM set_config('app.current_appspace', a::text, false);
    SELECT count(*) INTO n FROM simple.simpleobject WHERE name LIKE 'pool-%';
    IF n <> 1 OR NOT EXISTS (SELECT 1 FROM simple.simpleobject WHERE name = 'pool-a') THEN
        RAISE EXCEPTION 'FAIL D1: checkout as A sees % pool row(s)', n;
    END IF;
    RAISE NOTICE 'PASS D1: checkout as A sees only pool-a';

    -- D2. Release (reset), then checkout as B on the same connection: sees only B's row.
    PERFORM set_config('app.current_appspace', '', false);
    PERFORM set_config('app.current_appspace', b::text, false);
    SELECT count(*) INTO n FROM simple.simpleobject WHERE name LIKE 'pool-%';
    IF n <> 1 OR NOT EXISTS (SELECT 1 FROM simple.simpleobject WHERE name = 'pool-b') THEN
        RAISE EXCEPTION 'FAIL D2: second checkout as B sees % pool row(s)', n;
    END IF;
    RAISE NOTICE 'PASS D2: reused connection as B sees only pool-b (no A rows)';

    -- D3. Release, then checkout with no appspace: fails closed (no rows).
    PERFORM set_config('app.current_appspace', '', false);
    SELECT count(*) INTO n FROM simple.simpleobject WHERE name LIKE 'pool-%';
    IF n <> 0 THEN
        RAISE EXCEPTION 'FAIL D3: after release with no appspace, % pool row(s) visible', n;
    END IF;
    RAISE NOTICE 'PASS D3: after release with no appspace set, no rows visible';

    -- D4. A reset made in a transaction that is rolled back is undone. Without the release call in the listener,
    -- the setting from the previous checkout would still be present for the next one.
    BEGIN
        PERFORM set_config('app.current_appspace', a::text, false);
        RAISE EXCEPTION 'force rollback';
    EXCEPTION WHEN raise_exception THEN
        NULL;
    END;
    SELECT count(*) INTO n FROM simple.simpleobject WHERE name LIKE 'pool-%';
    IF n <> 0 THEN
        RAISE EXCEPTION 'FAIL D4: setting survived a rolled-back block (% rows)', n;
    END IF;
    RAISE NOTICE 'PASS D4: a rolled-back set_config does not leak to the next checkout';
END
$pool$;

DO $explain$
DECLARE
    v_line  text;
    v_plan  text;
BEGIN
    PERFORM set_config('app.current_appspace', current_setting('p7pool.a'), false);

    -- E1. Primary key lookup: index on (appspace_id, id) with appspace_id in the index condition.
    v_plan := '';
    FOR v_line IN EXECUTE 'EXPLAIN (COSTS OFF) SELECT id, name FROM simple.simpleobject WHERE id = 20000005' LOOP
        v_plan := v_plan || v_line || E'\n';
    END LOOP;
    IF v_plan !~ 'Index (Only )?Scan using simpleobject_pkey' OR v_plan !~ 'Index Cond: \(\(appspace_id' THEN
        RAISE EXCEPTION 'FAIL E1: primary key lookup plan does not lead with appspace_id: %', v_plan;
    END IF;
    RAISE NOTICE 'PASS E1: primary key lookup uses simpleobject_pkey with appspace_id leading';

    -- E2. Unique key lookup by name: index on (appspace_id, name) with appspace_id in the index condition.
    v_plan := '';
    FOR v_line IN EXECUTE 'EXPLAIN (COSTS OFF) SELECT id FROM simple.simpleobject WHERE name = ''idx-a-5''' LOOP
        v_plan := v_plan || v_line || E'\n';
    END LOOP;
    IF v_plan !~ 'Index (Only )?Scan using simpleobject__appspace_name__unq' OR v_plan !~ 'Index Cond: \(\(appspace_id' THEN
        RAISE EXCEPTION 'FAIL E2: unique key lookup plan does not lead with appspace_id: %', v_plan;
    END IF;
    RAISE NOTICE 'PASS E2: unique key lookup uses simpleobject__appspace_name__unq with appspace_id leading';

    PERFORM set_config('app.current_appspace', '', false);
END
$explain$;

RESET ROLE;

ROLLBACK;

\echo 'Pool reuse and index checks: all checks passed (transaction rolled back).'
