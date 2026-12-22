package com.uttt.utttapi.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class AuthService {

    public static final String PROVIDER_GOOGLE = "GOOGLE";
    private static final int SESSION_TOKEN_BYTES = 32;
    private static final Duration LAST_USED_REFRESH_THRESHOLD = Duration.ofHours(24);
    private static final Duration SESSION_PURGE_GRACE = Duration.ofDays(1);

    private final GoogleIdTokenVerifier googleIdTokenVerifier;
    private final AuthProperties authProperties;
    private final UserRepository userRepository;
    private final UserIdentityRepository userIdentityRepository;
    private final UserSessionRepository userSessionRepository;
    private final TransactionTemplate requiresNewTx;
    private final SecureRandom secureRandom = new SecureRandom();

    public record SignInResult(AuthUserDto user, UUID authSessionId, String rawSessionToken) {
    }

    public record ValidatedSession(AuthUserDto user, UUID authSessionId) {
        public AuthenticatedSocketUser toSocketUser() {
            return new AuthenticatedSocketUser(
                    UUID.fromString(user.getId()),
                    authSessionId,
                    user.getDisplayName(),
                    user.getAvatarUrl());
        }
    }

    public AuthService(
            GoogleIdTokenVerifier googleIdTokenVerifier,
            AuthProperties authProperties,
            UserRepository userRepository,
            UserIdentityRepository userIdentityRepository,
            UserSessionRepository userSessionRepository,
            PlatformTransactionManager transactionManager) {
        this.googleIdTokenVerifier = googleIdTokenVerifier;
        this.authProperties = authProperties;
        this.userRepository = userRepository;
        this.userIdentityRepository = userIdentityRepository;
        this.userSessionRepository = userSessionRepository;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public SignInResult signInWithGoogle(String idToken) {
        return signInWithGoogle(idToken, null);
    }

    public SignInResult signInWithGoogle(String idToken, String expectedNonce) {
        GoogleTokenClaims claims = googleIdTokenVerifier.verify(idToken, expectedNonce);
        return upsertIdentityAndCreateSession(PROVIDER_GOOGLE, claims);
    }

    public String generateGoogleNonce() {
        return generateSessionToken();
    }

    public SignInResult signInDev(String subject, String displayName, String email, String avatarUrl) {
        if (!authProperties.isDevLoginEnabled()) {
            throw new AuthException("DEV_LOGIN_DISABLED", "Dev login is disabled");
        }
        if (subject == null || subject.isBlank()) {
            throw new AuthException("INVALID_TOKEN", "Dev subject is required");
        }
        String sanitizedAvatar = DisplayNameValidator.sanitizeAvatarUrl(avatarUrl);
        GoogleTokenClaims claims = new GoogleTokenClaims(
                subject.trim(),
                email != null && !email.isBlank() ? email.trim() : null,
                true,
                displayName,
                displayName,
                sanitizedAvatar);
        return upsertIdentityAndCreateSession(PROVIDER_GOOGLE, claims);
    }

    SignInResult upsertIdentityAndCreateSession(String provider, GoogleTokenClaims claims) {
        try {
            return requiresNewTx.execute(status -> upsertAndCreateSessionTx(provider, claims));
        } catch (DataIntegrityViolationException ex) {
            // Concurrent first-time login race on (provider, provider_subject): retry lookup in a fresh tx
            log.info("Concurrent first-time sign-in detected for provider={}; retrying lookup", provider);
            return requiresNewTx.execute(status -> upsertAndCreateSessionTx(provider, claims));
        }
    }

    private SignInResult upsertAndCreateSessionTx(String provider, GoogleTokenClaims claims) {
        Instant now = Instant.now();
        Optional<UserIdentityEntity> existingIdentity = userIdentityRepository
                .findByProviderAndProviderSubject(provider, claims.subject());

        UserEntity user;
        if (existingIdentity.isPresent()) {
            UserIdentityEntity identity = existingIdentity.get();
            user = userRepository.findById(identity.getUserId())
                    .orElseThrow(() -> new IllegalStateException("User not found for identity " + identity.getId()));
            user.setLastLoginAt(now);
            if (claims.email() != null && !claims.email().isBlank()) {
                user.setEmail(claims.email());
                identity.setProviderEmail(claims.email());
                userIdentityRepository.save(identity);
            }
            if (claims.picture() != null) {
                user.setAvatarUrl(claims.picture());
            }
            user = userRepository.save(user);
        } else {
            user = new UserEntity();
            user.setId(UUID.randomUUID());
            user.setDisplayName(DisplayNameValidator.deriveInitialDisplayName(claims));
            user.setAvatarUrl(claims.picture());
            user.setEmail(claims.email());
            user.setCreatedAt(now);
            user.setUpdatedAt(now);
            user.setLastLoginAt(now);
            user = userRepository.saveAndFlush(user);

            UserIdentityEntity identity = new UserIdentityEntity();
            identity.setUserId(user.getId());
            identity.setProvider(provider);
            identity.setProviderSubject(claims.subject());
            identity.setProviderEmail(claims.email());
            identity.setCreatedAt(now);
            userIdentityRepository.saveAndFlush(identity);
        }

        String rawToken = generateSessionToken();
        UserSessionEntity session = new UserSessionEntity();
        session.setId(UUID.randomUUID());
        session.setUserId(user.getId());
        session.setTokenHash(sha256Hex(rawToken));
        session.setCreatedAt(now);
        session.setLastUsedAt(now);
        session.setExpiresAt(now.plus(Duration.ofDays(authProperties.getSessionTtlDays())));
        session.setRevokedAt(null);
        userSessionRepository.saveAndFlush(session);

        int keepOthers = Math.max(0, authProperties.getMaxActiveSessionsPerUser() - 1);
        userSessionRepository.revokeExcessActiveSessions(user.getId(), session.getId(), now, now, keepOthers);

        return new SignInResult(AuthUserDto.fromEntity(user), session.getId(), rawToken);
    }

    @Transactional
    public Optional<ValidatedSession> validateSessionToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        String hash = sha256Hex(rawToken.trim());
        Optional<UserSessionEntity> sessionOpt = userSessionRepository.findByTokenHash(hash);
        if (sessionOpt.isEmpty()) {
            return Optional.empty();
        }

        UserSessionEntity session = sessionOpt.get();
        Instant now = Instant.now();
        Instant absoluteExpiry = session.getCreatedAt() != null
                ? session.getCreatedAt().plus(Duration.ofDays(authProperties.getSessionMaxLifetimeDays()))
                : session.getExpiresAt();
        if (session.getRevokedAt() != null
                || !session.getExpiresAt().isAfter(now)
                || !absoluteExpiry.isAfter(now)) {
            return Optional.empty();
        }

        Optional<UserEntity> userOpt = userRepository.findById(session.getUserId());
        if (userOpt.isEmpty()) {
            return Optional.empty();
        }

        if (session.getLastUsedAt() == null
                || Duration.between(session.getLastUsedAt(), now).compareTo(LAST_USED_REFRESH_THRESHOLD) >= 0) {
            Instant slidingExpiry = now.plus(Duration.ofDays(authProperties.getSessionTtlDays()));
            session.setLastUsedAt(now);
            session.setExpiresAt(slidingExpiry.isBefore(absoluteExpiry) ? slidingExpiry : absoluteExpiry);
            userSessionRepository.save(session);
        }

        return Optional.of(new ValidatedSession(AuthUserDto.fromEntity(userOpt.get()), session.getId()));
    }

    @Transactional
    public void revokeSession(UUID authSessionId) {
        if (authSessionId == null) {
            return;
        }
        userSessionRepository.revokeSession(authSessionId, Instant.now());
    }

    @Transactional
    public AuthUserDto updateDisplayName(UUID userId, String rawDisplayName) {
        if (userId == null) {
            throw new AuthException("UNAUTHENTICATED", "Sign in to update your display name");
        }
        String validated = DisplayNameValidator.normalizeAndValidate(rawDisplayName);
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new AuthException("USER_NOT_FOUND", "Account not found"));
        user.setDisplayName(validated);
        user.setUpdatedAt(Instant.now());
        user = userRepository.save(user);
        return AuthUserDto.fromEntity(user);
    }

    @Transactional(readOnly = true)
    public Optional<AuthUserDto> findUserDto(UUID userId) {
        if (userId == null) {
            return Optional.empty();
        }
        return userRepository.findById(userId).map(AuthUserDto::fromEntity);
    }

    @Transactional(readOnly = true)
    public Map<UUID, UserEntity> findUsersByIds(Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<UUID, UserEntity> map = new HashMap<>();
        for (UserEntity user : userRepository.findAllById(ids)) {
            map.put(user.getId(), user);
        }
        return map;
    }

    @Transactional
    public int purgeExpiredAndRevokedSessions() {
        Instant cutoff = Instant.now().minus(SESSION_PURGE_GRACE);
        return userSessionRepository.deleteExpiredOrRevokedBefore(cutoff);
    }

    public boolean isGoogleConfigured() {
        return authProperties.isGoogleConfigured();
    }

    public boolean isDevLoginEnabled() {
        return authProperties.isDevLoginEnabled();
    }

    private String generateSessionToken() {
        byte[] bytes = new byte[SESSION_TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
