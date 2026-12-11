package domainapp.webapp.custom.auth;

import java.util.UUID;

import org.springframework.stereotype.Component;

import domainapp.webapp.custom.auth.AppspaceAccessStore.AuditEntry;
import domainapp.webapp.custom.auth.AppspaceAccessStore.Outcome;

/**
 * Decides whether a verified user may send a request for an appspace, and records every decision.
 * <p>
 * A request is granted only when all of these hold:
 * <ol>
 *   <li>the user is a Secman user and is unlocked (checked on every request, so a lock takes effect at once);</li>
 *   <li>the appspace exists;</li>
 *   <li>the user has a membership in that appspace (checked on every request, so a removed membership takes effect
 *       on the next request);</li>
 *   <li>the appspace status is {@code ACTIVE}.</li>
 * </ol>
 * Every outcome writes an audit row first. If the audit write fails, the exception propagates and the caller
 * refuses the request (fail closed).
 */
@Component
class AppspaceAccessGate {

    /** The result of a decision. {@code reason} is for the audit log, not for the client. */
    record Verdict(boolean granted, String reason, String appspaceStatus) {}

    private final AppspaceAccessStore store;

    AppspaceAccessGate(final AppspaceAccessStore store) {
        this.store = store;
    }

    /**
     * @param username      the verified token subject
     * @param appspaceId    the verified {@code appspace_id} claim
     * @param path          the request path, for the audit row
     * @param clientAddress the remote address, for the audit row
     */
    Verdict decide(final String username, final UUID appspaceId, final String path, final String clientAddress) {
        var verdict = evaluate(username, appspaceId);
        store.record(new AuditEntry(
                username,
                appspaceId,
                path,
                verdict.granted() ? Outcome.GRANTED : Outcome.REFUSED,
                verdict.reason(),
                verdict.appspaceStatus(),
                clientAddress));
        return verdict;
    }

    /**
     * Records a request that carries no verified identity (missing or invalid token). Nothing is granted.
     */
    Verdict refuseUnidentified(final String reason, final String path, final String clientAddress) {
        store.record(new AuditEntry(null, null, path, Outcome.REFUSED, reason, null, clientAddress));
        return new Verdict(false, reason, null);
    }

    private Verdict evaluate(final String username, final UUID appspaceId) {
        if (!store.isUnlockedUser(username)) {
            return refuse("user unknown or locked", null);
        }
        var access = store.lookup(username, appspaceId);
        if (access.isEmpty()) {
            return refuse("appspace unknown", null);
        }
        var status = access.get().status();
        if (!access.get().member()) {
            return refuse("no membership", status);
        }
        if (!"ACTIVE".equals(status)) {
            return refuse("appspace not active", status);
        }
        return new Verdict(true, "granted", status);
    }

    private static Verdict refuse(final String reason, final String status) {
        return new Verdict(false, reason, status);
    }
}
