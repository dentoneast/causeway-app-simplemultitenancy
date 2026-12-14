package domainapp.webapp.custom.auth;

import java.io.IOException;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Sets the cookie attributes for every cookie the application adds to a response (plan 4B, step 6 follow-up).
 * <p>
 * Wicket's remember-me cookie is written by Wicket's own {@code DefaultAuthenticationStrategy}, which sets
 * {@code HttpOnly} and a default {@code SameSite} only, and offers no hook to change them. This filter wraps the
 * response and overrides the attributes at {@link HttpServletResponse#addCookie(Cookie)}, so Wicket's cookies and any
 * others get {@code SameSite=Strict}, {@code HttpOnly}, and {@code Secure} when {@code domainapp.cookies.secure} is
 * true. The session cookie is configured in {@code application.properties}, because the container writes it.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class AppCookieAttributesFilter implements Filter {

    static final String SAME_SITE_ATTRIBUTE = "SameSite";
    static final String SAME_SITE_STRICT = "Strict";

    private final boolean secure;

    public AppCookieAttributesFilter(@Value("${domainapp.cookies.secure:false}") final boolean secure) {
        this.secure = secure;
    }

    @Override
    public void doFilter(final ServletRequest request, final ServletResponse response, final FilterChain chain)
            throws IOException, ServletException {
        chain.doFilter(request, new CookieAttributesResponse((HttpServletResponse) response, secure));
    }

    /** Applies the attributes to each cookie as it is added, after the caller has set its own values. */
    static final class CookieAttributesResponse extends HttpServletResponseWrapper {

        private final boolean secure;

        CookieAttributesResponse(final HttpServletResponse response, final boolean secure) {
            super(response);
            this.secure = secure;
        }

        @Override
        public void addCookie(final Cookie cookie) {
            cookie.setHttpOnly(true);
            cookie.setSecure(secure);
            cookie.setAttribute(SAME_SITE_ATTRIBUTE, SAME_SITE_STRICT);
            super.addCookie(cookie);
        }
    }
}
