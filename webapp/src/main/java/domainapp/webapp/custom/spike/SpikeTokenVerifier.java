package domainapp.webapp.custom.spike;

import java.util.Map;

/**
 * SPIKE ONLY. Static token table standing in for signature, issuer, audience and expiry checks.
 */
final class SpikeTokenVerifier {

    private static final Map<String, String> USER_BY_TOKEN = Map.of(
            "spike-token-secman-admin", "secman-admin");

    private SpikeTokenVerifier() {}

    static String verify(final String token) {
        return USER_BY_TOKEN.get(token);
    }
}
