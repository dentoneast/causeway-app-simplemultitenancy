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
 * Verifies a bearer token ahead of Causeway and publishes the verified user and appspace as request attributes.
 * A request with no bearer token passes through unauthenticated; a request with an invalid one gets 401.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class BearerTokenFilter implements Filter {

    public static final String VERIFIED_USER_ATTR = "auth.verifiedUser";
    public static final String VERIFIED_APPSPACE_ATTR = "auth.verifiedAppspace";

    private final BearerTokenVerifier verifier;

    public BearerTokenFilter(final BearerTokenVerifier verifier) {
        this.verifier = verifier;
    }

    @Override
    public void doFilter(final ServletRequest request, final ServletResponse response, final FilterChain chain)
            throws IOException, ServletException {
        var httpRequest = (HttpServletRequest) request;
        var httpResponse = (HttpServletResponse) response;

        var authorization = httpRequest.getHeader("Authorization");
        if (httpRequest.getRequestURI().contains("/restful/")
                && authorization != null && authorization.startsWith("Bearer ")) {
            var verified = verifier.verify(authorization.substring("Bearer ".length()).trim());
            if (verified.isEmpty()) {
                httpResponse.sendError(401, "invalid bearer token");
                return;
            }
            httpRequest.setAttribute(VERIFIED_USER_ATTR, verified.get().user());
            httpRequest.setAttribute(VERIFIED_APPSPACE_ATTR, verified.get().appspaceId());
        }
        chain.doFilter(request, response);
    }
}
