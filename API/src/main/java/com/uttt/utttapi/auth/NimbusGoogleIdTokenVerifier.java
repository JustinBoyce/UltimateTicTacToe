package com.uttt.utttapi.auth;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.JWSKeySelector;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.jwt.proc.ConfigurableJWTProcessor;
import com.nimbusds.jwt.proc.DefaultJWTClaimsVerifier;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;

@Component
public class NimbusGoogleIdTokenVerifier implements GoogleIdTokenVerifier {

    private static final Set<String> ALLOWED_ISSUERS = Set.of(
            "https://accounts.google.com",
            "accounts.google.com");
    private static final int MAX_CLOCK_SKEW_SECONDS = 60;
    private static final Duration MAX_REPLAY_RETENTION = Duration.ofHours(2);
    private static final int REPLAY_CACHE_SWEEP_THRESHOLD = 1024;
    private static final int REPLAY_CACHE_MAX_SIZE = 10_000;

    private final Set<String> allowedClientIds;
    private final String jwksUri;
    private final Clock clock;
    private final ConcurrentHashMap<String, Instant> consumedTokens = new ConcurrentHashMap<>();
    private volatile ConfigurableJWTProcessor<SecurityContext> jwtProcessor;

    @Autowired
    public NimbusGoogleIdTokenVerifier(AuthProperties authProperties) {
        this.allowedClientIds = authProperties.getGoogleClientIds();
        this.jwksUri = authProperties.getGoogleJwksUri();
        this.clock = Clock.systemUTC();
    }

    /**
     * Package-private constructor for offline unit tests using an in-memory JWKSource.
     */
    NimbusGoogleIdTokenVerifier(Set<String> allowedClientIds, JWKSource<SecurityContext> jwkSource) {
        this(allowedClientIds, jwkSource, Clock.systemUTC());
    }

    NimbusGoogleIdTokenVerifier(Set<String> allowedClientIds, JWKSource<SecurityContext> jwkSource, Clock clock) {
        this.allowedClientIds = allowedClientIds != null ? Set.copyOf(allowedClientIds) : Set.of();
        this.jwksUri = null;
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.jwtProcessor = buildProcessor(jwkSource);
    }

    @Override
    public GoogleTokenClaims verify(String idToken, String expectedNonce) {
        if (allowedClientIds.isEmpty()) {
            throw new AuthException("GOOGLE_NOT_CONFIGURED",
                    "Google sign-in is not configured on the server");
        }
        if (idToken == null || idToken.isBlank()) {
            throw new AuthException("INVALID_TOKEN", "Google ID token is required");
        }

        String trimmedToken = idToken.trim();
        SignedJWT signedJwt;
        try {
            signedJwt = SignedJWT.parse(trimmedToken);
        } catch (ParseException ex) {
            throw new AuthException("INVALID_TOKEN", "Malformed Google ID token", ex);
        }

        JWSAlgorithm algorithm = signedJwt.getHeader().getAlgorithm();
        if (!JWSAlgorithm.RS256.equals(algorithm)) {
            throw new AuthException("INVALID_TOKEN", "Unsupported Google ID token algorithm");
        }

        JWTClaimsSet claims;
        try {
            claims = getOrCreateProcessor().process(signedJwt, null);
        } catch (Exception ex) {
            throw new AuthException("INVALID_TOKEN", "Google ID token verification failed", ex);
        }

        String issuer = claims.getIssuer();
        if (issuer == null || !ALLOWED_ISSUERS.contains(issuer)) {
            throw new AuthException("INVALID_TOKEN", "Invalid Google ID token issuer");
        }

        List<String> audiences = claims.getAudience();
        boolean audienceMatches = audiences != null
                && audiences.stream().anyMatch(allowedClientIds::contains);
        if (!audienceMatches) {
            throw new AuthException("INVALID_TOKEN", "Google ID token audience does not match this application");
        }

        String azp = getStringClaim(claims, "azp");
        if (audiences.size() > 1 && (azp == null || azp.isBlank())) {
            throw new AuthException("INVALID_TOKEN",
                    "Google ID token with multiple audiences must include an authorized party");
        }
        if (azp != null && !azp.isBlank() && !allowedClientIds.contains(azp.trim())) {
            throw new AuthException("INVALID_TOKEN",
                    "Google ID token authorized party does not match this application");
        }

        if (expectedNonce != null && !expectedNonce.isBlank()) {
            String tokenNonce = getStringClaim(claims, "nonce");
            if (tokenNonce == null || !constantTimeEquals(expectedNonce, tokenNonce)) {
                throw new AuthException("INVALID_TOKEN", "Google ID token nonce mismatch");
            }
        }

        String subject = claims.getSubject();
        if (subject == null || subject.isBlank()) {
            throw new AuthException("INVALID_TOKEN", "Google ID token is missing subject");
        }

        String email = getStringClaim(claims, "email");
        boolean emailVerified = getBooleanClaim(claims, "email_verified");
        if (email != null && !email.isBlank() && !emailVerified) {
            throw new AuthException("EMAIL_NOT_VERIFIED", "Google account email must be verified");
        }

        recordSingleUseToken(trimmedToken, claims);

        String name = getStringClaim(claims, "name");
        String givenName = getStringClaim(claims, "given_name");
        String picture = DisplayNameValidator.sanitizeAvatarUrl(getStringClaim(claims, "picture"));

        return new GoogleTokenClaims(
                subject.trim(),
                email != null ? email.trim() : null,
                emailVerified,
                name,
                givenName,
                picture);
    }

    private void recordSingleUseToken(String rawToken, JWTClaimsSet claims) {
        Instant now = clock.instant();
        if (consumedTokens.size() >= REPLAY_CACHE_SWEEP_THRESHOLD) {
            evictExpired(now);
        }

        String jti = claims.getJWTID();
        String replayKey = (jti != null && !jti.isBlank())
                ? "jti:" + jti.trim()
                : "sha256:" + AuthService.sha256Hex(rawToken);

        Instant exp = claims.getExpirationTime() != null
                ? claims.getExpirationTime().toInstant().plusSeconds(MAX_CLOCK_SKEW_SECONDS)
                : now.plus(MAX_REPLAY_RETENTION);
        Instant maxRetention = now.plus(MAX_REPLAY_RETENTION);
        Instant retainUntil = exp.isAfter(maxRetention) ? maxRetention : exp;
        if (!retainUntil.isAfter(now)) {
            retainUntil = now.plusSeconds(MAX_CLOCK_SKEW_SECONDS);
        }

        AtomicBoolean replayed = new AtomicBoolean(false);
        Instant finalRetainUntil = retainUntil;
        consumedTokens.compute(replayKey, (k, existingExpiry) -> {
            if (existingExpiry != null && existingExpiry.isAfter(now)) {
                replayed.set(true);
                return existingExpiry;
            }
            return finalRetainUntil;
        });

        if (replayed.get()) {
            throw new AuthException("TOKEN_REPLAYED", "Google ID token has already been used");
        }

        if (consumedTokens.size() > REPLAY_CACHE_MAX_SIZE) {
            evictExpired(now);
            if (consumedTokens.size() > REPLAY_CACHE_MAX_SIZE) {
                evictEarliestEntries(consumedTokens.size() - REPLAY_CACHE_MAX_SIZE);
            }
        }
    }

    private void evictExpired(Instant now) {
        consumedTokens.entrySet().removeIf(entry -> !entry.getValue().isAfter(now));
    }

    private void evictEarliestEntries(int countToRemove) {
        consumedTokens.entrySet().stream()
                .sorted(Map.Entry.comparingByValue())
                .limit(countToRemove)
                .map(Map.Entry::getKey)
                .forEach(consumedTokens::remove);
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8),
                b.getBytes(StandardCharsets.UTF_8));
    }

    private ConfigurableJWTProcessor<SecurityContext> getOrCreateProcessor() {
        ConfigurableJWTProcessor<SecurityContext> existing = this.jwtProcessor;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (this.jwtProcessor == null) {
                try {
                    JWKSource<SecurityContext> jwkSource = JWKSourceBuilder
                            .create(URI.create(jwksUri).toURL())
                            .retrying(true)
                            .build();
                    this.jwtProcessor = buildProcessor(jwkSource);
                } catch (Exception ex) {
                    throw new AuthException("AUTH_CONFIG_ERROR", "Failed to initialize Google JWKS source", ex);
                }
            }
            return this.jwtProcessor;
        }
    }

    private static ConfigurableJWTProcessor<SecurityContext> buildProcessor(JWKSource<SecurityContext> jwkSource) {
        ConfigurableJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
        JWSKeySelector<SecurityContext> keySelector = new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, jwkSource);
        processor.setJWSKeySelector(keySelector);
        DefaultJWTClaimsVerifier<SecurityContext> claimsVerifier = new DefaultJWTClaimsVerifier<>(
                null,
                Set.of("sub", "iss", "aud", "exp"));
        claimsVerifier.setMaxClockSkew(MAX_CLOCK_SKEW_SECONDS);
        processor.setJWTClaimsSetVerifier(claimsVerifier);
        return processor;
    }

    private static String getStringClaim(JWTClaimsSet claims, String name) {
        Object val = claims.getClaim(name);
        return val instanceof String s ? s : null;
    }

    private static boolean getBooleanClaim(JWTClaimsSet claims, String name) {
        Object val = claims.getClaim(name);
        if (val instanceof Boolean b) {
            return b;
        }
        if (val instanceof String s) {
            return Boolean.parseBoolean(s);
        }
        return false;
    }
}
