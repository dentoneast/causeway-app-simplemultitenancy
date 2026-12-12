package domainapp.webapp.custom.auth;

import java.io.IOException;
import java.util.Optional;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import domainapp.webapp.custom.appspace.AppspaceRequestContext;

/**
 * The single entry point for client requests (plan 4B, steps 3 and 4).
 * <p>
 * For every client path ({@code /restful/**}, {@code /graphql/**}, {@code /custom/**}, {@code /api/**}) a request must
 * carry a bearer token that verifies, and its user and appspace must pass {@link AppspaceAccessGate}. Anything else is
 * refused before Causeway runs (deny by default). Only then are the verified user and appspace published as request
 * attributes, which the Restful Objects strategy, the GraphQL interceptor and the custom controllers read.
 * <p>
 * Every outcome for these paths writes an audit row. A request that cannot be audited is refused with 503.
 * Paths outside both lists (see {@link #isPublic}) are refused with 404 and audited, so an endpoint is reachable only
 * when it is listed here on purpose.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class BearerTokenFilter implements Filter {

    /** Request attribute: the verified token subject (a Causeway user name). Set only by this filter. */
    public static final String VERIFIED_USER_ATTR = "auth.verifiedUser";
    /** Request attribute: the verified appspace UUID. Set only by this filter. */
    public static final String VERIFIED_APPSPACE_ATTR = "auth.verifiedAppspace";

    private static final Logger log = LoggerFactory.getLogger(BearerTokenFilter.class);

    private final BearerTokenVerifier verifier;
    private final AppspaceAccessGate gate;

    public BearerTokenFilter(final BearerTokenVerifier verifier, final AppspaceAccessGate gate) {
        this.verifier = verifier;
        this.gate = gate;
    }

    @Override
    public void doFilter(final ServletRequest request, final ServletResponse response, final FilterChain chain)
            throws IOException, ServletException {
        var httpRequest = (HttpServletRequest) request;
        var httpResponse = (HttpServletResponse) response;

        // A thread binding from an earlier request on this thread must not reach this one.
        AppspaceRequestContext.clear();
        try {
            if (authorize(httpRequest, httpResponse)) {
                chain.doFilter(request, response);
            }
        } finally {
            // Causeway closes its own interaction layers in its filter's finally, which runs inside the chain call.
            // The appspace binding is removed here, so it cannot reach work that runs later on this thread.
            AppspaceRequestContext.clear();
        }
    }

    /**
     * Decides whether the request may continue. On a refusal the response is already written.
     *
     * @return true when the request may continue to Causeway
     */
    private boolean authorize(final HttpServletRequest httpRequest, final HttpServletResponse httpResponse)
            throws IOException {
        var path = pathWithinApplication(httpRequest);
        var client = httpRequest.getRemoteAddr();
        if (!requiresBearer(path)) {
            if (isPublic(path)) {
                return true;
            }
            // Deny by default (plan 4B, step 3): a path that is neither a client API nor a listed public path is
            // refused before Causeway runs, and the refusal is audited.
            try {
                gate.refuseUnidentified("path not mapped to a client API", path, client);
            } catch (DataAccessException e) {
                log.error("access check unavailable, refusing request: {}", e.getMessage());
                httpResponse.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE, "access check unavailable");
                return false;
            }
            httpResponse.sendError(HttpServletResponse.SC_NOT_FOUND);
            return false;
        }

        try {
            var verified = bearerToken(httpRequest).flatMap(verifier::verify);
            if (verified.isEmpty()) {
                gate.refuseUnidentified("bearer token missing or invalid", path, client);
                httpResponse.setHeader("WWW-Authenticate", "Bearer");
                httpResponse.sendError(HttpServletResponse.SC_UNAUTHORIZED, "invalid bearer token");
                return false;
            }
            var identity = verified.get();
            var verdict = gate.decide(identity.user(), identity.appspaceId(), httpRequest.getMethod(), path, client);
            if (!verdict.granted()) {
                log.info("request refused for user {} in appspace {}: {}",
                        identity.user(), identity.appspaceId(), verdict.reason());
                // The reason is audited, not returned, so a client cannot probe which appspaces exist.
                httpResponse.sendError(HttpServletResponse.SC_FORBIDDEN, "access denied");
                return false;
            }
            httpRequest.setAttribute(VERIFIED_USER_ATTR, identity.user());
            httpRequest.setAttribute(VERIFIED_APPSPACE_ATTR, identity.appspaceId());
            // The appspace provider is set together with the verified identity, from the same verified value.
            AppspaceRequestContext.bind(identity.appspaceId());
            return true;
        } catch (DataAccessException e) {
            log.error("access check unavailable, refusing request: {}", e.getMessage());
            httpResponse.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE, "access check unavailable");
            return false;
        }
    }

    /**
     * @return the verified user name of the current request, or empty when the request did not pass this filter
     */
    public static Optional<String> verifiedUser(final HttpServletRequest request) {
        return request.getAttribute(VERIFIED_USER_ATTR) instanceof String name ? Optional.of(name) : Optional.empty();
    }

    /**
     * @return true for the paths that only a verified bearer token may reach
     */
    static boolean requiresBearer(final String path) {
        return path.equals("/restful") || path.startsWith("/restful/")
                || path.equals("/graphql") || path.startsWith("/graphql/")
                || path.startsWith("/custom/")
                || path.startsWith("/api/");
    }

    /**
     * Paths that pass through without a token because they carry no client data: the landing page and its static
     * assets, the GraphiQL IDE (its queries go to {@code /graphql}, which needs a token), the health probe, and
     * {@code /wicket}, which {@link AdminUiGateFilter} hides unless the Admin UI profile is active.
     * Anything else is not public. Swagger UI is deliberately not listed, so it is refused.
     */
    static boolean isPublic(final String path) {
        return path.equals("/") || path.equals("/index.html")
                || path.startsWith("/css/") || path.startsWith("/images/")
                || path.equals("/graphiql") || path.startsWith("/graphiql/")
                || path.equals("/actuator/health") || path.startsWith("/actuator/health/")
                || path.equals("/wicket") || path.startsWith("/wicket/");
    }

    private static Optional<String> bearerToken(final HttpServletRequest request) {
        var authorization = request.getHeader("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return Optional.empty();
        }
        return Optional.of(authorization.substring("Bearer ".length()).trim());
    }

    private static String pathWithinApplication(final HttpServletRequest request) {
        var uri = request.getRequestURI();
        var context = request.getContextPath();
        return context != null && !context.isEmpty() && uri.startsWith(context)
                ? uri.substring(context.length())
                : uri;
    }
}