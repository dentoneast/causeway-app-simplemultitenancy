package domainapp.webapp.custom.auth;

import java.util.stream.Stream;

import org.springframework.stereotype.Component;

import org.apache.causeway.applib.services.iactnlayer.InteractionContext;
import org.apache.causeway.applib.services.user.UserMemento;
import org.apache.causeway.core.security.authentication.AuthenticationRequest;
import org.apache.causeway.core.security.authentication.Authenticator;
import org.apache.causeway.extensions.secman.applib.user.dom.ApplicationUserRepository;
import org.apache.causeway.extensions.secman.applib.user.dom.ApplicationUserStatus;

/**
 * Accepts only {@link BearerAuthenticationRequest}, which is produced solely by the strategy from a verified token.
 * <p>
 * Identity mapping (plan 4B, step 2): the verified subject is matched exactly (case-sensitive) against the unique
 * {@code username} column of {@code causewayextsecman.applicationuser}. That gives at most one Secman user. The
 * interaction is opened for the stored user's username. Users are global; appspace membership scopes them, not this
 * class. The stable column is {@code username} for the pilot (local Secman users). An {@code external_subject} column
 * is added only when an external IdP is adopted.
 * <p>
 * The verified subject must name an existing, unlocked Secman user. Otherwise the request is refused, so a token
 * for an unknown subject never opens an interaction. There is no password check: the signature was verified upstream.
 */
@Component
class BearerAuthenticator implements Authenticator {

    private final ApplicationUserRepository applicationUserRepository;

    BearerAuthenticator(final ApplicationUserRepository applicationUserRepository) {
        this.applicationUserRepository = applicationUserRepository;
    }

    @Override
    public boolean canAuthenticate(final Class<? extends AuthenticationRequest> authenticationRequestClass) {
        return BearerAuthenticationRequest.class.isAssignableFrom(authenticationRequestClass);
    }

    @Override
    public InteractionContext authenticate(final AuthenticationRequest request, final String code) {
        var name = request.getName();
        if (name == null) {
            return null;
        }
        return applicationUserRepository.findByUsername(name)
                .filter(appUser -> ApplicationUserStatus.isUnlocked(appUser.getStatus()))
                .map(appUser -> InteractionContext.ofUserWithSystemDefaults(
                        UserMemento.ofNameAndRoleNames(appUser.getUsername(), Stream.empty()).withAuthenticationCode(code)))
                .orElse(null);
    }

    @Override
    public void logout() {
        // nothing to do; the AuthenticationManager invalidates the validation code
    }
}