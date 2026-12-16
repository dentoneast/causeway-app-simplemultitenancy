-- Provisioning control: lists Secman users who can bypass the appspace authorizor.
--
-- Causeway lets a user with the `causeway.sudo` role, or a perspective member, through without calling any authorizor.
-- Our AppspaceAuthorizor is therefore not applied to them. The rule is that client users must not hold these.
-- This script reports every such user and whether they have any appspace membership. It changes nothing.
--
-- Run by hand, read-only, as the migrator role (the runtime role cannot read the Secman tables):
--   psql -U appuser_migrator -d simplemultitenancy -f check-sudo-perspective.sql
--
-- Review: every row must be an internal operator. Any client user here is a provisioning error: remove the role,
-- then re-run. Record the run date and result in docs/POSTGRESQL_RLS_MULTIAPPSPACE_PLAN.md.
--
-- Perspective role name: the match below is `%perspective%` on the Secman role name. Causeway's perspective membership
-- source was not confirmed in code. Confirm the name against the Causeway setup before relying on an empty result.

\echo 'Users holding causeway.sudo or a perspective role (must be internal operators only):'

SELECT u.username,
       r.name AS role_name,
       (SELECT count(*) FROM appspaces_control.appspace_membership m WHERE m.username = u.username) AS membership_count
FROM causewayextsecman.applicationuser u
JOIN causewayextsecman.applicationuserroles ur ON ur.userid = u.id
JOIN causewayextsecman.applicationrole r      ON r.id = ur.roleid
WHERE r.name = 'causeway.sudo'
   OR r.name ILIKE '%perspective%'
ORDER BY u.username, r.name;
