package com.uttt.utttapi.auth;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

public final class DisplayNameValidator {

    public static final int MIN_LENGTH = 2;
    public static final int MAX_LENGTH = 24;
    public static final int MAX_AVATAR_URL_LENGTH = 512;
    public static final String FALLBACK_NAME = "Player";

    private static final Pattern ALLOWED_PATTERN = Pattern.compile("^[\\p{L}\\p{N} _.'-]+$");
    private static final Pattern DISALLOWED_CHARS = Pattern.compile("[^\\p{L}\\p{N} _.'-]");
    private static final Pattern MULTI_SPACE = Pattern.compile(" +");

    private DisplayNameValidator() {
    }

    public static String normalizeAndValidate(String raw) {
        if (raw == null) {
            throw new AuthException("INVALID_DISPLAY_NAME", "Display name is required");
        }
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (Character.isISOControl(c) || c == '\n' || c == '\r' || c == '\t') {
                throw new AuthException("INVALID_DISPLAY_NAME",
                        "Display name may not contain control characters or line breaks");
            }
        }
        String collapsed = MULTI_SPACE.matcher(raw.trim()).replaceAll(" ");
        if (collapsed.length() < MIN_LENGTH || collapsed.length() > MAX_LENGTH) {
            throw new AuthException("INVALID_DISPLAY_NAME",
                    "Display name must be between " + MIN_LENGTH + " and " + MAX_LENGTH + " characters");
        }
        if (!ALLOWED_PATTERN.matcher(collapsed).matches()) {
            throw new AuthException("INVALID_DISPLAY_NAME",
                    "Display name may only contain letters, numbers, spaces, and _ . ' -");
        }
        return collapsed;
    }

    public static String deriveInitialDisplayName(GoogleTokenClaims claims) {
        if (claims == null) {
            return FALLBACK_NAME;
        }
        String candidate = sanitizeCandidate(claims.name());
        if (candidate != null) {
            return candidate;
        }
        candidate = sanitizeCandidate(claims.givenName());
        if (candidate != null) {
            return candidate;
        }
        if (claims.email() != null) {
            int at = claims.email().indexOf('@');
            if (at > 0) {
                candidate = sanitizeCandidate(claims.email().substring(0, at));
                if (candidate != null) {
                    return candidate;
                }
            }
        }
        return FALLBACK_NAME;
    }

    public static String sanitizeAvatarUrl(String rawUrl) {
        if (rawUrl == null) {
            return null;
        }
        String trimmed = rawUrl.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_AVATAR_URL_LENGTH) {
            return null;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (Character.isWhitespace(c) || Character.isISOControl(c)) {
                return null;
            }
        }
        try {
            URI uri = URI.create(trimmed);
            if (!"https".equalsIgnoreCase(uri.getScheme())) {
                return null;
            }
            if (uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
                return null;
            }
            String host = uri.getHost();
            if (host == null || !isAllowedAvatarHost(host)) {
                return null;
            }
            return trimmed;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static boolean isAllowedAvatarHost(String host) {
        String lower = host.toLowerCase(Locale.ROOT);
        return lower.equals("googleusercontent.com")
                || lower.endsWith(".googleusercontent.com")
                || lower.equals("ggpht.com")
                || lower.endsWith(".ggpht.com");
    }

    private static String sanitizeCandidate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String cleaned = DISALLOWED_CHARS.matcher(raw).replaceAll("");
        cleaned = MULTI_SPACE.matcher(cleaned.trim()).replaceAll(" ");
        if (cleaned.length() > MAX_LENGTH) {
            cleaned = cleaned.substring(0, MAX_LENGTH).trim();
        }
        if (cleaned.length() < MIN_LENGTH) {
            return null;
        }
        return ALLOWED_PATTERN.matcher(cleaned).matches() ? cleaned : null;
    }
}
