package domainapp.webapp.custom.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Date;
import java.util.UUID;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

class BearerTokenVerifier_Test {

    private static final String ISSUER = "https://idp.example.test/";
    private static final String AUDIENCE = "causeway-webapp";
    private static final String USER = "alice";
    private static final String APPSPACE = "76ca6779-40f8-4a9c-8847-ea58a5ad8c70";

    private static RSAKey trustedKey;
    private static RSAKey otherKey;
    private static BearerTokenVerifier verifier;

    @BeforeAll
    static void setUp() throws Exception {
        trustedKey = new RSAKeyGenerator(2048).keyID("trusted").generate();
        otherKey = new RSAKeyGenerator(2048).keyID("other").generate();
        var keySource = new ImmutableJWKSet<SecurityContext>(new JWKSet(trustedKey.toPublicJWK()));
        verifier = new BearerTokenVerifier(ISSUER, AUDIENCE, keySource);
    }

    private static JWTClaimsSet.Builder validClaims() {
        return new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject(USER)
                .expirationTime(new Date(System.currentTimeMillis() + 300_000))
                .claim(BearerTokenVerifier.APPSPACE_CLAIM, APPSPACE);
    }

    private static String rs256(JWTClaimsSet claims, RSAKey key) throws Exception {
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        JWSSigner signer = new RSASSASigner(key);
        jwt.sign(signer);
        return jwt.serialize();
    }

    @Test
    void acceptsValidTokenAndReturnsUserAndAppspace() throws Exception {
        var verified = verifier.verify(rs256(validClaims().build(), trustedKey));
        assertTrue(verified.isPresent());
        assertEquals(USER, verified.get().user());
        assertEquals(UUID.fromString(APPSPACE), verified.get().appspaceId());
    }

    @Test
    void refusesWrongIssuer() throws Exception {
        var claims = validClaims().issuer("https://evil.example.test/").build();
        assertFalse(verifier.verify(rs256(claims, trustedKey)).isPresent());
    }

    @Test
    void refusesWrongAudience() throws Exception {
        var claims = validClaims().audience("some-other-app").build();
        assertFalse(verifier.verify(rs256(claims, trustedKey)).isPresent());
    }

    @Test
    void refusesExpiredToken() throws Exception {
        var claims = validClaims().expirationTime(new Date(System.currentTimeMillis() - 3_600_000)).build();
        assertFalse(verifier.verify(rs256(claims, trustedKey)).isPresent());
    }

    @Test
    void refusesTokenWithoutExpiry() throws Exception {
        var claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER).audience(AUDIENCE).subject(USER)
                .claim(BearerTokenVerifier.APPSPACE_CLAIM, APPSPACE)
                .build();
        assertFalse(verifier.verify(rs256(claims, trustedKey)).isPresent());
    }

    @Test
    void refusesMissingSubject() throws Exception {
        var claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER).audience(AUDIENCE)
                .expirationTime(new Date(System.currentTimeMillis() + 300_000))
                .claim(BearerTokenVerifier.APPSPACE_CLAIM, APPSPACE)
                .build();
        assertFalse(verifier.verify(rs256(claims, trustedKey)).isPresent());
    }

    @Test
    void refusesMissingAppspaceClaim() throws Exception {
        var claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER).audience(AUDIENCE).subject(USER)
                .expirationTime(new Date(System.currentTimeMillis() + 300_000))
                .build();
        assertFalse(verifier.verify(rs256(claims, trustedKey)).isPresent());
    }

    @Test
    void refusesNonCanonicalAppspaceUuid() throws Exception {
        var upper = validClaims().claim(BearerTokenVerifier.APPSPACE_CLAIM, APPSPACE.toUpperCase()).build();
        assertFalse(verifier.verify(rs256(upper, trustedKey)).isPresent());

        var short1 = validClaims().claim(BearerTokenVerifier.APPSPACE_CLAIM, "1-1-1-1-1").build();
        assertFalse(verifier.verify(rs256(short1, trustedKey)).isPresent());
    }

    @Test
    void refusesTokenSignedByUntrustedKey() throws Exception {
        assertFalse(verifier.verify(rs256(validClaims().build(), otherKey)).isPresent());
    }

    @Test
    void refusesHmacTokenSignedWithPublicKeyMaterial() throws Exception {
        // Algorithm confusion: an HS256 token must not be accepted just because the verifier holds a key.
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), validClaims().build());
        JWSSigner hmac = new MACSigner("0123456789abcdef0123456789abcdef0123456789abcdef");
        jwt.sign(hmac);
        assertFalse(verifier.verify(jwt.serialize()).isPresent());
    }

    @Test
    void refusesMalformedToken() {
        assertFalse(verifier.verify("not-a-jwt").isPresent());
        assertFalse(verifier.verify("").isPresent());
    }

    @Test
    void refusesEveryTokenWhenNotConfigured() throws Exception {
        var unconfigured = new BearerTokenVerifier(ISSUER, AUDIENCE, (JWKSource<SecurityContext>) null);
        assertFalse(unconfigured.verify(rs256(validClaims().build(), trustedKey)).isPresent());
    }
}
