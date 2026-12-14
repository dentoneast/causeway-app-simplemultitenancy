package domainapp.webapp.custom.auth;

import java.util.Optional;
import java.util.UUID;

import domainapp.webapp.custom.auth.AppspaceAccessStore.AuditEntry;
import domainapp.webapp.custom.auth.AppspaceAccessStore.Outcome;

/**
 * The appspace an operator selected for the Admin UI session (plan 4B, A2).
 * <p>
 * The selection is stored in the Wicket session as a {@link Selected}. It is made only when the operator is an unlocked
 * user, a member of the appspace, and the appspace is ACTIVE. {@link AdminAppspaceFilter} re-checks it on every request,
 * so a revoked membership ends the selection at the next request. A selection that ends is audited as REFUSED.
 */
public final class AdminAppspaceSelection {

    /** The Wicket session attribute that holds the {@link Selected} value. */
    public static final String SESSION_ATTRIBUTE = "domainapp.admin.selectedAppspace";

    static final String AUDIT_PATH = "admin:select";
    private static final String ACTIVE = "ACTIVE";

    private AdminAppspaceSelection() {}

    /** The selection stored in the session: the operator and the appspace they selected. */
    public record Selected(String username, UUID appspaceId) {}

    /**
     * Makes a selection when the operator may use the appspace. Every outcome is audited.
     *
     * @return the selection to store in the session, or empty when the operator may not select this appspace
     */
    static Optional<Selected> select(final AppspaceAccessStore store, final String username, final UUID appspaceId) {
        var refusal = refusal(store, username, appspaceId);
        if (refusal == null) {
            store.record(new AuditEntry(username, appspaceId, AUDIT_PATH, Outcome.GRANTED, "admin selection", ACTIVE, null));
            return Optional.of(new Selected(username, appspaceId));
        }
        store.record(new AuditEntry(username, appspaceId, AUDIT_PATH, Outcome.REFUSED, refusal, null, null));
        return Optional.empty();
    }

    /**
     * Re-checks a stored selection. A selection that no longer passes is audited as REFUSED and must be removed.
     *
     * @return true when the selection still stands
     */
    static boolean stillAllowed(final AppspaceAccessStore store, final Selected selected) {
        var refusal = refusal(store, selected.username(), selected.appspaceId());
        if (refusal == null) {
            return true;
        }
        store.record(new AuditEntry(
                selected.username(), selected.appspaceId(), AUDIT_PATH, Outcome.REFUSED,
                "selection ended: " + refusal, null, null));
        return false;
    }

    /** @return the reason the operator may not use the appspace, or null when they may */
    private static String refusal(final AppspaceAccessStore store, final String username, final UUID appspaceId) {
        if (!store.isUnlockedUser(username)) {
            return "user unknown or locked";
        }
        var access = store.lookup(username, appspaceId);
        if (access.isEmpty()) {
            return "appspace unknown";
        }
        if (!access.get().member()) {
            return "no membership";
        }
        if (!ACTIVE.equals(access.get().status())) {
            return "appspace not active";
        }
        return null;
    }
}
