package domainapp.webapp.custom.spike;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.apache.causeway.applib.services.iactnlayer.InteractionContext;
import org.apache.causeway.viewer.restfulobjects.viewer.webmodule.auth.AuthenticationStrategyAbstract;
import org.apache.causeway.viewer.restfulobjects.viewer.webmodule.auth.AuthenticationStrategyBasicAuth;

/**
 * SPIKE ONLY. Bridges the verified identity from {@link SpikeBearerFilter} into Causeway's authentication manager.
 * Basic auth is delegated unchanged so both paths can be compared.
 */
public class SpikeBearerAuthenticationStrategy extends AuthenticationStrategyAbstract {

    private final AuthenticationStrategyBasicAuth basicAuth = new AuthenticationStrategyBasicAuth();

    @Override
    public InteractionContext lookupValid(
            final HttpServletRequest httpServletRequest,
            final HttpServletResponse httpServletResponse) {

        var verifiedUser = httpServletRequest.getAttribute(SpikeBearerFilter.VERIFIED_USER_ATTR);
        if (verifiedUser instanceof String name) {
            return getAuthenticationManager(httpServletRequest)
                    .authenticate(new SpikeAuthenticationRequest(name));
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
