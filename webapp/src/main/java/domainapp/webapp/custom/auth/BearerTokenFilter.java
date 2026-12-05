package domainapp.webapp.custom.auth;

import java.io.IOException;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * PILOT STUB. Verifies a bearer token ahead of Causeway and publishes the verified user name as a request attribute.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class BearerTokenFilter implements Filter {

    public static final String VERIFIED_USER_ATTR = "auth.verifiedUser";

    @Override
    public void doFilter(final ServletRequest request, final ServletResponse response, final FilterChain chain)
            throws IOException, ServletException {
        var httpRequest = (HttpServletRequest) request;
        var httpResponse = (HttpServletResponse) response;

        var authorization = httpRequest.getHeader("Authorization");
        if (httpRequest.getRequestURI().contains("/restful/")
                && authorization != null && authorization.startsWith("Bearer ")) {
            var user = PilotTokenVerifier.verify(authorization.substring("Bearer ".length()).trim());
            if (user == null) {
                httpResponse.sendError(401, "invalid bearer token");
                return;
            }
            httpRequest.setAttribute(VERIFIED_USER_ATTR, user);
        }
        chain.doFilter(request, response);
    }
}
