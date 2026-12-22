package com.uttt.utttapi.auth;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.corundumstudio.socketio.HandshakeData;
import com.corundumstudio.socketio.SocketIOClient;

@Component
public class AuthRateLimiter {

    private static final Duration WINDOW = Duration.ofMinutes(1);
    private static final int CLEANUP_THRESHOLD = 2048;
    private static final int MAX_TRACKED_BUCKETS = 20_000;
    private static final String[] SOCKET_SCOPES = {
            "auth", "acct", "room_create", "room_join", "chat", "game"
    };

    public static final int DEFAULT_ROOM_CREATE_PER_SOCKET = 10;
    public static final int DEFAULT_ROOM_CREATE_PER_IP = 60;
    public static final int DEFAULT_ROOM_JOIN_PER_SOCKET = 20;
    public static final int DEFAULT_ROOM_JOIN_PER_IP = 120;
    public static final int DEFAULT_CHAT_PER_SOCKET = 30;
    public static final int DEFAULT_CHAT_PER_IP = 180;
    public static final int DEFAULT_GAME_ACTION_PER_SOCKET = 90;
    public static final int DEFAULT_GAME_ACTION_PER_IP = 600;

    private final int perSocketAuthLimit;
    private final int perIpAuthLimit;
    private final int perSocketRoomCreateLimit;
    private final int perIpRoomCreateLimit;
    private final int perSocketRoomJoinLimit;
    private final int perIpRoomJoinLimit;
    private final int perSocketChatLimit;
    private final int perIpChatLimit;
    private final int perSocketGameActionLimit;
    private final int perIpGameActionLimit;
    private final boolean trustForwardedFor;
    private final Clock clock;
    private final ConcurrentHashMap<String, WindowCounter> buckets = new ConcurrentHashMap<>();

    @Autowired
    public AuthRateLimiter(AuthProperties authProperties) {
        this(
                authProperties.getRateLimitPerSocketPerMinute(),
                authProperties.getRateLimitPerIpPerMinute(),
                authProperties.isTrustForwardedFor(),
                Clock.systemUTC());
    }

    AuthRateLimiter(int perSocketAuthLimit, int perIpAuthLimit, boolean trustForwardedFor, Clock clock) {
        this(
                perSocketAuthLimit,
                perIpAuthLimit,
                DEFAULT_ROOM_CREATE_PER_SOCKET,
                DEFAULT_ROOM_CREATE_PER_IP,
                DEFAULT_ROOM_JOIN_PER_SOCKET,
                DEFAULT_ROOM_JOIN_PER_IP,
                DEFAULT_CHAT_PER_SOCKET,
                DEFAULT_CHAT_PER_IP,
                DEFAULT_GAME_ACTION_PER_SOCKET,
                DEFAULT_GAME_ACTION_PER_IP,
                trustForwardedFor,
                clock);
    }

    public AuthRateLimiter(
            int perSocketAuthLimit,
            int perIpAuthLimit,
            int perSocketRoomCreateLimit,
            int perIpRoomCreateLimit,
            int perSocketRoomJoinLimit,
            int perIpRoomJoinLimit,
            int perSocketChatLimit,
            int perIpChatLimit,
            int perSocketGameActionLimit,
            int perIpGameActionLimit,
            boolean trustForwardedFor,
            Clock clock) {
        this.perSocketAuthLimit = Math.max(1, perSocketAuthLimit);
        this.perIpAuthLimit = Math.max(1, perIpAuthLimit);
        this.perSocketRoomCreateLimit = Math.max(1, perSocketRoomCreateLimit);
        this.perIpRoomCreateLimit = Math.max(1, perIpRoomCreateLimit);
        this.perSocketRoomJoinLimit = Math.max(1, perSocketRoomJoinLimit);
        this.perIpRoomJoinLimit = Math.max(1, perIpRoomJoinLimit);
        this.perSocketChatLimit = Math.max(1, perSocketChatLimit);
        this.perIpChatLimit = Math.max(1, perIpChatLimit);
        this.perSocketGameActionLimit = Math.max(1, perSocketGameActionLimit);
        this.perIpGameActionLimit = Math.max(1, perIpGameActionLimit);
        this.trustForwardedFor = trustForwardedFor;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public boolean allowAuthAttempt(SocketIOClient client) {
        return allow(client, "auth", perSocketAuthLimit, perIpAuthLimit);
    }

    public boolean allowAccountAction(SocketIOClient client) {
        return allow(client, "acct", perSocketAuthLimit * 2, perIpAuthLimit * 2);
    }

    public boolean allowRoomCreate(SocketIOClient client) {
        return allow(client, "room_create", perSocketRoomCreateLimit, perIpRoomCreateLimit);
    }

    public boolean allowRoomJoin(SocketIOClient client) {
        return allow(client, "room_join", perSocketRoomJoinLimit, perIpRoomJoinLimit);
    }

    public boolean allowChatMessage(SocketIOClient client) {
        return allow(client, "chat", perSocketChatLimit, perIpChatLimit);
    }

    public boolean allowGameAction(SocketIOClient client) {
        return allow(client, "game", perSocketGameActionLimit, perIpGameActionLimit);
    }

    public void onSocketDisconnected(UUID socketId) {
        if (socketId == null) {
            return;
        }
        String suffix = ":s:" + socketId;
        for (String scope : SOCKET_SCOPES) {
            buckets.remove(scope + suffix);
        }
    }

    boolean allow(SocketIOClient client, String scope, int socketLimit, int ipLimit) {
        UUID socketId = client != null ? client.getSessionId() : null;
        String ip = extractClientIp(client, trustForwardedFor);
        return allowKeys(socketId, ip, scope, socketLimit, ipLimit);
    }

    boolean allowKeys(UUID socketId, String clientIp, String scope, int socketLimit, int ipLimit) {
        long nowMillis = clock.millis();
        long windowMillis = WINDOW.toMillis();

        if (buckets.size() >= CLEANUP_THRESHOLD) {
            evictExpired(nowMillis, windowMillis);
        }

        if (socketId != null && !tryConsume(scope + ":s:" + socketId, socketLimit, nowMillis, windowMillis)) {
            return false;
        }
        String normalizedIp = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
        if (!tryConsume(scope + ":ip:" + normalizedIp, ipLimit, nowMillis, windowMillis)) {
            return false;
        }

        if (buckets.size() > MAX_TRACKED_BUCKETS) {
            evictExpired(nowMillis, windowMillis);
            if (buckets.size() > MAX_TRACKED_BUCKETS) {
                evictOldest(buckets.size() - MAX_TRACKED_BUCKETS);
            }
        }
        return true;
    }

    private boolean tryConsume(String key, int limit, long nowMillis, long windowMillis) {
        AtomicBoolean allowed = new AtomicBoolean(false);
        buckets.compute(key, (k, existing) -> {
            if (existing == null || nowMillis - existing.windowStartMillis >= windowMillis) {
                allowed.set(true);
                return new WindowCounter(nowMillis, 1);
            }
            if (existing.count < limit) {
                allowed.set(true);
                return new WindowCounter(existing.windowStartMillis, existing.count + 1);
            }
            return existing;
        });
        return allowed.get();
    }

    private void evictExpired(long nowMillis, long windowMillis) {
        buckets.entrySet().removeIf(entry -> nowMillis - entry.getValue().windowStartMillis >= windowMillis);
    }

    private void evictOldest(int countToRemove) {
        buckets.entrySet().stream()
                .sorted(Map.Entry.comparingByValue((a, b) -> Long.compare(a.windowStartMillis, b.windowStartMillis)))
                .limit(countToRemove)
                .map(Map.Entry::getKey)
                .forEach(buckets::remove);
    }

    static String extractClientIp(SocketIOClient client, boolean trustForwardedFor) {
        if (client == null) {
            return "unknown";
        }
        if (trustForwardedFor) {
            HandshakeData handshake = client.getHandshakeData();
            if (handshake != null && handshake.getHttpHeaders() != null) {
                String xff = handshake.getHttpHeaders().get("X-Forwarded-For");
                if (xff != null && !xff.isBlank()) {
                    String[] parts = xff.split(",");
                    for (int i = parts.length - 1; i >= 0; i--) {
                        String candidate = parts[i].trim();
                        if (!candidate.isEmpty()) {
                            return candidate;
                        }
                    }
                }
            }
        }
        SocketAddress addr = client.getRemoteAddress();
        if (addr instanceof InetSocketAddress inet) {
            if (inet.getAddress() != null) {
                return inet.getAddress().getHostAddress();
            }
            return inet.getHostString();
        }
        return addr != null ? addr.toString() : "unknown";
    }

    private record WindowCounter(long windowStartMillis, int count) {
    }
}
