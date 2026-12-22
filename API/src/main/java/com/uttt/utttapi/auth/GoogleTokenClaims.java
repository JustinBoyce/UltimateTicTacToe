package com.uttt.utttapi.auth;

public record GoogleTokenClaims(
        String subject,
        String email,
        boolean emailVerified,
        String name,
        String givenName,
        String picture) {
}
