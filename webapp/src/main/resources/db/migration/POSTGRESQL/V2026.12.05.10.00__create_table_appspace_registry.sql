-- Phase 2 of docs/POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md: appspace registry.
--
-- The registry is the directory of appspaces (the same idea as a tenant). It is NOT under the
-- appspace RLS policy (phase 3). The runtime role has no table privileges on it; grants are
-- revoked in webapp/db/postgres/03-grants.sql, because default privileges would otherwise grant DML.
-- The runtime role resolves slugs through simple.func_resolve_appspace (SECURITY DEFINER).

CREATE TABLE simple.appspace_registry (
    registry_id   BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    appspace_id   UUID          NOT NULL UNIQUE,
    slug          VARCHAR(63)   NOT NULL UNIQUE,
    display_name  VARCHAR(120)  NOT NULL,
    description   VARCHAR(1000),
    status        VARCHAR(16)   NOT NULL DEFAULT 'PENDING',
    time_zone     VARCHAR(64)   NOT NULL DEFAULT 'UTC',
    locale        VARCHAR(16)   NOT NULL DEFAULT 'en',
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version       INTEGER       NOT NULL DEFAULT 0,
    CONSTRAINT appspace_registry_slug_chk
        CHECK (slug ~ '^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$'),
    CONSTRAINT appspace_registry_status_chk
        CHECK (status IN ('PENDING', 'ACTIVE', 'SUSPENDED', 'ARCHIVED'))
);

-- Seed the default appspace, used by phase 3 to backfill existing rows.
INSERT INTO simple.appspace_registry (appspace_id, slug, display_name, description, status)
VALUES ('00000000-0000-0000-0000-000000000001', 'default', 'Default appspace',
        'Seeded appspace used to backfill existing data.', 'ACTIVE');

-- Slug resolution. Returns the row for a slug, whatever its status; the application decides
-- what each status means (see the plan, phase 2 step 5).
CREATE FUNCTION simple.func_resolve_appspace(p_slug text)
RETURNS TABLE (appspace_id uuid, status varchar)
LANGUAGE sql STABLE SECURITY DEFINER
SET search_path = pg_catalog, simple
AS $$
    SELECT r.appspace_id, r.status
      FROM simple.appspace_registry r
     WHERE r.slug = p_slug;
$$;

-- Functions are executable by PUBLIC by default. Only the runtime role is granted EXECUTE (03-grants.sql).
REVOKE ALL ON FUNCTION simple.func_resolve_appspace(text) FROM PUBLIC;
