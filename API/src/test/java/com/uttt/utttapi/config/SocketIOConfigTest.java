package com.uttt.utttapi.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import com.corundumstudio.socketio.AuthorizationListener;
import com.corundumstudio.socketio.Configuration;
import com.corundumstudio.socketio.HandshakeData;

import io.netty.handler.codec.http.DefaultHttpHeaders;

class SocketIOConfigTest {

    private HandshakeData handshakeWithOrigin(String origin) {
        HandshakeData data = mock(HandshakeData.class);
        DefaultHttpHeaders headers = new DefaultHttpHeaders();
        if (origin != null) {
            headers.add("Origin", origin);
        }
        when(data.getHttpHeaders()).thenReturn(headers);
        return data;
    }

    @Test
    void singleExplicitOriginEnforcesNormalizedAllowlistAndHardensLimits() {
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");
        SocketIOConfig socketIOConfig = new SocketIOConfig(
                "0.0.0.0", 8085, "https://JustinBoyce.github.io/", 65_536, 65_536, prodEnv);

        Configuration config = socketIOConfig.buildConfiguration();
        assertEquals("https://justinboyce.github.io", config.getOrigin());
        assertFalse(config.isAddVersionHeader());
        assertEquals(65_536, config.getMaxFramePayloadLength());
        assertEquals(65_536, config.getMaxHttpContentLength());

        AuthorizationListener listener = config.getAuthorizationListener();
        assertTrue(listener.getAuthorizationResult(handshakeWithOrigin("https://justinboyce.github.io")).isAuthorized());
        assertTrue(listener.getAuthorizationResult(handshakeWithOrigin("HTTPS://JustinBoyce.github.io")).isAuthorized());
        // Native mobile clients omit Origin header
        assertTrue(listener.getAuthorizationResult(handshakeWithOrigin(null)).isAuthorized());
        // Disallowed origins and literal "null" must be rejected
        assertFalse(listener.getAuthorizationResult(handshakeWithOrigin("null")).isAuthorized());
        assertFalse(listener.getAuthorizationResult(handshakeWithOrigin("NULL")).isAuthorized());
        assertFalse(listener.getAuthorizationResult(handshakeWithOrigin("https://evil.example.com")).isAuthorized());
        assertFalse(listener.getAuthorizationResult(handshakeWithOrigin("https://justinboyce.github.io.evil.com")).isAuthorized());
        assertFalse(listener.getAuthorizationResult(handshakeWithOrigin("http://justinboyce.github.io")).isAuthorized());
    }

    @Test
    void multiOriginListDoesNotDowngradeToWildcardAndEnforcesExactAllowlist() {
        MockEnvironment localEnv = new MockEnvironment();
        localEnv.setActiveProfiles("local");
        SocketIOConfig socketIOConfig = new SocketIOConfig(
                "localhost", 8085, "http://localhost:5173, http://127.0.0.1:5173", 65_536, 65_536, localEnv);

        Configuration config = socketIOConfig.buildConfiguration();
        // Multi-origin uses null static origin + strict AuthorizationListener, never wildcard '*'
        assertNull(config.getOrigin());

        AuthorizationListener listener = config.getAuthorizationListener();
        assertTrue(listener.getAuthorizationResult(handshakeWithOrigin("http://localhost:5173")).isAuthorized());
        assertTrue(listener.getAuthorizationResult(handshakeWithOrigin("http://127.0.0.1:5173")).isAuthorized());
        assertFalse(listener.getAuthorizationResult(handshakeWithOrigin("http://localhost:3000")).isAuthorized());
        assertFalse(listener.getAuthorizationResult(handshakeWithOrigin("https://evil.example.com")).isAuthorized());
        assertFalse(listener.getAuthorizationResult(handshakeWithOrigin("null")).isAuthorized());
    }

    @Test
    void prodProfileRejectsWildcardAndBlankAllowedOrigins() {
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");

        SocketIOConfig wildcard = new SocketIOConfig("0.0.0.0", 8085, "*", 65_536, 65_536, prodEnv);
        assertThrows(IllegalStateException.class, wildcard::buildConfiguration);

        SocketIOConfig mixedWildcard = new SocketIOConfig(
                "0.0.0.0", 8085, "https://justinboyce.github.io,*", 65_536, 65_536, prodEnv);
        assertThrows(IllegalStateException.class, mixedWildcard::buildConfiguration);

        SocketIOConfig blank = new SocketIOConfig("0.0.0.0", 8085, "   ", 65_536, 65_536, prodEnv);
        assertThrows(IllegalStateException.class, blank::buildConfiguration);
    }

    @Test
    void debugPropertiesBlocksAlmostWonInProdAndAllowsInLocal() {
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");
        DebugProperties prodEnabled = new DebugProperties(true, prodEnv);
        assertThrows(IllegalStateException.class, prodEnabled::validateSafety);

        DebugProperties prodDisabled = new DebugProperties(false, prodEnv);
        assertDoesNotThrow(prodDisabled::validateSafety);

        MockEnvironment localEnv = new MockEnvironment();
        localEnv.setActiveProfiles("local");
        DebugProperties localEnabled = new DebugProperties(true, localEnv);
        assertDoesNotThrow(localEnabled::validateSafety);
    }
}
