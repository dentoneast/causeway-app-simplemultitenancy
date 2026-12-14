package domainapp.webapp.custom.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import domainapp.webapp.custom.appspace.AppspaceRequestContext;
import domainapp.webapp.custom.auth.AppspaceAccessStore.AppspaceAccess;

class AppspaceJobRunner_Test {

    private static final UUID APPSPACE = UUID.fromString("76ca6779-40f8-4a9c-8847-ea58a5ad8c70");
    private static final String JOB = "sample";

    /** Membership store as a stub. Records every audit row. */
    static final class FakeStore implements AppspaceAccessStore {
        boolean unlocked = true;
        Optional<AppspaceAccess> access = Optional.of(new AppspaceAccess(true, "ACTIVE"));
        RuntimeException failOnLookup;
        final List<AuditEntry> audit = new ArrayList<>();

        @Override
        public boolean isUnlockedUser(final String username) {
            return unlocked;
        }

        @Override
        public Optional<AppspaceAccess> lookup(final String username, final UUID appspaceId) {
            if (failOnLookup != null) {
                throw failOnLookup;
            }
            return access;
        }

        @Override
        public void record(final AuditEntry entry) {
            audit.add(entry);
        }
    }

    /** Runs the work on the calling thread, as the job user. Records the appspace bound while it runs. */
    static final class DirectInteraction implements JobInteraction {
        final List<String> users = new ArrayList<>();
        Optional<UUID> boundDuringWork = Optional.empty();

        @Override
        public <T> Optional<T> callAs(final String username, final Callable<T> work) {
            users.add(username);
            boundDuringWork = AppspaceRequestContext.verifiedAppspace();
            try {
                return Optional.ofNullable(work.call());
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private final FakeStore store = new FakeStore();
    private final DirectInteraction interaction = new DirectInteraction();
    private final AppspaceJobRunner runner = new AppspaceJobRunner(store, interaction);

    @AfterEach
    void unbind() {
        AppspaceRequestContext.clear();
    }

    @Test
    void runsTheWorkAsTheJobUserInTheBoundAppspaceAndAuditsTheStart() {
        var result = runner.runIn(APPSPACE, JOB, () -> "done");

        assertEquals(Optional.of("done"), result);
        assertEquals(List.of(AppspaceJobRunner.JOB_USER), interaction.users);
        assertEquals(Optional.of(APPSPACE), interaction.boundDuringWork);
        assertEquals(1, store.audit.size());
        assertEquals(AppspaceAccessStore.Outcome.GRANTED, store.audit.get(0).outcome());
        assertEquals("job:" + JOB, store.audit.get(0).requestedPath());
    }

    @Test
    void clearsTheBindingAfterTheRun() {
        runner.runIn(APPSPACE, JOB, () -> "done");

        assertEquals(Optional.empty(), AppspaceRequestContext.verifiedAppspace());
    }

    @Test
    void clearsTheBindingWhenTheWorkFails() {
        assertThrows(IllegalStateException.class, () -> runner.runIn(APPSPACE, JOB, () -> {
            throw new IllegalStateException("work failed");
        }));

        assertEquals(Optional.empty(), AppspaceRequestContext.verifiedAppspace());
    }

    @Test
    void refusesAJobUserWithNoMembershipAndDoesNotRunTheWork() {
        store.access = Optional.of(new AppspaceAccess(false, "ACTIVE"));
        var ran = new boolean[] {false};

        var thrown = assertThrows(IllegalStateException.class,
                () -> runner.runIn(APPSPACE, JOB, () -> ran[0] = true));

        assertFalse(ran[0]);
        assertTrue(thrown.getMessage().contains("no membership"));
        assertEquals(AppspaceAccessStore.Outcome.REFUSED, store.audit.get(0).outcome());
        assertEquals("no membership", store.audit.get(0).reason());
        assertEquals(Optional.empty(), AppspaceRequestContext.verifiedAppspace());
    }

    @Test
    void refusesAnAppspaceThatIsNotActive() {
        store.access = Optional.of(new AppspaceAccess(true, "SUSPENDED"));

        assertThrows(IllegalStateException.class, () -> runner.runIn(APPSPACE, JOB, () -> "never"));

        assertEquals("appspace not active", store.audit.get(0).reason());
        assertEquals("SUSPENDED", store.audit.get(0).appspaceStatus());
    }

    @Test
    void refusesAnUnknownAppspace() {
        store.access = Optional.empty();

        assertThrows(IllegalStateException.class, () -> runner.runIn(APPSPACE, JOB, () -> "never"));

        assertEquals("appspace unknown", store.audit.get(0).reason());
    }

    @Test
    void refusesWhenTheJobUserIsLockedOrMissing() {
        store.unlocked = false;

        assertThrows(IllegalStateException.class, () -> runner.runIn(APPSPACE, JOB, () -> "never"));

        assertEquals("job user unknown or locked", store.audit.get(0).reason());
        assertNull(store.audit.get(0).clientAddress());
    }

    @Test
    void membershipReadFailurePropagatesAndTheWorkDoesNotRun() {
        store.failOnLookup = new IllegalStateException("database unreachable");
        var ran = new boolean[] {false};

        var thrown = assertThrows(IllegalStateException.class,
                () -> runner.runIn(APPSPACE, JOB, () -> ran[0] = true));

        assertEquals("database unreachable", thrown.getMessage());
        assertFalse(ran[0]);
    }
}
