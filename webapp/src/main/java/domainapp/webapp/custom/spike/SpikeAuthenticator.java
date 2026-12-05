package domainapp.webapp.custom.spike;

import java.util.stream.Stream;

import org.springframework.stereotype.Component;

import org.apache.causeway.applib.services.iactnlayer.InteractionContext;
import org.apache.causeway.applib.services.user.UserMemento;
import org.apache.causeway.core.security.authentication.AuthenticationRequest;
import org.apache.causeway.core.security.authentication.Authenticator;

/**
 * SPIKE ONLY. Accepts only {@link SpikeAuthenticationRequest}, which is produced solely by the strategy.
 */
@Component
class SpikeAuthenticator implements Authenticator {

    @Override
    public boolean canAuthenticate(final Class<? extends AuthenticationRequest> authenticationRequestClass) {
        return SpikeAuthenticationRequest.class.isAssignableFrom(authenticationRequestClass);
    }

    @Override
    public InteractionContext authenticate(final AuthenticationRequest request, final String code) {
        var user = UserMemento.ofNameAndRoleNames(request.getName(), Stream.empty())
                .withAuthenticationCode(code);
        return InteractionContext.ofUserWithSystemDefaults(user);
    }

    @Override
    public void logout() {
        // nothing to do; the AuthenticationManager invalidates the validation code
    }
}
