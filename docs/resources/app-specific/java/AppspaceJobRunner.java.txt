package domainapp.webapp.custom.auth;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;

import org.springframework.stereotype.Component;

import domainapp.webapp.custom.appspace.AppspaceRequestContext;
import domainapp.webapp.custom.auth.AppspaceAccessStore.AuditEntry;
import domainapp.webapp.custom.auth.AppspaceAccessStore.Outcome;

/**
 * Runs unattended work in one appspace, as the job identity (plan 4B, J1).
 * <p>
 * Before the work runs, the job identity must be an unlocked Secman user, the appspace must exist, the identity must
 * have a membership in it, and the appspace must be {@code ACTIVE}. Each run is audited: GRANTED when it starts, and
 * REFUSED with the reason when a check fails. A refused run does not run the work and does not fall back to any other
 * appspace. The appspace is bound only for the work, and the binding is cleared in a {@code finally}.
 * <p>
 * The work runs in an interaction as {@link #JOB_USER}, so the per-action {@link AppspaceAuthorizor} also applies. The
 * same membership check runs again there.
 */
@Component
public class AppspaceJobRunner {

    /** The Secman role and user name of the unattended job identity. One identity serves every appspace. */
    public static final String JOB_USER = "appspace_jobrunner";

    private static final String PATH_PREFIX = "job:";
    private static final String ACTIVE = "ACTIVE";

    private final AppspaceAccessStore store;
    private final JobInteraction interaction;

    AppspaceJobRunner(final AppspaceAccessStore store, final JobInteraction interaction) {
        this.store = store;
        this.interaction = interaction;
    }

    /**
     * Runs the work in the given appspace.
     *
     * @param appspaceId the appspace the job is configured for
     * @param jobName    the job name, for the audit row
     * @param work       the work to run in the appspace
     * @return the result of the work
     * @throws IllegalStateException when a check refuses the run; the work is not run
     */
    public <T> Optional<T> runIn(final UUID appspaceId, final String jobName, final Callable<T> work) {
        var path = PATH_PREFIX + jobName;
        if (!store.isUnlockedUser(JOB_USER)) {
            throw refuse(appspaceId, path, "job user unknown or locked", null);
        }
        var access = store.lookup(JOB_USER, appspaceId);
        if (access.isEmpty()) {
            throw refuse(appspaceId, path, "appspace unknown", null);
        }
        var status = access.get().status();
        if (!access.get().member()) {
            throw refuse(appspaceId, path, "no membership", status);
        }
        if (!ACTIVE.equals(status)) {
            throw refuse(appspaceId, path, "appspace not active", status);
        }
        store.record(new AuditEntry(JOB_USER, appspaceId, path, Outcome.GRANTED, "job run started", status, null));
        AppspaceRequestContext.bind(appspaceId);
        try {
            return interaction.callAs(JOB_USER, work);
        } finally {
            AppspaceRequestContext.clear();
        }
    }

    private IllegalStateException refuse(
            final UUID appspaceId,
            final String path,
            final String reason,
            final String status) {
        store.record(new AuditEntry(JOB_USER, appspaceId, path, Outcome.REFUSED, reason, status, null));
        return new IllegalStateException(
                path + " refused in appspace " + appspaceId + ": " + reason);
    }
}
