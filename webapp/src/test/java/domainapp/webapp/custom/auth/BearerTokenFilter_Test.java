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

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;

import domainapp.webapp.custom.appspace.AppspaceRequestContext;
import domainapp.webapp.custom.auth.AppspaceAccessStore.AppspaceAccess;
import domainapp.webapp.custom.auth.AppspaceAccessStore.AuditEntry;
import domainapp.webapp.custom.auth.AppspaceAccessStore.Outcome;

class BearerTokenFilter_Test {

    private static final String TOKEN = "good-token";
    private static final String USER = "alice";
    private static final UUID APPSPACE = UUID.fromString("76ca6779-40f8-4a9c-8847-ea58a5ad8c70");
    private static final String CLIENT = "203.0.113.7";

    /** Accepts exactly one token, and records the chain calls and the audit rows. */
    private static final class Fixture {
        final List<AuditEntry> audit = new ArrayList<>();
        AppspaceAccess access = new AppspaceAccess(true, "ACTIVE");
        RuntimeException failOnRecord;
        int chainCalls;

        final BearerTokenVerifier verifier = new BearerTokenVerifier("https://idp.test/", "causeway",
                (JWKSource<SecurityContext>) null) {
            @Override
            public Optional<VerifiedToken> verify(final String token) {
                return TOKEN.equals(token) ? Optional.of(new VerifiedToken(USER, APPSPACE)) : Optional.empty();
            }
        };

        final AppspaceAccessStore store = new AppspaceAccessStore() {
            @Override
            public boolean isUnlockedUser(final String username) {
                return true;
            }

            @Override
            public Optional<AppspaceAccess> lookup(final String username, final UUID appspaceId) {
                return Optional.of(access);
            }

            @Override
            public void record(final AuditEntry entry) {
                if (failOnRecord != null) {
                    throw failOnRecord;
                }
                audit.add(entry);
            }
        };

        final BearerTokenFilter filter = new BearerTokenFilter(verifier, new AppspaceAccessGate(store));

        MockHttpServletResponse run(final MockHttpServletRequest request) throws Exception {
            var response = new MockHttpServletResponse();
            filter.doFilter(request, response, (req, res) -> chainCalls++);
            return response;
        }
    }

    private static MockHttpServletRequest request(final String path, final String authorization) {
        var request = new MockHttpServletRequest("GET", path);
        request.setRemoteAddr(CLIENT);
        if (authorization != null) {
            request.addHeader("Authorization", authorization);
        }
        return request;
    }

    @Test
    void publicPathsPassThroughWithoutAudit() throws Exception {
        for (var path : List.of("/", "/index.html", "/css/page.css", "/images/logo.png", "/graphiql",
                "/actuator/health", "/actuator/health/liveness")) {
            var fixture = new Fixture();
            fixture.run(request(path, null));
            assertEquals(1, fixture.chainCalls, path);
            assertTrue(fixture.audit.isEmpty(), path);
        }
    }

    @Test
    void unmappedPathIsDeniedAndAudited() throws Exception {
        for (var path : List.of("/home", "/swagger-ui/index.thtml", "/error", "/restfulx/anything")) {
            var fixture = new Fixture();

            var response = fixture.run(request(path, null));

            assertEquals(404, response.getStatus(), path);
            assertEquals(0, fixture.chainCalls, path);
            assertEquals(Outcome.REFUSED, fixture.audit.get(0).outcome(), path);
            assertEquals("path not mapped to a client API", fixture.audit.get(0).reason(), path);
        }
    }

    @Test
    void unmappedPathWithUnavailableAuditIsRefusedWith503() throws Exception {
        var fixture = new Fixture();
        fixture.failOnRecord = new DataAccessResourceFailureException("audit table unavailable");

        var response = fixture.run(request("/home", null));

        assertEquals(503, response.getStatus());
        assertEquals(0, fixture.chainCalls);
    }

    @Test
    void requiresBearerForEveryClientPath() {
        for (var path : List.of("/restful", "/restful/", "/restful/objects/x", "/graphql", "/graphql/x",
                "/custom/simpleObjects", "/api/v1/anything")) {
            assertTrue(BearerTokenFilter.requiresBearer(path), path);
        }
        for (var path : List.of("/wicket/", "/restfulx", "/graphiql", "/actuator/health", "/", "/swagger-ui/index.thtml")) {
            assertFalse(BearerTokenFilter.requiresBearer(path), path);
        }
    }

    @Test
    void swaggerUiIsNotPublic() {
        assertFalse(BearerTokenFilter.isPublic("/swagger-ui/index.thtml"));
        assertFalse(BearerTokenFilter.isPublic("/restful/objects/x"));
        assertTrue(BearerTokenFilter.isPublic("/wicket/"));
    }


    @Test
    void missingTokenIsRefusedAndAudited() throws Exception {
        var fixture = new Fixture();

        var response = fixture.run(request("/restful/objects/x", null));

        assertEquals(401, response.getStatus());
        assertEquals(0, fixture.chainCalls);
        assertEquals(Outcome.REFUSED, fixture.audit.get(0).outcome());
        assertNull(fixture.audit.get(0).username());
    }

    @Test
    void invalidTokenIsRefused() throws Exception {
        var fixture = new Fixture();

        var response = fixture.run(request("/graphql", "Bearer bad-token"));

        assertEquals(401, response.getStatus());
        assertEquals(0, fixture.chainCalls);
    }

    @Test
    void nonBearerAuthorizationSchemeIsRefused() throws Exception {
        var fixture = new Fixture();

        var response = fixture.run(request("/restful/objects/x", "Basic c3ZlbjpwYXNz"));

        assertEquals(401, response.getStatus());
        assertEquals(0, fixture.chainCalls);
    }

    @Test
    void validTokenForMemberPublishesVerifiedIdentity() throws Exception {
        var fixture = new Fixture();
        var request = request("/custom/simpleObjects", "Bearer " + TOKEN);

        var response = fixture.run(request);

        assertEquals(200, response.getStatus());
        assertEquals(1, fixture.chainCalls);
        assertEquals(USER, request.getAttribute(BearerTokenFilter.VERIFIED_USER_ATTR));
        assertEquals(APPSPACE, request.getAttribute(BearerTokenFilter.VERIFIED_APPSPACE_ATTR));
        assertEquals(Outcome.GRANTED, fixture.audit.get(0).outcome());
    }

    @Test
    void verifiedTokenWithoutMembershipIsForbiddenAndDoesNotPublishIdentity() throws Exception {
        var fixture = new Fixture();
        fixture.access = new AppspaceAccess(false, "ACTIVE");
        var request = request("/restful/objects/x", "Bearer " + TOKEN);

        var response = fixture.run(request);

        assertEquals(403, response.getStatus());
        assertEquals(0, fixture.chainCalls);
        assertNull(request.getAttribute(BearerTokenFilter.VERIFIED_USER_ATTR));
        assertNull(request.getAttribute(BearerTokenFilter.VERIFIED_APPSPACE_ATTR));
        assertEquals("no membership", fixture.audit.get(0).reason());
    }

    @Test
    void auditUnavailableIsRefusedWith503() throws Exception {
        var fixture = new Fixture();
        fixture.failOnRecord = new DataAccessResourceFailureException("audit table unavailable");

        var response = fixture.run(request("/graphql", "Bearer " + TOKEN));

        assertEquals(503, response.getStatus());
        assertEquals(0, fixture.chainCalls);
    }

    @Test
    void verifiedUserReadsOnlyFromFilterAttribute() {
        var request = new MockHttpServletRequest();
        assertEquals(Optional.empty(), BearerTokenFilter.verifiedUser(request));

        request.setAttribute(BearerTokenFilter.VERIFIED_USER_ATTR, USER);
        assertEquals(Optional.of(USER), BearerTokenFilter.verifiedUser(request));
    }

    @Test
    void verifiedAppspaceIsBoundForTheChainAndClearedAfterIt() throws Exception {
        var fixture = new Fixture();
        var seen = new ArrayList<Optional<UUID>>();

        fixture.filter.doFilter(request("/custom/simpleObjects", "Bearer " + TOKEN), new MockHttpServletResponse(),
                (req, res) -> seen.add(AppspaceRequestContext.verifiedAppspace()));

        assertEquals(List.of(Optional.of(APPSPACE)), seen);
        assertTrue(AppspaceRequestContext.verifiedAppspace().isEmpty());
    }

    @Test
    void appspaceBindingIsClearedWhenTheChainFails() {
        var fixture = new Fixture();

        assertThrows(IllegalStateException.class, () -> fixture.filter.doFilter(
                request("/graphql", "Bearer " + TOKEN), new MockHttpServletResponse(),
                (req, res) -> {
                    throw new IllegalStateException("chain failed");
                }));

        assertTrue(AppspaceRequestContext.verifiedAppspace().isEmpty());
    }

    @Test
    void bindingLeftOnTheThreadDoesNotReachAnotherRequest() throws Exception {
        var fixture = new Fixture();
        var seen = new ArrayList<Optional<UUID>>();
        AppspaceRequestContext.bind(APPSPACE);
        try {
            fixture.filter.doFilter(request("/", null), new MockHttpServletResponse(),
                    (req, res) -> seen.add(AppspaceRequestContext.verifiedAppspace()));
        } finally {
            AppspaceRequestContext.clear();
        }

        assertEquals(List.of(Optional.<UUID>empty()), seen);
    }

    /** Plan 4B, step 8: a session cookie alone never authenticates a client path. */
    @Test
    void cookieAloneIsRefusedWithoutIdentity() throws Exception {
        var fixture = new Fixture();
        var request = request("/custom/simpleObjects", null);
        request.setCookies(new Cookie("JSESSIONID", "session-of-sven"));

        var response = fixture.run(request);

        assertEquals(401, response.getStatus());
        assertEquals(0, fixture.chainCalls);
        assertNull(request.getAttribute(BearerTokenFilter.VERIFIED_USER_ATTR));
        assertEquals(Outcome.REFUSED, fixture.audit.get(0).outcome());
    }

    /** Plan 4B, step 8: Basic auth is refused even when a session cookie is also sent. */
    @Test
    void basicAuthWithSessionCookieIsRefused() throws Exception {
        var fixture = new Fixture();
        var request = request("/restful/user", "Basic c3ZlbjpwYXNz");
        request.setCookies(new Cookie("JSESSIONID", "session-of-sven"));

        var response = fixture.run(request);

        assertEquals(401, response.getStatus());
        assertEquals(0, fixture.chainCalls);
        assertNull(request.getAttribute(BearerTokenFilter.VERIFIED_USER_ATTR));
        assertEquals(Outcome.REFUSED, fixture.audit.get(0).outcome());
    }

    /** Plan 4B, step 8: the bridge yields no identity for a request the filter refused. */
    @Test
    void bridgeYieldsNoIdentityForARequestTheFilterRefused() throws Exception {
        var fixture = new Fixture();
        var strategy = new BearerTokenAuthenticationStrategy();
        var refusedBasic = request("/restful/user", "Basic c3ZlbjpwYXNz");
        var refusedNoMembership = request("/restful/user", "Bearer " + TOKEN);
        fixture.access = new AppspaceAccess(false, "ACTIVE");

        assertEquals(401, fixture.run(refusedBasic).getStatus());
        assertEquals(403, fixture.run(refusedNoMembership).getStatus());

        assertNull(strategy.lookupValid(refusedBasic, new MockHttpServletResponse()));
        assertNull(strategy.lookupValid(refusedNoMembership, new MockHttpServletResponse()));
    }

    /** Plan 4B, step 8: a membership removed mid-session is refused on the next request. */
    @Test
    void membershipRemovedMidSessionIsRefusedOnTheNextRequest() throws Exception {
        var fixture = new Fixture();

        assertEquals(200, fixture.run(request("/custom/simpleObjects", "Bearer " + TOKEN)).getStatus());

        fixture.access = new AppspaceAccess(false, "ACTIVE");
        var second = fixture.run(request("/custom/simpleObjects", "Bearer " + TOKEN));

        assertEquals(403, second.getStatus());
        assertEquals(1, fixture.chainCalls);
        assertEquals(List.of(Outcome.GRANTED, Outcome.REFUSED),
                fixture.audit.stream().map(AuditEntry::outcome).toList());
        assertEquals("no membership", fixture.audit.get(1).reason());
    }

    /** Plan 4B, step 8: every outcome on a client path writes exactly one audit row. */
    @Test
    void everyOutcomeOnAClientPathWritesExactlyOneAuditRow() throws Exception {
        var fixture = new Fixture();

        fixture.run(request("/home", null));
        fixture.run(request("/graphql", null));
        fixture.run(request("/graphql", "Bearer bad-token"));
        fixture.run(request("/graphql", "Bearer " + TOKEN));
        fixture.access = new AppspaceAccess(false, "ACTIVE");
        fixture.run(request("/graphql", "Bearer " + TOKEN));

        assertEquals(List.of(Outcome.REFUSED, Outcome.REFUSED, Outcome.REFUSED, Outcome.GRANTED, Outcome.REFUSED),
                fixture.audit.stream().map(AuditEntry::outcome).toList());
    }
}
