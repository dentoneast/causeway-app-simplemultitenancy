package domainapp.webapp.custom.auth;

import indeftly.appspace.access.AppspaceAccessStore;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.apache.causeway.applib.Identifier;
import org.apache.causeway.applib.services.iactnlayer.InteractionContext;
import org.apache.causeway.applib.services.user.UserMemento;
import org.apache.causeway.core.security.authorization.Authorizor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import indeftly.appspace.context.AppspaceRequestContext;
import indeftly.appspace.access.AppspaceAccessStore.AppspaceAccess;

class AppspaceAuthorizor_Test {

    private static final UUID APPSPACE = UUID.fromString("76ca6779-40f8-4a9c-8847-ea58a5ad8c70");
    private static final String USER = "alice";

    /** Secman's authorizor as a stub: a fixed answer, and a count of calls. */
    static final class FakeSecman implements Authorizor {
        boolean allows = true;
        int calls;

        @Override
        public boolean isVisible(final InteractionContext authentication, final Identifier identifier) {
            calls++;
            return allows;
        }

        @Override
        public boolean isUsable(final InteractionContext authentication, final Identifier identifier) {
            calls++;
            return allows;
        }
    }

    /** Membership store as a stub. Records the username and appspace of each lookup. */
    static final class FakeStore implements AppspaceAccessStore {
        Optional<AppspaceAccess> access = Optional.of(new AppspaceAccess(true, "ACTIVE"));
        RuntimeException failOnLookup;
        final List<String> lookups = new ArrayList<>();

        @Override
        public boolean isUnlockedUser(final String username) {
            return true;
        }

        @Override
        public Optional<AppspaceAccess> lookup(final String username, final UUID appspaceId) {
            if (failOnLookup != null) {
                throw failOnLookup;
            }
            lookups.add(username + "@" + appspaceId);
            return access;
        }

        @Override
        public void record(final AuditEntry entry) {
            // not used by the authorizor
        }
    }

    private final FakeSecman secman = new FakeSecman();
    private final FakeStore store = new FakeStore();
    private final AppspaceAuthorizor authorizor = new AppspaceAuthorizor(store, secman);
    private final InteractionContext alice = InteractionContext.ofUserWithSystemDefaults(UserMemento.ofName(USER));

    @AfterEach
    void unbind() {
        AppspaceRequestContext.clear();
    }

    @Test
    void grantsWhenBoundMemberAndSecmanAllows() {
        AppspaceRequestContext.bind(APPSPACE);

        assertTrue(authorizor.isUsable(alice, null));
        assertTrue(authorizor.isVisible(alice, null));
        assertEquals(List.of(USER + "@" + APPSPACE, USER + "@" + APPSPACE), store.lookups);
    }

    @Test
    void refusesWhenNotAMemberOfTheBoundAppspace() {
        AppspaceRequestContext.bind(APPSPACE);
        store.access = Optional.of(new AppspaceAccess(false, "ACTIVE"));

        assertFalse(authorizor.isUsable(alice, null));
        assertFalse(authorizor.isVisible(alice, null));
    }

    @Test
    void refusesWhenTheAppspaceIsUnknown() {
        AppspaceRequestContext.bind(APPSPACE);
        store.access = Optional.empty();

        assertFalse(authorizor.isUsable(alice, null));
    }

    @Test
    void refusesWhenSecmanRefusesEvenForAMember() {
        AppspaceRequestContext.bind(APPSPACE);
        secman.allows = false;

        assertFalse(authorizor.isUsable(alice, null));
        assertFalse(authorizor.isVisible(alice, null));
    }

    @Test
    void unboundWorkIsDecidedBySecmanAlone() {
        // No binding: internal work such as the Quartz job. Membership is not looked up.
        assertTrue(authorizor.isUsable(alice, null));

        secman.allows = false;
        assertFalse(authorizor.isUsable(alice, null));
        assertEquals(List.of(), store.lookups);
    }

    @Test
    void membershipIsLookedUpForTheInteractionUserAndTheBoundAppspace() {
        AppspaceRequestContext.bind(APPSPACE);
        var bob = InteractionContext.ofUserWithSystemDefaults(UserMemento.ofName("bob"));

        authorizor.isUsable(bob, null);

        assertEquals(List.of("bob@" + APPSPACE), store.lookups);
    }

    @Test
    void boundAppspaceWithoutAUserIsRefused() {
        AppspaceRequestContext.bind(APPSPACE);

        assertFalse(authorizor.isUsable(null, null));
    }

    @Test
    void secmanIsConsultedFirstAndNotAtAllWhenItRefuses() {
        AppspaceRequestContext.bind(APPSPACE);
        secman.allows = false;

        authorizor.isUsable(alice, null);

        assertEquals(1, secman.calls);
        assertEquals(List.of(), store.lookups);
    }

    @Test
    void membershipReadFailurePropagatesSoTheCheckFailsClosed() {
        AppspaceRequestContext.bind(APPSPACE);
        store.failOnLookup = new IllegalStateException("database unreachable");

        var thrown = assertThrows(IllegalStateException.class, () -> authorizor.isUsable(alice, null));
        assertEquals("database unreachable", thrown.getMessage());
    }

    @Test
    void chooserSelectsTheAppspaceAuthorizorFromTheRegisteredOnes() {
        var chooser = new AppspaceAuthorizorConfig().appspaceAuthorizorChooser();

        assertSame(authorizor, chooser.chooseFrom(List.of(secman, authorizor)));
    }

    @Test
    void chooserFailsWhenTheAppspaceAuthorizorIsNotRegistered() {
        var chooser = new AppspaceAuthorizorConfig().appspaceAuthorizorChooser();

        assertThrows(IllegalStateException.class, () -> chooser.chooseFrom(List.of(secman)));
    }
}
