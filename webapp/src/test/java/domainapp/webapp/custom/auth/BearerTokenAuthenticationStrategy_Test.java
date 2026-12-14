package domainapp.webapp.custom.auth;

import indeftly.appspace.filter.BearerTokenFilter;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class BearerTokenAuthenticationStrategy_Test {

    private final BearerTokenAuthenticationStrategy strategy = new BearerTokenAuthenticationStrategy();

    @Test
    void requestWithoutVerifiedUserIsNotAuthenticated() {
        // No filter attribute: the strategy must return null without touching the authentication manager.
        var request = new MockHttpServletRequest("GET", "/restful/objects/x");

        assertNull(strategy.lookupValid(request, new MockHttpServletResponse()));
    }

    @Test
    void requestWithAttributeOfWrongTypeIsNotAuthenticated() {
        var request = new MockHttpServletRequest("GET", "/restful/objects/x");
        request.setAttribute(BearerTokenFilter.VERIFIED_USER_ATTR, 42);

        assertNull(strategy.lookupValid(request, new MockHttpServletResponse()));
    }
}
