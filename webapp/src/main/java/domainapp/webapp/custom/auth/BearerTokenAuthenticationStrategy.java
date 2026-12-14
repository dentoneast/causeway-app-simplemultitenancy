package domainapp.webapp.custom.auth;

import indeftly.appspace.filter.BearerTokenFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.apache.causeway.applib.services.iactnlayer.InteractionContext;
import org.apache.causeway.viewer.restfulobjects.viewer.webmodule.auth.AuthenticationStrategyAbstract;

/**
 * Bridges the verified identity from {@link BearerTokenFilter} into Causeway's authentication manager.
 * <p>
 * Basic auth is <b>disabled</b> for Restful Objects: only a verified bearer token authenticates.
 * The Wicket Admin UI uses its own session sign-in and is not affected by this strategy.
 * <p>
 * <b>To re-enable Basic auth for Restful Objects:</b>
 * <ol>
 *   <li>Add the import {@code org.apache.causeway.viewer.restfulobjects.viewer.webmodule.auth.AuthenticationStrategyBasicAuth}.</li>
 *   <li>Add the field {@code private final AuthenticationStrategyBasicAuth basicAuth = new AuthenticationStrategyBasicAuth();}.</li>
 *   <li>In {@link #lookupValid}, replace {@code return null;} with
 *       {@code return basicAuth.lookupValid(httpServletRequest, httpServletResponse);}.</li>
 * </ol>
 * The strategy is selected by {@code causeway.viewer.restfulobjects.authentication.strategy-class-name}
 * in {@code application.properties}; no other configuration change is needed.
 */
public class BearerTokenAuthenticationStrategy extends AuthenticationStrategyAbstract {

    @Override
    public InteractionContext lookupValid(
            final HttpServletRequest httpServletRequest,
            final HttpServletResponse httpServletResponse) {

        var verifiedUser = httpServletRequest.getAttribute(BearerTokenFilter.VERIFIED_USER_ATTR);
        if (verifiedUser instanceof String name) {
            return getAuthenticationManager(httpServletRequest)
                    .authenticate(new BearerAuthenticationRequest(name));
        }
        return null;
    }

    @Override
    public void bind(
            final HttpServletRequest httpServletRequest,
            final HttpServletResponse httpServletResponse,
            final InteractionContext auth) {
        // stateless, as with basic auth
    }
}
