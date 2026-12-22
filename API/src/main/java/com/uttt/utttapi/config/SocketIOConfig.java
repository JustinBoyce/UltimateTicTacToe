package com.uttt.utttapi.config;

import java.net.URI;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import com.corundumstudio.socketio.AuthorizationListener;
import com.corundumstudio.socketio.AuthorizationResult;
import com.corundumstudio.socketio.HandshakeData;
import com.corundumstudio.socketio.SocketIOServer;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Configuration
public class SocketIOConfig {

    public static final int DEFAULT_MAX_FRAME_PAYLOAD_LENGTH = 65_536;
    public static final int DEFAULT_MAX_HTTP_CONTENT_LENGTH = 65_536;

    private final String host;
    private final Integer port;
    private final String allowedOrigins;
    private final int maxFramePayloadLength;
    private final int maxHttpContentLength;
    private final Environment environment;

    @Autowired
    public SocketIOConfig(
            @Value("${socket-server.host}") String host,
            @Value("${socket-server.port}") Integer port,
            @Value("${socket-server.allowed-origins}") String allowedOrigins,
            @Value("${socket-server.max-frame-payload-length:" + DEFAULT_MAX_FRAME_PAYLOAD_LENGTH + "}") int maxFramePayloadLength,
            @Value("${socket-server.max-http-content-length:" + DEFAULT_MAX_HTTP_CONTENT_LENGTH + "}") int maxHttpContentLength,
            Environment environment) {
        this.host = host;
        this.port = port;
        this.allowedOrigins = allowedOrigins;
        this.maxFramePayloadLength = Math.max(4096, maxFramePayloadLength);
        this.maxHttpContentLength = Math.max(4096, maxHttpContentLength);
        this.environment = environment;
    }

    @Bean
    public SocketIOServer socketIOServer() {
        return new SocketIOServer(buildConfiguration());
    }

    com.corundumstudio.socketio.Configuration buildConfiguration() {
        OriginPolicy policy = parseOriginPolicy(allowedOrigins, isProdProfile());

        com.corundumstudio.socketio.Configuration config = new com.corundumstudio.socketio.Configuration();
        config.setHostname(host);
        config.setPort(port);
        config.setAddVersionHeader(false);
        config.setMaxFramePayloadLength(maxFramePayloadLength);
        config.setMaxHttpContentLength(maxHttpContentLength);

        if (policy.allowAll()) {
            config.setOrigin("*");
            log.warn("Socket.IO origin check is configured with wildcard '*' — non-production use only");
        } else if (policy.allowedOrigins().size() == 1) {
            config.setOrigin(policy.allowedOrigins().iterator().next());
        } else {
            // Multiple explicit origins: leave netty-socketio static origin null so EncoderHandler
            // echoes the request's Origin header ONLY after the AuthorizationListener below approves it.
            config.setOrigin(null);
        }

        config.setAuthorizationListener(createOriginAuthorizationListener(policy));
        return config;
    }

    private boolean isProdProfile() {
        return environment != null && Arrays.asList(environment.getActiveProfiles()).contains("prod");
    }

    static OriginPolicy parseOriginPolicy(String rawAllowedOrigins, boolean prodProfile) {
        if (rawAllowedOrigins == null || rawAllowedOrigins.isBlank()) {
            if (prodProfile) {
                throw new IllegalStateException(
                        "socket-server.allowed-origins must specify at least one explicit origin when the 'prod' profile is active");
            }
            return new OriginPolicy(true, Set.of());
        }

        Set<String> parsed = new LinkedHashSet<>();
        boolean wildcard = false;
        for (String part : rawAllowedOrigins.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if ("*".equals(trimmed)) {
                wildcard = true;
                continue;
            }
            String normalized = normalizeOrigin(trimmed);
            if (normalized == null) {
                throw new IllegalStateException("Invalid origin in socket-server.allowed-origins: " + trimmed);
            }
            parsed.add(normalized);
        }

        if (wildcard) {
            if (prodProfile) {
                throw new IllegalStateException(
                        "Wildcard '*' is not allowed in socket-server.allowed-origins when the 'prod' profile is active");
            }
            return new OriginPolicy(true, Set.of());
        }

        if (parsed.isEmpty()) {
            if (prodProfile) {
                throw new IllegalStateException(
                        "socket-server.allowed-origins must specify at least one explicit origin when the 'prod' profile is active");
            }
            return new OriginPolicy(true, Set.of());
        }

        return new OriginPolicy(false, Collections.unmodifiableSet(parsed));
    }

    static AuthorizationListener createOriginAuthorizationListener(OriginPolicy policy) {
        return (HandshakeData handshakeData) -> isOriginAuthorized(handshakeData, policy)
                ? AuthorizationResult.SUCCESSFUL_AUTHORIZATION
                : AuthorizationResult.FAILED_AUTHORIZATION;
    }

    static boolean isOriginAuthorized(HandshakeData handshakeData, OriginPolicy policy) {
        if (handshakeData == null || handshakeData.getHttpHeaders() == null) {
            return true;
        }
        String rawOrigin = handshakeData.getHttpHeaders().get("Origin");
        if (rawOrigin == null || rawOrigin.isBlank()) {
            // Native mobile clients (React Native / Expo) and non-browser clients omit Origin.
            // Browsers always send Origin on cross-origin polling and WebSocket handshakes.
            return true;
        }
        String trimmed = rawOrigin.trim();
        if ("null".equalsIgnoreCase(trimmed)) {
            log.warn("Rejected Socket.IO handshake with 'null' Origin header");
            return false;
        }
        if (policy.allowAll()) {
            return true;
        }
        String normalized = normalizeOrigin(trimmed);
        if (normalized == null || !policy.allowedOrigins().contains(normalized)) {
            log.warn("Rejected Socket.IO handshake from disallowed Origin '{}'", trimmed);
            return false;
        }
        return true;
    }

    static String normalizeOrigin(String rawOrigin) {
        if (rawOrigin == null) {
            return null;
        }
        String trimmed = rawOrigin.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            URI uri = URI.create(trimmed);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null || host.isBlank()) {
                return null;
            }
            String lowerScheme = scheme.toLowerCase(Locale.ROOT);
            if (!"http".equals(lowerScheme) && !"https".equals(lowerScheme)) {
                return null;
            }
            if (uri.getRawUserInfo() != null
                    || (uri.getRawPath() != null && !uri.getRawPath().isEmpty())
                    || uri.getRawQuery() != null
                    || uri.getRawFragment() != null) {
                return null;
            }
            String lowerHost = host.toLowerCase(Locale.ROOT);
            int port = uri.getPort();
            boolean isDefaultPort = ("http".equals(lowerScheme) && port == 80)
                    || ("https".equals(lowerScheme) && port == 443);
            if (port != -1 && !isDefaultPort) {
                return lowerScheme + "://" + lowerHost + ":" + port;
            }
            return lowerScheme + "://" + lowerHost;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    record OriginPolicy(boolean allowAll, Set<String> allowedOrigins) {
    }
}
