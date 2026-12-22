package com.uttt.utttapi.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

class NimbusGoogleIdTokenVerifierTest {

    private static final String WEB_CLIENT_ID = "web-client-123.apps.googleusercontent.com";
    private static final String IOS_CLIENT_ID = "ios-client-456.apps.googleusercontent.com";

    private static RSAKey signingKey;
    private static RSAKey wrongKey;
    private static NimbusGoogleIdTokenVerifier verifier;

    @BeforeAll
    static void initKeys() throws Exception {
        signingKey = new RSAKeyGenerator(2048).keyID("google-key-1").generate();
        wrongKey = new RSAKeyGenerator(2048).keyID("google-key-1").generate();
        ImmutableJWKSet<SecurityContext> jwkSource = new ImmutableJWKSet<>(new JWKSet(signingKey.toPublicJWK()));
        verifier = new NimbusGoogleIdTokenVerifier(Set.of(WEB_CLIENT_ID, IOS_CLIENT_ID), jwkSource);
    }

    private String signToken(JWTClaimsSet claims, RSAKey key) throws Exception {
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
                claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private JWTClaimsSet.Builder validClaimsBuilder() {
        Instant now = Instant.now();
        return new JWTClaimsSet.Builder()
                .issuer("https://accounts.google.com")
                .audience(WEB_CLIENT_ID)
                .subject("109876543210987654321")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(3600)))
                .claim("email", "alice@example.com")
                .claim("email_verified", true)
                .claim("name", "Alice Smith")
                .claim("given_name", "Alice")
                .claim("picture", "https://lh3.googleusercontent.com/a/avatar123");
    }

    @Test
    void verifiesValidWebAndMobileClientIds() throws Exception {
        String webToken = signToken(validClaimsBuilder().build(), signingKey);
        GoogleTokenClaims webClaims = verifier.verify(webToken);
        assertEquals("109876543210987654321", webClaims.subject());
        assertEquals("alice@example.com", webClaims.email());
        assertTrue(webClaims.emailVerified());
        assertEquals("Alice Smith", webClaims.name());
        assertEquals("https://lh3.googleusercontent.com/a/avatar123", webClaims.picture());

        String iosToken = signToken(validClaimsBuilder().audience(IOS_CLIENT_ID).issuer("accounts.google.com").build(), signingKey);
        GoogleTokenClaims iosClaims = verifier.verify(iosToken);
        assertEquals("109876543210987654321", iosClaims.subject());
    }

    @Test
    void stripsUnsafePictureUrls() throws Exception {
        String token = signToken(validClaimsBuilder().claim("picture", "javascript:alert(1)").build(), signingKey);
        GoogleTokenClaims claims = verifier.verify(token);
        assertNull(claims.picture());
    }

    @Test
    void rejectsWrongAudience() throws Exception {
        String token = signToken(validClaimsBuilder().audience("other-app.apps.googleusercontent.com").build(), signingKey);
        AuthException ex = assertThrows(AuthException.class, () -> verifier.verify(token));
        assertEquals("INVALID_TOKEN", ex.getCode());
    }

    @Test
    void rejectsWrongIssuer() throws Exception {
        String token = signToken(validClaimsBuilder().issuer("https://evil.example.com").build(), signingKey);
        AuthException ex = assertThrows(AuthException.class, () -> verifier.verify(token));
        assertEquals("INVALID_TOKEN", ex.getCode());
    }

    @Test
    void rejectsExpiredToken() throws Exception {
        String token = signToken(
                validClaimsBuilder().expirationTime(Date.from(Instant.now().minusSeconds(300))).build(),
                signingKey);
        AuthException ex = assertThrows(AuthException.class, () -> verifier.verify(token));
        assertEquals("INVALID_TOKEN", ex.getCode());
    }

    @Test
    void rejectsWrongSignature() throws Exception {
        String token = signToken(validClaimsBuilder().build(), wrongKey);
        AuthException ex = assertThrows(AuthException.class, () -> verifier.verify(token));
        assertEquals("INVALID_TOKEN", ex.getCode());
    }

    @Test
    void rejectsUnverifiedEmail() throws Exception {
        String token = signToken(validClaimsBuilder().claim("email_verified", false).build(), signingKey);
        AuthException ex = assertThrows(AuthException.class, () -> verifier.verify(token));
        assertEquals("EMAIL_NOT_VERIFIED", ex.getCode());
    }

    @Test
    void rejectsNonRs256Algorithm() throws Exception {
        SignedJWT hsJwt = new SignedJWT(
                new JWSHeader(JWSAlgorithm.HS256),
                validClaimsBuilder().build());
        hsJwt.sign(new MACSigner("01234567890123456789012345678901"));
        AuthException ex = assertThrows(AuthException.class, () -> verifier.verify(hsJwt.serialize()));
        assertEquals("INVALID_TOKEN", ex.getCode());
    }

    @Test
    void rejectsWhenNotConfigured() throws Exception {
        NimbusGoogleIdTokenVerifier unconfigured = new NimbusGoogleIdTokenVerifier(
                Set.of(),
                new ImmutableJWKSet<>(new JWKSet(signingKey.toPublicJWK())));
        String token = signToken(validClaimsBuilder().build(), signingKey);
        AuthException ex = assertThrows(AuthException.class, () -> unconfigured.verify(token));
        assertEquals("GOOGLE_NOT_CONFIGURED", ex.getCode());
    }

    @Test
    void validatesAuthorizedPartyClaim() throws Exception {
        String validAzp = signToken(
                validClaimsBuilder().claim("azp", WEB_CLIENT_ID).jwtID(UUID.randomUUID().toString()).build(),
                signingKey);
        assertEquals("109876543210987654321", verifier.verify(validAzp).subject());

        String wrongAzp = signToken(
                validClaimsBuilder().claim("azp", "evil-client.apps.googleusercontent.com").build(),
                signingKey);
        AuthException wrongAzpEx = assertThrows(AuthException.class, () -> verifier.verify(wrongAzp));
        assertEquals("INVALID_TOKEN", wrongAzpEx.getCode());

        String multiAudMissingAzp = signToken(
                validClaimsBuilder().audience(List.of(WEB_CLIENT_ID, IOS_CLIENT_ID)).build(),
                signingKey);
        AuthException missingAzpEx = assertThrows(AuthException.class, () -> verifier.verify(multiAudMissingAzp));
        assertEquals("INVALID_TOKEN", missingAzpEx.getCode());

        String multiAudValidAzp = signToken(
                validClaimsBuilder()
                        .audience(List.of(WEB_CLIENT_ID, IOS_CLIENT_ID))
                        .claim("azp", IOS_CLIENT_ID)
                        .jwtID(UUID.randomUUID().toString())
                        .build(),
                signingKey);
        assertEquals("109876543210987654321", verifier.verify(multiAudValidAzp).subject());
    }

    @Test
    void validatesExpectedNonce() throws Exception {
        String expectedNonce = "nonce-" + UUID.randomUUID();

        String matchingNonceToken = signToken(
                validClaimsBuilder().claim("nonce", expectedNonce).jwtID(UUID.randomUUID().toString()).build(),
                signingKey);
        assertEquals("109876543210987654321", verifier.verify(matchingNonceToken, expectedNonce).subject());

        String missingNonceToken = signToken(
                validClaimsBuilder().jwtID(UUID.randomUUID().toString()).build(),
                signingKey);
        AuthException missingEx = assertThrows(
                AuthException.class, () -> verifier.verify(missingNonceToken, expectedNonce));
        assertEquals("INVALID_TOKEN", missingEx.getCode());

        String wrongNonceToken = signToken(
                validClaimsBuilder().claim("nonce", "different-nonce").jwtID(UUID.randomUUID().toString()).build(),
                signingKey);
        AuthException wrongEx = assertThrows(
                AuthException.class, () -> verifier.verify(wrongNonceToken, expectedNonce));
        assertEquals("INVALID_TOKEN", wrongEx.getCode());
    }

    @Test
    void rejectsReplayedGoogleIdToken() throws Exception {
        String token = signToken(
                validClaimsBuilder().jwtID("jti-" + UUID.randomUUID()).build(),
                signingKey);
        assertEquals("109876543210987654321", verifier.verify(token).subject());

        AuthException replayEx = assertThrows(AuthException.class, () -> verifier.verify(token));
        assertEquals("TOKEN_REPLAYED", replayEx.getCode());

        // Token without jti is also blocked via SHA-256 hash
        String noJtiToken = signToken(
                validClaimsBuilder().claim("nonce", "unique-" + UUID.randomUUID()).build(),
                signingKey);
        assertEquals("109876543210987654321", verifier.verify(noJtiToken).subject());
        AuthException noJtiReplayEx = assertThrows(AuthException.class, () -> verifier.verify(noJtiToken));
        assertEquals("TOKEN_REPLAYED", noJtiReplayEx.getCode());
    }
}
