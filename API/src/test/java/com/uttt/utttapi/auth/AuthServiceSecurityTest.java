package com.uttt.utttapi.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

class AuthServiceSecurityTest {

    private GoogleIdTokenVerifier verifier;
    private AuthProperties authProperties;
    private UserRepository userRepository;
    private UserIdentityRepository userIdentityRepository;
    private UserSessionRepository userSessionRepository;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        verifier = mock(GoogleIdTokenVerifier.class);
        authProperties = new AuthProperties(
                "web-client.apps.googleusercontent.com",
                "https://www.googleapis.com/oauth2/v3/certs",
                7,
                30,
                5,
                64,
                15,
                60,
                false,
                true,
                new MockEnvironment());
        userRepository = mock(UserRepository.class);
        userIdentityRepository = mock(UserIdentityRepository.class);
        userSessionRepository = mock(UserSessionRepository.class);
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));

        authService = new AuthService(
                verifier,
                authProperties,
                userRepository,
                userIdentityRepository,
                userSessionRepository,
                txManager);
    }

    @Test
    void signInWithGooglePassesExpectedNonceAndEnforcesActiveSessionCap() {
        GoogleTokenClaims claims = new GoogleTokenClaims(
                "sub-123", "alice@example.com", true, "Alice", "Alice", "https://example.com/a.png");
        when(verifier.verify("id-token-1", "expected-nonce-1")).thenReturn(claims);
        when(userIdentityRepository.findByProviderAndProviderSubject(AuthService.PROVIDER_GOOGLE, "sub-123"))
                .thenReturn(Optional.empty());
        when(userRepository.saveAndFlush(any(UserEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userIdentityRepository.saveAndFlush(any(UserIdentityEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userSessionRepository.saveAndFlush(any(UserSessionEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        AuthService.SignInResult result = authService.signInWithGoogle("id-token-1", "expected-nonce-1");

        verify(verifier).verify("id-token-1", "expected-nonce-1");
        // Cap is 5, so keepOthersCount must be 4
        verify(userSessionRepository).revokeExcessActiveSessions(
                eq(UUID.fromString(result.user().getId())),
                eq(result.authSessionId()),
                any(Instant.class),
                any(Instant.class),
                eq(4));
    }

    @Test
    void validateSessionTokenRejectsSessionsPastAbsoluteMaxLifetime() {
        String rawToken = "test-raw-session-token";
        UUID userId = UUID.randomUUID();
        Instant now = Instant.now();

        UserSessionEntity expiredByMaxLifetime = new UserSessionEntity();
        expiredByMaxLifetime.setId(UUID.randomUUID());
        expiredByMaxLifetime.setUserId(userId);
        expiredByMaxLifetime.setTokenHash(AuthService.sha256Hex(rawToken));
        expiredByMaxLifetime.setCreatedAt(now.minus(Duration.ofDays(31)));
        expiredByMaxLifetime.setLastUsedAt(now.minus(Duration.ofHours(2)));
        // Even if sliding expiresAt is still in the future, created_at > 30d must reject
        expiredByMaxLifetime.setExpiresAt(now.plus(Duration.ofDays(5)));

        when(userSessionRepository.findByTokenHash(AuthService.sha256Hex(rawToken)))
                .thenReturn(Optional.of(expiredByMaxLifetime));

        assertTrue(authService.validateSessionToken(rawToken).isEmpty());
    }

    @Test
    void validateSessionTokenCapsSlidingRefreshAtAbsoluteMaxLifetime() {
        String rawToken = "test-sliding-cap-token";
        UUID userId = UUID.randomUUID();
        Instant now = Instant.now();
        Instant createdAt = now.minus(Duration.ofDays(28));
        Instant expectedCap = createdAt.plus(Duration.ofDays(30));

        UserSessionEntity session = new UserSessionEntity();
        session.setId(UUID.randomUUID());
        session.setUserId(userId);
        session.setTokenHash(AuthService.sha256Hex(rawToken));
        session.setCreatedAt(createdAt);
        session.setLastUsedAt(now.minus(Duration.ofDays(2)));
        session.setExpiresAt(now.plus(Duration.ofDays(5)));

        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setDisplayName("Alice");

        when(userSessionRepository.findByTokenHash(AuthService.sha256Hex(rawToken)))
                .thenReturn(Optional.of(session));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userSessionRepository.save(any(UserSessionEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        Optional<AuthService.ValidatedSession> validated = authService.validateSessionToken(rawToken);
        assertTrue(validated.isPresent());
        assertFalse(session.getExpiresAt().isAfter(expectedCap),
                "Sliding refresh must not exceed absolute 30-day cap");
        assertEquals(expectedCap, session.getExpiresAt());
    }
}
