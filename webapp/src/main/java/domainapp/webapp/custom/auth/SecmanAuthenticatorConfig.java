package domainapp.webapp.custom.auth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.crypto.password.PasswordEncoder;

import org.apache.causeway.extensions.secman.applib.user.dom.ApplicationUserRepository;
import org.apache.causeway.extensions.secman.integration.authenticator.AuthenticatorSecman;
import org.apache.causeway.core.security.authentication.Authenticator;

/**
 * PILOT STUB. Registers the Secman password authenticator explicitly. Secman's auto-configuration is
 * {@code @ConditionalOnMissingBean(Authenticator.class)}, so any custom Authenticator bean disables it.
 */
@Configuration
class SecmanAuthenticatorConfig {

    @Bean
    Authenticator secmanAuthenticator(
            final ApplicationUserRepository applicationUserRepository,
            final @Qualifier("Secman") PasswordEncoder passwordEncoder) {
        return new AuthenticatorSecman(applicationUserRepository, passwordEncoder);
    }
}
