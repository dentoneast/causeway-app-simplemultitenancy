package domainapp.webapp.custom.auth;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Data access for the per-request access gate: Secman user state, appspace membership and the access audit.
 * <p>
 * The PostgreSQL implementation calls only {@code appspaces_control} functions and reads the Secman user table
 * (see V2026.12.11.10.00). The runtime role has no direct access to the membership or audit tables.
 */
interface AppspaceAccessStore {

    /**
     * Membership of a user in an appspace, the appspace status (for example ACTIVE), and its entitlement.
     * {@code validUntil} is null when the appspace does not expire.
     */
    record AppspaceAccess(boolean member, String status, Instant validUntil, int graceDays) {

        /** An appspace that does not expire, with the default grace period. */
        AppspaceAccess(final boolean member, final String status) {
            this(member, status, null, DEFAULT_GRACE_DAYS);
        }
    }

    /** Default grace period in days, the same as the column default in V2026.12.12.10.00. */
    int DEFAULT_GRACE_DAYS = 14;

    enum Outcome { GRANTED, REFUSED }

    record AuditEntry(
            String username,
            UUID appspaceId,
            String requestedPath,
            Outcome outcome,
            String reason,
            String appspaceStatus,
            String clientAddress) {}

    /** @return true when a Secman user with this name exists and is unlocked */
    boolean isUnlockedUser(String username);

    /** @return the membership and status, or empty when the appspace is unknown */
    Optional<AppspaceAccess> lookup(String username, UUID appspaceId);

    /** Appends one audit row. A failure must propagate, so that the request is refused. */
    void record(AuditEntry entry);

    /** One appspace the user is a member of, for the Admin UI selection list. */
    record AppspaceChoice(UUID appspaceId, String slug, String status) {}

    /**
     * The appspaces the user is a member of. The default returns none, so a store that does not override it offers no
     * choice (fail closed). The PostgreSQL store calls {@code appspaces_control.func_list_memberships}.
     */
    default List<AppspaceChoice> memberships(String username) {
        return List.of();
    }
}
