package domainapp.webapp.custom.spike;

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
 * SPIKE ONLY. Verifies a bearer token ahead of Causeway and publishes the verified user name as a request attribute.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SpikeBearerFilter implements Filter {

    public static final String VERIFIED_USER_ATTR = "spike.verifiedUser";

    @Override
    public void doFilter(final ServletRequest request, final ServletResponse response, final FilterChain chain)
            throws IOException, ServletException {
        var httpRequest = (HttpServletRequest) request;
        var httpResponse = (HttpServletResponse) response;

        var authorization = httpRequest.getHeader("Authorization");
        if (httpRequest.getRequestURI().contains("/restful/")
                && authorization != null && authorization.startsWith("Bearer ")) {
            var user = SpikeTokenVerifier.verify(authorization.substring("Bearer ".length()).trim());
            if (user == null) {
                httpResponse.sendError(401, "spike: invalid bearer token");
                return;
            }
            httpRequest.setAttribute(VERIFIED_USER_ATTR, user);
        }
        chain.doFilter(request, response);
    }
}
