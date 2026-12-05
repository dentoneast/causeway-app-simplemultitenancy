package domainapp.webapp.custom.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.apache.causeway.applib.services.iactnlayer.InteractionContext;
import org.apache.causeway.viewer.restfulobjects.viewer.webmodule.auth.AuthenticationStrategyAbstract;
import org.apache.causeway.viewer.restfulobjects.viewer.webmodule.auth.AuthenticationStrategyBasicAuth;

/**
 * PILOT STUB. Bridges the verified identity from {@link BearerTokenFilter} into Causeway's authentication manager.
 * Basic auth is delegated unchanged so both paths can be compared.
 */
public class BearerTokenAuthenticationStrategy extends AuthenticationStrategyAbstract {

    private final AuthenticationStrategyBasicAuth basicAuth = new AuthenticationStrategyBasicAuth();

    @Override
    public InteractionContext lookupValid(
            final HttpServletRequest httpServletRequest,
            final HttpServletResponse httpServletResponse) {

        var verifiedUser = httpServletRequest.getAttribute(BearerTokenFilter.VERIFIED_USER_ATTR);
        if (verifiedUser instanceof String name) {
            return getAuthenticationManager(httpServletRequest)
                    .authenticate(new BearerAuthenticationRequest(name));
        }
        return basicAuth.lookupValid(httpServletRequest, httpServletResponse);
    }

    @Override
    public void bind(
            final HttpServletRequest httpServletRequest,
            final HttpServletResponse httpServletResponse,
            final InteractionContext auth) {
        // stateless, as with basic auth
    }
}
