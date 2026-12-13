package domainapp.webapp.custom.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import domainapp.webapp.custom.auth.AdminAppspaceSelection.Selected;
import domainapp.webapp.custom.auth.AppspaceAccessStore.AppspaceAccess;
import domainapp.webapp.custom.auth.AppspaceAccessStore.AuditEntry;
import domainapp.webapp.custom.auth.AppspaceAccessStore.Outcome;

class AdminAppspaceSelection_Test {

    private static final UUID APPSPACE = UUID.fromString("76ca6779-40f8-4a9c-8847-ea58a5ad8c70");
    private static final String OPERATOR = "ops-alice";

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

    private final FakeStore store = new FakeStore();

    @Test
    void aMemberInAnActiveAppspaceCanSelectIt() {
        var selected = AdminAppspaceSelection.select(store, OPERATOR, APPSPACE);

        assertEquals(Optional.of(new Selected(OPERATOR, APPSPACE)), selected);
        assertEquals(Outcome.GRANTED, store.audit.get(0).outcome());
        assertEquals(AdminAppspaceSelection.AUDIT_PATH, store.audit.get(0).requestedPath());
    }

    @Test
    void aNonMemberCannotSelectTheAppspaceAndTheRefusalIsAudited() {
        store.access = Optional.of(new AppspaceAccess(false, "ACTIVE"));

        assertEquals(Optional.empty(), AdminAppspaceSelection.select(store, OPERATOR, APPSPACE));
        assertEquals(Outcome.REFUSED, store.audit.get(0).outcome());
        assertEquals("no membership", store.audit.get(0).reason());
    }

    @Test
    void anInactiveOrUnknownAppspaceCannotBeSelected() {
        store.access = Optional.of(new AppspaceAccess(true, "SUSPENDED"));
        assertEquals(Optional.empty(), AdminAppspaceSelection.select(store, OPERATOR, APPSPACE));
        assertEquals("appspace not active", store.audit.get(0).reason());

        store.access = Optional.empty();
        assertEquals(Optional.empty(), AdminAppspaceSelection.select(store, OPERATOR, APPSPACE));
        assertEquals("appspace unknown", store.audit.get(1).reason());
    }

    @Test
    void aLockedOperatorCannotSelect() {
        store.unlocked = false;

        assertEquals(Optional.empty(), AdminAppspaceSelection.select(store, OPERATOR, APPSPACE));
        assertEquals("user unknown or locked", store.audit.get(0).reason());
    }

    @Test
    void aStoredSelectionStandsWhileTheMembershipHolds() {
        assertTrue(AdminAppspaceSelection.stillAllowed(store, new Selected(OPERATOR, APPSPACE)));
        assertTrue(store.audit.isEmpty(), "a standing selection is not audited on every request");
    }

    @Test
    void aRevokedMembershipEndsTheSelectionAndIsAudited() {
        store.access = Optional.of(new AppspaceAccess(false, "ACTIVE"));

        assertFalse(AdminAppspaceSelection.stillAllowed(store, new Selected(OPERATOR, APPSPACE)));
        assertEquals(Outcome.REFUSED, store.audit.get(0).outcome());
        assertEquals("selection ended: no membership", store.audit.get(0).reason());
    }

    @Test
    void aFailedMembershipReadPropagatesSoTheSelectionIsNotKept() {
        store.failOnLookup = new IllegalStateException("database unreachable");

        assertThrows(IllegalStateException.class,
                () -> AdminAppspaceSelection.stillAllowed(store, new Selected(OPERATOR, APPSPACE)));
    }
}
