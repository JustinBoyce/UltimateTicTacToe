package com.uttt.utttapi.auth;

import java.util.UUID;

public record AuthenticatedSocketUser(
        UUID userId,
        UUID authSessionId,
        String displayName,
        String avatarUrl) {

    public AuthenticatedSocketUser withDisplayName(String newDisplayName) {
        return new AuthenticatedSocketUser(userId, authSessionId, newDisplayName, avatarUrl);
    }

    public PlayerIdentityDto toPlayerIdentity() {
        return PlayerIdentityDto.user(displayName, avatarUrl);
    }
}
