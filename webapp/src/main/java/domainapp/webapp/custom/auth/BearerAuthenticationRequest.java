package domainapp.webapp.custom.auth;

import java.util.stream.Stream;

import org.apache.causeway.core.security.authentication.AuthenticationRequest;

/**
 * PILOT STUB. Pre-verified identity; carries no password.
 */
record BearerAuthenticationRequest(String name) implements AuthenticationRequest {

    @Override
    public String getName() {
        return name;
    }

    @Override
    public Stream<String> streamRoles() {
        return Stream.empty();
    }
}
