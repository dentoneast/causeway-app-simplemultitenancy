package domainapp.webapp.custom.auth;

import java.net.MalformedURLException;
import java.net.URI;
import java.text.ParseException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.RemoteJWKSet;
import com.nimbusds.jose.proc.BadJOSEException;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.DefaultResourceRetriever;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.proc.DefaultJWTClaimsVerifier;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;

/**
 * Verifies the bearer tokens that the REST API accepts.
 * <p>
 * A token is accepted only when all of these hold:
 * <ul>
 *   <li>the signature is RS256 and verifies against a key in the JWKS at {@code causeway.auth.bearer.jwk-set-uri};</li>
 *   <li>{@code iss} equals {@code causeway.auth.bearer.issuer} and {@code aud} contains {@code causeway.auth.bearer.audience};</li>
 *   <li>{@code exp} is in the future (with the default clock skew), and {@code sub} is present;</li>
 *   <li>{@code appspace_id} is a canonical UUID.</li>
 * </ul>
 * Only RS256 is accepted, so {@code alg=none} and HMAC keys are refused.
 * <p>
 * If the JWKS URI, issuer or audience is not configured, every token is refused (fail closed).
 * The identity source (which IdP issues the tokens) is not decided yet; the URI and issuer are the only
 * settings that change when it is.
 */
@Component
public class BearerTokenVerifier {

    /** Claim carrying the appspace the token is scoped to. */
    public static final String APPSPACE_CLAIM = "appspace_id";

    private static final Logger log = LoggerFactory.getLogger(BearerTokenVerifier.class);

    public record VerifiedToken(String user, UUID appspaceId) {}

    private final String issuer;
    private final String audience;
    private final DefaultJWTProcessor<SecurityContext> processor;

    @Autowired
    public BearerTokenVerifier(
            @Value("${causeway.auth.bearer.jwk-set-uri:}") final String jwkSetUri,
            @Value("${causeway.auth.bearer.issuer:}") final String issuer,
            @Value("${causeway.auth.bearer.audience:}") final String audience) {
        this(issuer, audience, isConfigured(jwkSetUri, issuer, audience) ? remoteKeySource(jwkSetUri) : null);
    }

    /**
     * @param keySource the source of verification keys, or {@code null} when not configured (every token refused)
     */
    BearerTokenVerifier(final String issuer, final String audience, final JWKSource<SecurityContext> keySource) {
        this.issuer = issuer;
        this.audience = audience;
        if (keySource == null) {
            this.processor = null;
            log.warn("Bearer token authentication is not configured: causeway.auth.bearer.jwk-set-uri, "
                    + "issuer and audience must all be set. Every bearer token is refused.");
        } else {
            this.processor = newProcessor(keySource);
        }
    }

    /**
     * @return the verified user and appspace, or empty when the token is refused for any reason
     */
    public Optional<VerifiedToken> verify(final String token) {
        if (processor == null) {
            return Optional.empty();
        }
        try {
            var claims = processor.process(token, null);
            if (!issuer.equals(claims.getIssuer())) {
                return refuse("issuer");
            }
            var audiences = claims.getAudience();
            if (audiences == null || !audiences.contains(audience)) {
                return refuse("audience");
            }
            var subject = claims.getSubject();
            if (subject == null || subject.isBlank()) {
                return refuse("subject");
            }
            var appspace = parseCanonicalUuid(claims.getStringClaim(APPSPACE_CLAIM));
            if (appspace == null) {
                return refuse(APPSPACE_CLAIM);
            }
            return Optional.of(new VerifiedToken(subject, appspace));
        } catch (ParseException | BadJOSEException | JOSEException | IllegalArgumentException e) {
            log.debug("bearer token refused: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private static Optional<VerifiedToken> refuse(final String reason) {
        log.debug("bearer token refused: invalid {}", reason);
        return Optional.empty();
    }

    private static UUID parseCanonicalUuid(final String value) {
        if (value == null) {
            return null;
        }
        // UUID.fromString also accepts forms such as "1-1-1-1-1" and upper case. Only the canonical lower-case text is kept.
        var uuid = UUID.fromString(value);
        return uuid.toString().equals(value) ? uuid : null;
    }

    private static boolean isConfigured(final String jwkSetUri, final String issuer, final String audience) {
        return !jwkSetUri.isBlank() && !issuer.isBlank() && !audience.isBlank();
    }

    private static JWKSource<SecurityContext> remoteKeySource(final String jwkSetUri) {
        final java.net.URL url;
        try {
            url = URI.create(jwkSetUri).toURL();
        } catch (MalformedURLException | IllegalArgumentException e) {
            throw new IllegalStateException("causeway.auth.bearer.jwk-set-uri is not a valid URL: " + jwkSetUri, e);
        }
        return new RemoteJWKSet<>(url, new DefaultResourceRetriever(2000, 2000));
    }

    private static DefaultJWTProcessor<SecurityContext> newProcessor(final JWKSource<SecurityContext> keySource) {
        var processor = new DefaultJWTProcessor<SecurityContext>();
        processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, keySource));
        // These claims must be present. exp is also checked for expiry (with clock skew). iss and aud are checked in verify().
        processor.setJWTClaimsSetVerifier(new DefaultJWTClaimsVerifier<>(
                new JWTClaimsSet.Builder().build(),
                Set.of("sub", "iss", "aud", "exp", APPSPACE_CLAIM)));
        return processor;
    }
}
