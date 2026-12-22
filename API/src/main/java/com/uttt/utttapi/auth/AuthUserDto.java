package com.uttt.utttapi.auth;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AuthUserDto {
    private String id;
    private String displayName;
    private String avatarUrl;
    private String email;
    private String createdAt;

    public static AuthUserDto fromEntity(UserEntity entity) {
        if (entity == null) {
            return null;
        }
        return new AuthUserDto(
                entity.getId() != null ? entity.getId().toString() : null,
                entity.getDisplayName(),
                entity.getAvatarUrl(),
                entity.getEmail(),
                entity.getCreatedAt() != null ? entity.getCreatedAt().toString() : null);
    }
}
