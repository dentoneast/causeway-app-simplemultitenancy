package domainapp.webapp.custom.auth;

import java.util.List;

import org.apache.causeway.core.security.authorization.Authorizor;
import org.apache.causeway.core.security.authorization.manager.AuthorizorChooser;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Makes {@link AppspaceAuthorizor} the authorizor that Causeway uses (plan 4B, step 5).
 * <p>
 * Causeway's {@code AuthorizationManager} calls one authorizor. Without a chooser it takes the first in the list,
 * which is not a defined choice. This chooser selects {@link AppspaceAuthorizor} explicitly. That class delegates to
 * Secman, so Secman's rules still apply.
 * <p>
 * Causeway's own bypasses are not changed. The {@code causeway.sudo} role and perspective members skip every
 * authorizor, including this one.
 */
@Configuration
class AppspaceAuthorizorConfig {

    @Bean
    AuthorizorChooser appspaceAuthorizorChooser() {
        return (final List<Authorizor> authorizors) -> authorizors.stream()
                .filter(AppspaceAuthorizor.class::isInstance)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "AppspaceAuthorizor is not registered, so Causeway would not check appspace membership"));
    }
}
