package domainapp.webapp.custom.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;

import indeftly.appspace.access.AppspaceAccessGate;
import indeftly.appspace.access.AppspaceAccessStore;
import indeftly.appspace.access.AppspaceAccessStore.AppspaceAccess;
import indeftly.appspace.access.AppspaceAccessStore.AuditEntry;
import indeftly.appspace.filter.BearerTokenFilter;
import indeftly.appspace.auth.BearerTokenVerifier;
import indeftly.appspace.causeway.auth.CausewayBearerTokenAuthenticationStrategy;

/**
 * Plan step 8 bridge check. It needs Causeway, so it stays in the webapp. The filter tests are in
 * indeftly-appspace-core.
 */
class BearerTokenFilter_Test {

    private static final String TOKEN = "good-token";
    private static final String USER = "alice";
    private static final UUID APPSPACE = UUID.fromString("76ca6779-40f8-4a9c-8847-ea58a5ad8c70");
    private static final String CLIENT = "203.0.113.7";

    /** Accepts exactly one token, and records the audit rows. */
    private static final class Fixture {
        final List<AuditEntry> audit = new ArrayList<>();
        AppspaceAccess access = new AppspaceAccess(true, "ACTIVE");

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
                audit.add(entry);
            }
        };

        final BearerTokenFilter filter = new BearerTokenFilter(verifier, new AppspaceAccessGate(store));

        MockHttpServletResponse run(final MockHttpServletRequest request) throws Exception {
            var response = new MockHttpServletResponse();
            filter.doFilter(request, response, (req, res) -> { });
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

    /** Plan 4B, step 8: the bridge yields no identity for a request the filter refused. */
    @Test
    void bridgeYieldsNoIdentityForARequestTheFilterRefused() throws Exception {
        var fixture = new Fixture();
        var strategy = new CausewayBearerTokenAuthenticationStrategy();
        var refusedBasic = request("/restful/user", "Basic c3ZlbjpwYXNz");
        var refusedNoMembership = request("/restful/user", "Bearer " + TOKEN);
        fixture.access = new AppspaceAccess(false, "ACTIVE");

        assertEquals(401, fixture.run(refusedBasic).getStatus());
        assertEquals(403, fixture.run(refusedNoMembership).getStatus());

        assertNull(strategy.lookupValid(refusedBasic, new MockHttpServletResponse()));
        assertNull(strategy.lookupValid(refusedNoMembership, new MockHttpServletResponse()));
    }
}
