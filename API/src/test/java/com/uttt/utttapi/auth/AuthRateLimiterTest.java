package com.uttt.utttapi.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.corundumstudio.socketio.HandshakeData;
import com.corundumstudio.socketio.SocketIOClient;

import io.netty.handler.codec.http.DefaultHttpHeaders;

class AuthRateLimiterTest {

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> now;

        MutableClock(Instant initial) {
            this.now = new AtomicReference<>(initial);
        }

        void advance(Duration delta) {
            now.updateAndGet(t -> t.plus(delta));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }

    private SocketIOClient mockClient(String remoteIp, String xForwardedFor) {
        SocketIOClient client = mock(SocketIOClient.class);
        when(client.getSessionId()).thenReturn(UUID.randomUUID());
        when(client.getRemoteAddress()).thenReturn(new InetSocketAddress(remoteIp, 54321));
        DefaultHttpHeaders headers = new DefaultHttpHeaders();
        if (xForwardedFor != null) {
            headers.add("X-Forwarded-For", xForwardedFor);
        }
        HandshakeData handshake = mock(HandshakeData.class);
        when(handshake.getHttpHeaders()).thenReturn(headers);
        when(client.getHandshakeData()).thenReturn(handshake);
        return client;
    }

    @Test
    void enforcesPerSocketLimitAndResetsAfterWindow() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        AuthRateLimiter limiter = new AuthRateLimiter(2, 10, false, clock);
        SocketIOClient client = mockClient("192.0.2.10", null);

        assertTrue(limiter.allowAuthAttempt(client));
        assertTrue(limiter.allowAuthAttempt(client));
        assertFalse(limiter.allowAuthAttempt(client));

        clock.advance(Duration.ofSeconds(61));
        assertTrue(limiter.allowAuthAttempt(client));
    }

    @Test
    void enforcesPerIpLimitAcrossMultipleSockets() {
        MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        AuthRateLimiter limiter = new AuthRateLimiter(5, 3, false, clock);
        SocketIOClient c1 = mockClient("198.51.100.7", null);
        SocketIOClient c2 = mockClient("198.51.100.7", null);
        SocketIOClient otherIp = mockClient("203.0.113.9", null);

        assertTrue(limiter.allowAuthAttempt(c1));
        assertTrue(limiter.allowAuthAttempt(c1));
        assertTrue(limiter.allowAuthAttempt(c2));
        assertFalse(limiter.allowAuthAttempt(c2));

        // Different IP is unaffected
        assertTrue(limiter.allowAuthAttempt(otherIp));
    }

    @Test
    void extractsRightmostForwardedIpOnlyWhenProxyTrusted() {
        SocketIOClient client = mockClient("10.0.0.2", "1.1.1.1, 203.0.113.42");

        assertEquals("10.0.0.2", AuthRateLimiter.extractClientIp(client, false));
        assertEquals("203.0.113.42", AuthRateLimiter.extractClientIp(client, true));
    }
}
