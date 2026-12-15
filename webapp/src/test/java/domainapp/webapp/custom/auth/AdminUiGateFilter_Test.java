package domainapp.webapp.custom.auth;

import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import indeftly.appspace.causeway.auth.CausewayBearerTokenAuthenticationStrategy;
import indeftly.appspace.filter.BearerTokenFilter;

/**
 * Plan step 8 bridge check. It needs Causeway, so it stays in the webapp. The Admin UI gate tests are in
 * indeftly-appspace-core.
 */
class AdminUiGateFilter_Test {

    @Test
    void bridgeRefusesToAuthenticateWithoutVerifiedIdentity() {
        // The strategy returns null before it touches the authentication manager, so an unverified request
        // never opens an interaction. (A request with a verified identity is built only by BearerTokenFilter.)
        var strategy = new CausewayBearerTokenAuthenticationStrategy();
        assertNull(strategy.lookupValid(new MockHttpServletRequest(), new MockHttpServletResponse()));

        var wrongType = new MockHttpServletRequest();
        wrongType.setAttribute(BearerTokenFilter.VERIFIED_USER_ATTR, 42);
        assertNull(strategy.lookupValid(wrongType, new MockHttpServletResponse()));
    }
}
