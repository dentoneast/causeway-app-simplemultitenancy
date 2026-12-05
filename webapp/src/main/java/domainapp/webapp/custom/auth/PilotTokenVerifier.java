package domainapp.webapp.custom.auth;

import java.util.Map;

/**
 * PILOT STUB. Static token table standing in for signature, issuer, audience and expiry checks.
 */
final class PilotTokenVerifier {

    private static final Map<String, String> USER_BY_TOKEN = Map.of(
            "spike-token-secman-admin", "secman-admin");

    private PilotTokenVerifier() {}

    static String verify(final String token) {
        return USER_BY_TOKEN.get(token);
    }
}
