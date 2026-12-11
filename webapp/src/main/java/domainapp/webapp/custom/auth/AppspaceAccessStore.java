package domainapp.webapp.custom.auth;

import java.util.Optional;
import java.util.UUID;

/**
 * Data access for the per-request access gate: Secman user state, appspace membership and the access audit.
 * <p>
 * The PostgreSQL implementation calls only {@code appspaces_control} functions and reads the Secman user table
 * (see V2026.12.11.10.00). The runtime role has no direct access to the membership or audit tables.
 */
interface AppspaceAccessStore {

    /** Membership of a user in an appspace, and the appspace status (for example ACTIVE). */
    record AppspaceAccess(boolean member, String status) {}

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
}
