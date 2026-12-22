package com.uttt.utttapi.auth;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class AuthPropertiesTest {

    @Test
    void parsesCommaSeparatedClientIds() {
        assertEquals(Set.of("web-id", "ios-id"), AuthProperties.parseClientIds(" web-id , ios-id , "));
        assertEquals(Set.of(), AuthProperties.parseClientIds("   "));
    }

    @Test
    void blocksDevLoginWhenProdProfileIsActive() {
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");
        AuthProperties props = new AuthProperties("", "https://www.googleapis.com/oauth2/v3/certs", 30, true, prodEnv);
        assertThrows(IllegalStateException.class, props::validateSafety);
    }

    @Test
    void allowsDevLoginInLocalProfile() {
        MockEnvironment localEnv = new MockEnvironment();
        localEnv.setActiveProfiles("local");
        AuthProperties props = new AuthProperties("", "https://www.googleapis.com/oauth2/v3/certs", 30, true, localEnv);
        assertDoesNotThrow(props::validateSafety);
    }
}
