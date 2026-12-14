package domainapp.webapp.custom.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class AppCookieAttributesFilter_Test {

    /** Runs the filter over a chain that adds a cookie the way Wicket does (HttpOnly, SameSite=Lax). */
    private static Cookie wicketStyleCookie(final boolean secure) throws Exception {
        var filter = new AppCookieAttributesFilter(secure);
        var response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> {
            var cookie = new Cookie("causewayWicketRememberMe", "value");
            cookie.setHttpOnly(true);
            cookie.setAttribute(AppCookieAttributesFilter.SAME_SITE_ATTRIBUTE, "Lax");
            ((HttpServletResponse) res).addCookie(cookie);
        };
        filter.doFilter(new MockHttpServletRequest("GET", "/wicket/"), response, chain);
        assertEquals(1, response.getCookies().length);
        return response.getCookie("causewayWicketRememberMe");
    }

    @Test
    void cookieIsStrictAndHttpOnlyEvenWhenSetLax() throws Exception {
        var cookie = wicketStyleCookie(false);
        assertEquals("Strict", cookie.getAttribute("SameSite"));
        assertTrue(cookie.isHttpOnly());
    }

    @Test
    void secureIsOffByDefaultForLocalHttp() throws Exception {
        assertFalse(wicketStyleCookie(false).getSecure());
    }

    @Test
    void secureIsOnWhenConfiguredForHttps() throws Exception {
        assertTrue(wicketStyleCookie(true).getSecure());
    }
}
