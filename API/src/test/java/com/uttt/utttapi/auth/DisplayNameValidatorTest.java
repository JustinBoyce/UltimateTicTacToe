package com.uttt.utttapi.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class DisplayNameValidatorTest {

    @Test
    void normalizesAndValidatesValidDisplayNames() {
        assertEquals("Alice Smith", DisplayNameValidator.normalizeAndValidate("  Alice   Smith  "));
        assertEquals("José O'Brien-99", DisplayNameValidator.normalizeAndValidate("José O'Brien-99"));
        assertEquals("ab", DisplayNameValidator.normalizeAndValidate("ab"));
        assertEquals("A_Player.1", DisplayNameValidator.normalizeAndValidate("A_Player.1"));
    }

    @Test
    void rejectsInvalidDisplayNames() {
        assertThrows(AuthException.class, () -> DisplayNameValidator.normalizeAndValidate(null));
        assertThrows(AuthException.class, () -> DisplayNameValidator.normalizeAndValidate("   "));
        assertThrows(AuthException.class, () -> DisplayNameValidator.normalizeAndValidate("A"));
        assertThrows(AuthException.class, () -> DisplayNameValidator.normalizeAndValidate("A".repeat(25)));
        assertThrows(AuthException.class, () -> DisplayNameValidator.normalizeAndValidate("<script>alert(1)</script>"));
        assertThrows(AuthException.class, () -> DisplayNameValidator.normalizeAndValidate("Bad\nName"));
    }

    @Test
    void derivesInitialDisplayNameWithCleanFallbacks() {
        assertEquals("Justin Boyce", DisplayNameValidator.deriveInitialDisplayName(
                new GoogleTokenClaims("s1", "j@example.com", true, "Justin Boyce", "Justin", null)));
        assertEquals("justin_99", DisplayNameValidator.deriveInitialDisplayName(
                new GoogleTokenClaims("s2", "justin_99@example.com", true, "!", null, null)));
        assertEquals("Player", DisplayNameValidator.deriveInitialDisplayName(
                new GoogleTokenClaims("s3", "@example.com", true, "", "", null)));
        assertEquals(24, DisplayNameValidator.deriveInitialDisplayName(
                new GoogleTokenClaims("s4", null, false, "SuperLongGoogleDisplayNameExceedingLimit", null, null)).length());
    }

    @Test
    void sanitizesAvatarUrls() {
        assertEquals("https://lh3.googleusercontent.com/pic.png",
                DisplayNameValidator.sanitizeAvatarUrl("  https://lh3.googleusercontent.com/pic.png "));
        assertEquals("https://yt3.ggpht.com/avatar.png",
                DisplayNameValidator.sanitizeAvatarUrl("https://yt3.ggpht.com/avatar.png"));
        assertNull(DisplayNameValidator.sanitizeAvatarUrl("http://insecure.example.com/pic.png"));
        assertNull(DisplayNameValidator.sanitizeAvatarUrl("javascript:alert(1)"));
        assertNull(DisplayNameValidator.sanitizeAvatarUrl("https://example.com/has space.png"));
        assertNull(DisplayNameValidator.sanitizeAvatarUrl("https://evil.example.com/tracker.png"));
        assertNull(DisplayNameValidator.sanitizeAvatarUrl("https://googleusercontent.com.evil.com/pic.png"));
        assertNull(DisplayNameValidator.sanitizeAvatarUrl("https://user:pass@lh3.googleusercontent.com/pic.png"));
        assertNull(DisplayNameValidator.sanitizeAvatarUrl("https://lh3.googleusercontent.com/" + "a".repeat(512)));
    }
}
