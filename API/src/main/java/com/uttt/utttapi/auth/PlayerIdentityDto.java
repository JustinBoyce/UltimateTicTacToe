package com.uttt.utttapi.auth;

import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class PlayerIdentityDto {
    private String displayName;
    private String avatarUrl;
    @JsonProperty("isGuest")
    private boolean guest;
    @JsonProperty("isAi")
    private boolean ai;

    public static PlayerIdentityDto guest() {
        return new PlayerIdentityDto("Guest", null, true, false);
    }

    public static PlayerIdentityDto ai(String label) {
        return new PlayerIdentityDto(label, null, false, true);
    }

    public static PlayerIdentityDto user(String displayName, String avatarUrl) {
        return new PlayerIdentityDto(displayName, avatarUrl, false, false);
    }
}
