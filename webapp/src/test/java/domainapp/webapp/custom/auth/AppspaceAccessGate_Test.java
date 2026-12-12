package domainapp.webapp.custom.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import domainapp.webapp.custom.auth.AppspaceAccessStore.AppspaceAccess;
import domainapp.webapp.custom.auth.AppspaceAccessStore.AuditEntry;
import domainapp.webapp.custom.auth.AppspaceAccessStore.Outcome;

class AppspaceAccessGate_Test {

    private static final UUID APPSPACE = UUID.fromString("76ca6779-40f8-4a9c-8847-ea58a5ad8c70");
    private static final String USER = "alice";
    private static final String PATH = "/restful/objects/x";
    private static final String CLIENT = "203.0.113.7";

    /** In-memory store. Records every audit entry; can be told to fail the audit write. */
    static final class FakeStore implements AppspaceAccessStore {
        boolean unlocked = true;
        Optional<AppspaceAccess> access = Optional.of(new AppspaceAccess(true, "ACTIVE"));
        RuntimeException failOnRecord;
        final List<AuditEntry> audit = new ArrayList<>();

        @Override
        public boolean isUnlockedUser(final String username) {
            return unlocked;
        }

        @Override
        public Optional<AppspaceAccess> lookup(final String username, final UUID appspaceId) {
            return access;
        }

        @Override
        public void record(final AuditEntry entry) {
            if (failOnRecord != null) {
                throw failOnRecord;
            }
            audit.add(entry);
        }
    }

    private final FakeStore store = new FakeStore();
    private final AppspaceAccessGate gate = new AppspaceAccessGate(store);

    @Test
    void grantsUnlockedMemberOfActiveAppspace() {
        var verdict = gate.decide(USER, APPSPACE, "GET", PATH, CLIENT);

        assertTrue(verdict.granted());
        assertEquals("granted", verdict.reason());
        assertEquals(1, store.audit.size());
        assertEquals(Outcome.GRANTED, store.audit.get(0).outcome());
        assertEquals(USER, store.audit.get(0).username());
        assertEquals(APPSPACE, store.audit.get(0).appspaceId());
        assertEquals(CLIENT, store.audit.get(0).clientAddress());
    }

    @Test
    void refusesLockedOrUnknownUser() {
        store.unlocked = false;

        var verdict = gate.decide(USER, APPSPACE, "GET", PATH, CLIENT);

        assertFalse(verdict.granted());
        assertEquals("user unknown or locked", verdict.reason());
        assertEquals(Outcome.REFUSED, store.audit.get(0).outcome());
    }

    @Test
    void refusesUnknownAppspace() {
        store.access = Optional.empty();

        var verdict = gate.decide(USER, APPSPACE, "GET", PATH, CLIENT);

        assertFalse(verdict.granted());
        assertEquals("appspace unknown", verdict.reason());
        assertEquals(Outcome.REFUSED, store.audit.get(0).outcome());
    }

    @Test
    void refusesUserWithoutMembershipAndKeepsStatusForAudit() {
        store.access = Optional.of(new AppspaceAccess(false, "ACTIVE"));

        var verdict = gate.decide(USER, APPSPACE, "GET", PATH, CLIENT);

        assertFalse(verdict.granted());
        assertEquals("no membership", verdict.reason());
        assertEquals("ACTIVE", store.audit.get(0).appspaceStatus());
    }

    @Test
    void refusesMemberOfAppspaceThatIsNotActive() {
        for (var status : List.of("SUSPENDED", "ARCHIVED")) {
            store.access = Optional.of(new AppspaceAccess(true, status));

            var verdict = gate.decide(USER, APPSPACE, "GET", PATH, CLIENT);

            assertFalse(verdict.granted(), status);
            assertEquals("appspace not active", verdict.reason(), status);
        }
        assertEquals(2, store.audit.size());
    }

    @Test
    void refusesPendingAppspaceAsNotYetProvisioned() {
        store.access = Optional.of(new AppspaceAccess(true, "PENDING"));

        var verdict = gate.decide(USER, APPSPACE, "GET", PATH, CLIENT);

        assertFalse(verdict.granted());
        assertEquals("not yet provisioned", verdict.reason());
        assertEquals("PENDING", store.audit.get(0).appspaceStatus());
    }

    @Test
    void grantsBeforeExpiry() {
        store.access = Optional.of(new AppspaceAccess(true, "ACTIVE", NOW.plusSeconds(60), 14));

        assertEquals("granted", gate(NOW).decide(USER, APPSPACE, "GET", PATH, CLIENT).reason());
    }

    @Test
    void grantsWithinGracePeriodAndAuditsIt() {
        store.access = Optional.of(new AppspaceAccess(true, "ACTIVE", NOW.minus(Duration.ofDays(3)), 14));

        var verdict = gate(NOW).decide(USER, APPSPACE, "GET", PATH, CLIENT);

        assertTrue(verdict.granted());
        assertEquals("granted in grace period", verdict.reason());
        assertEquals("granted in grace period", store.audit.get(0).reason());
    }

    @Test
    void refusesAfterGracePeriodAsExpired() {
        store.access = Optional.of(new AppspaceAccess(true, "ACTIVE", NOW.minus(Duration.ofDays(15)), 14));

        var verdict = gate(NOW).decide(USER, APPSPACE, "GET", PATH, CLIENT);

        assertFalse(verdict.granted());
        assertEquals("expired", verdict.reason());
        assertEquals(Outcome.REFUSED, store.audit.get(0).outcome());
    }

    @Test
    void zeroGraceDaysExpiresAtValidUntil() {
        store.access = Optional.of(new AppspaceAccess(true, "ACTIVE", NOW.minusSeconds(1), 0));

        assertEquals("expired", gate(NOW).decide(USER, APPSPACE, "GET", PATH, CLIENT).reason());
    }

    @Test
    void refusesWritesWithinGracePeriodAndKeepsReads() {
        store.access = Optional.of(new AppspaceAccess(true, "ACTIVE", NOW.minus(Duration.ofDays(3)), 14));

        for (var method : List.of("POST", "PUT", "PATCH", "DELETE")) {
            var verdict = gate(NOW).decide(USER, APPSPACE, method, "/restful/objects/x", CLIENT);
            assertFalse(verdict.granted(), method);
            assertEquals("write refused in grace period", verdict.reason(), method);
        }
        for (var method : List.of("GET", "HEAD", "OPTIONS")) {
            assertTrue(gate(NOW).decide(USER, APPSPACE, method, PATH, CLIENT).granted(), method);
        }
    }

    @Test
    void writesAreUnaffectedBeforeExpiry() {
        store.access = Optional.of(new AppspaceAccess(true, "ACTIVE", NOW.plusSeconds(60), 14));

        assertEquals("granted", gate(NOW).decide(USER, APPSPACE, "POST", PATH, CLIENT).reason());
    }

    @Test
    void refusesGraphQlPostWithinGracePeriod() {
        store.access = Optional.of(new AppspaceAccess(true, "ACTIVE", NOW.minus(Duration.ofDays(3)), 14));

        assertFalse(gate(NOW).decide(USER, APPSPACE, "POST", "/graphql", CLIENT).granted());
        assertTrue(gate(NOW).decide(USER, APPSPACE, "GET", "/graphql", CLIENT).granted());
    }

    @Test
    void isWriteClassifiesMethodsAndGraphQl() {
        assertFalse(AppspaceAccessGate.isWrite("get", "/restful/x"));
        assertTrue(AppspaceAccessGate.isWrite("POST", "/restful/x"));
        assertTrue(AppspaceAccessGate.isWrite("POST", "/graphql/"));
        assertFalse(AppspaceAccessGate.isWrite("GET", "/graphql"));
    }

    private static final Instant NOW = Instant.parse("2026-12-12T10:00:00Z");

    private AppspaceAccessGate gate(final Instant now) {
        return new AppspaceAccessGate(store, Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    void auditsEveryOutcome() {
        gate.decide(USER, APPSPACE, "GET", PATH, CLIENT);
        store.unlocked = false;
        gate.decide(USER, APPSPACE, "GET", PATH, CLIENT);
        gate.refuseUnidentified("bearer token missing or invalid", PATH, CLIENT);

        assertEquals(List.of(Outcome.GRANTED, Outcome.REFUSED, Outcome.REFUSED),
                store.audit.stream().map(AuditEntry::outcome).toList());
    }

    @Test
    void unidentifiedRequestIsAuditedWithoutUser() {
        var verdict = gate.refuseUnidentified("bearer token missing or invalid", PATH, CLIENT);

        assertFalse(verdict.granted());
        var entry = store.audit.get(0);
        assertEquals(null, entry.username());
        assertEquals(null, entry.appspaceId());
        assertEquals("bearer token missing or invalid", entry.reason());
    }

    @Test
    void auditFailurePropagatesSoTheRequestIsRefused() {
        store.failOnRecord = new DataAccessResourceFailureException("audit table unavailable");

        assertThrows(DataAccessResourceFailureException.class,
                () -> gate.decide(USER, APPSPACE, "GET", PATH, CLIENT));
    }
}
