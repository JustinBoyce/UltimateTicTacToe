package com.uttt.utttapi.auth;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import lombok.Getter;

@Component
@Getter
public class AuthProperties {

    public static final long DEFAULT_SESSION_TTL_DAYS = 7;
    public static final long DEFAULT_SESSION_MAX_LIFETIME_DAYS = 30;
    public static final int DEFAULT_MAX_ACTIVE_SESSIONS_PER_USER = 10;
    public static final int DEFAULT_AUTH_QUEUE_CAPACITY = 64;
    public static final int DEFAULT_RATE_LIMIT_PER_SOCKET_PER_MINUTE = 15;
    public static final int DEFAULT_RATE_LIMIT_PER_IP_PER_MINUTE = 60;

    private final Set<String> googleClientIds;
    private final String googleJwksUri;
    private final long sessionTtlDays;
    private final long sessionMaxLifetimeDays;
    private final int maxActiveSessionsPerUser;
    private final int authQueueCapacity;
    private final int rateLimitPerSocketPerMinute;
    private final int rateLimitPerIpPerMinute;
    private final boolean trustForwardedFor;
    private final boolean devLoginEnabled;
    private final Environment environment;

    @Autowired
    public AuthProperties(
            @Value("${uttt.auth.google.client-ids:}") String rawClientIds,
            @Value("${uttt.auth.google.jwks-uri:https://www.googleapis.com/oauth2/v3/certs}") String googleJwksUri,
            @Value("${uttt.auth.session-ttl-days:7}") long sessionTtlDays,
            @Value("${uttt.auth.session-max-lifetime-days:30}") long sessionMaxLifetimeDays,
            @Value("${uttt.auth.max-active-sessions-per-user:10}") int maxActiveSessionsPerUser,
            @Value("${uttt.auth.executor-queue-capacity:64}") int authQueueCapacity,
            @Value("${uttt.auth.rate-limit.per-socket-per-minute:15}") int rateLimitPerSocketPerMinute,
            @Value("${uttt.auth.rate-limit.per-ip-per-minute:60}") int rateLimitPerIpPerMinute,
            @Value("${uttt.auth.trust-forwarded-for:false}") boolean trustForwardedFor,
            @Value("${uttt.auth.dev-login-enabled:false}") boolean devLoginEnabled,
            Environment environment) {
        this.googleClientIds = parseClientIds(rawClientIds);
        this.googleJwksUri = googleJwksUri;
        this.sessionTtlDays = Math.max(1, sessionTtlDays);
        this.sessionMaxLifetimeDays = Math.max(this.sessionTtlDays, sessionMaxLifetimeDays);
        this.maxActiveSessionsPerUser = Math.max(1, maxActiveSessionsPerUser);
        this.authQueueCapacity = Math.max(1, authQueueCapacity);
        this.rateLimitPerSocketPerMinute = Math.max(1, rateLimitPerSocketPerMinute);
        this.rateLimitPerIpPerMinute = Math.max(1, rateLimitPerIpPerMinute);
        this.trustForwardedFor = trustForwardedFor;
        this.devLoginEnabled = devLoginEnabled;
        this.environment = environment;
    }

    AuthProperties(
            String rawClientIds,
            String googleJwksUri,
            long sessionTtlDays,
            boolean devLoginEnabled,
            Environment environment) {
        this(
                rawClientIds,
                googleJwksUri,
                sessionTtlDays,
                Math.max(sessionTtlDays, DEFAULT_SESSION_MAX_LIFETIME_DAYS),
                DEFAULT_MAX_ACTIVE_SESSIONS_PER_USER,
                DEFAULT_AUTH_QUEUE_CAPACITY,
                DEFAULT_RATE_LIMIT_PER_SOCKET_PER_MINUTE,
                DEFAULT_RATE_LIMIT_PER_IP_PER_MINUTE,
                false,
                devLoginEnabled,
                environment);
    }

    @PostConstruct
    public void validateSafety() {
        if (devLoginEnabled && environment != null && Arrays.asList(environment.getActiveProfiles()).contains("prod")) {
            throw new IllegalStateException(
                    "uttt.auth.dev-login-enabled must never be enabled when the 'prod' Spring profile is active");
        }
    }

    public boolean isGoogleConfigured() {
        return !googleClientIds.isEmpty();
    }

    public static Set<String> parseClientIds(String rawClientIds) {
        if (rawClientIds == null || rawClientIds.isBlank()) {
            return Set.of();
        }
        Set<String> result = new LinkedHashSet<>();
        for (String part : rawClientIds.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                result.add(trimmed);
            }
        }
        return Collections.unmodifiableSet(result);
    }
}
