package domainapp.webapp.custom.spike;

import java.util.stream.Stream;

import org.apache.causeway.core.security.authentication.AuthenticationRequest;

/**
 * SPIKE ONLY. Pre-verified identity; carries no password.
 */
record SpikeAuthenticationRequest(String name) implements AuthenticationRequest {

    @Override
    public String getName() {
        return name;
    }

    @Override
    public Stream<String> streamRoles() {
        return Stream.empty();
    }
}
