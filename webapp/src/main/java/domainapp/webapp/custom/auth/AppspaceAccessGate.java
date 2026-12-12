package domainapp.webapp.custom.auth;

import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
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
 *   <li>the appspace status is {@code ACTIVE}. {@code PENDING} is refused as "not yet provisioned";</li>
 *   <li>the appspace has not expired, or it is within its grace period (Phase 4C). During the grace period reads
 *       are granted and writes are refused as "write refused in grace period". Past the grace period every request
 *       is refused as "expired".</li>
 * </ol>
 * Every outcome writes an audit row first. If the audit write fails, the exception propagates and the caller
 * refuses the request (fail closed).
 */
@Component
class AppspaceAccessGate {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    /** The result of a decision. {@code reason} is for the audit log, not for the client. */
    record Verdict(boolean granted, String reason, String appspaceStatus) {}

    private final AppspaceAccessStore store;
    private final Clock clock;

    @Autowired
    AppspaceAccessGate(final AppspaceAccessStore store) {
        this(store, Clock.systemUTC());
    }

    AppspaceAccessGate(final AppspaceAccessStore store, final Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    /**
     * @param username      the verified token subject
     * @param appspaceId    the verified {@code appspace_id} claim
     * @param method        the HTTP method, used to tell reads from writes during the grace period
     * @param path          the request path, for the audit row
     * @param clientAddress the remote address, for the audit row
     */
    Verdict decide(final String username, final UUID appspaceId, final String method, final String path,
            final String clientAddress) {
        var verdict = evaluate(username, appspaceId, isWrite(method, path));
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

    /**
     * A request that may change data. Every method other than GET, HEAD and OPTIONS is a write. GraphQL sends
     * queries and mutations both as POST, so any POST to {@code /graphql} counts as a write, because the body is not
     * read here (fail closed).
     */
    static boolean isWrite(final String method, final String path) {
        if (path.equals("/graphql") || path.startsWith("/graphql/")) {
            return "POST".equalsIgnoreCase(method);
        }
        return !SAFE_METHODS.contains(method.toUpperCase(Locale.ROOT));
    }

    private Verdict evaluate(final String username, final UUID appspaceId, final boolean write) {
        if (!store.isUnlockedUser(username)) {
            return refuse("user unknown or locked", null);
        }
        var access = store.lookup(username, appspaceId);
        if (access.isEmpty()) {
            return refuse("appspace unknown", null);
        }
        var appspace = access.get();
        var status = appspace.status();
        if (!appspace.member()) {
            return refuse("no membership", status);
        }
        if ("PENDING".equals(status)) {
            return refuse("not yet provisioned", status);
        }
        if (!"ACTIVE".equals(status)) {
            return refuse("appspace not active", status);
        }
        if (appspace.validUntil() != null) {
            var now = clock.instant();
            if (now.isAfter(appspace.validUntil())) {
                var graceEnd = appspace.validUntil().plus(Duration.ofDays(appspace.graceDays()));
                if (now.isAfter(graceEnd)) {
                    return refuse("expired", status);
                }
                // Grace period: reads are accepted, writes are refused (plan, Phase 4C).
                if (write) {
                    return refuse("write refused in grace period", status);
                }
                return new Verdict(true, "granted in grace period", status);
            }
        }
        return new Verdict(true, "granted", status);
    }

    private static Verdict refuse(final String reason, final String status) {
        return new Verdict(false, reason, status);
    }
}
