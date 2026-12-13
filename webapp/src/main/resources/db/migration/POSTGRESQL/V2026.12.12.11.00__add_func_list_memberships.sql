-- Phase 4B step A2 (12 Dec 2026): lists the appspaces one user is a member of, for the Admin UI selection.
-- Read-only, SECURITY DEFINER, so the runtime role needs no direct access to the membership table.

CREATE FUNCTION appspaces_control.func_list_memberships(p_username text)
RETURNS TABLE (appspace_id uuid, slug varchar, status varchar)
LANGUAGE sql STABLE SECURITY DEFINER
SET search_path = pg_catalog, appspaces_control
AS $$
    SELECT r.appspace_id, r.slug, r.status
      FROM appspaces_control.appspace_membership m
      JOIN appspaces_control.appspace_registry r ON r.appspace_id = m.appspace_id
     WHERE m.username = p_username
     ORDER BY r.slug;
$$;

REVOKE ALL ON FUNCTION appspaces_control.func_list_memberships(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION appspaces_control.func_list_memberships(text) TO appuser_runtime;
