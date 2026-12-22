package com.uttt.utttapi.messages.serverMessages;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.uttt.utttapi.auth.AuthUserDto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class AuthStateMessage {
    private boolean authenticated;
    private AuthUserDto user;
    private String sessionToken;
    private String reason;
    private boolean googleConfigured;
    private String googleNonce;

    public static AuthStateMessage signedIn(AuthUserDto user, String sessionToken, boolean googleConfigured) {
        return new AuthStateMessage(true, user, sessionToken, "SIGNED_IN", googleConfigured, null);
    }

    public static AuthStateMessage restored(AuthUserDto user, boolean googleConfigured) {
        return new AuthStateMessage(true, user, null, "RESTORED", googleConfigured, null);
    }

    public static AuthStateMessage profileUpdated(AuthUserDto user, boolean googleConfigured) {
        return new AuthStateMessage(true, user, null, "PROFILE_UPDATED", googleConfigured, null);
    }

    public static AuthStateMessage signedOut(boolean googleConfigured) {
        return signedOut(googleConfigured, null);
    }

    public static AuthStateMessage signedOut(boolean googleConfigured, String googleNonce) {
        return new AuthStateMessage(false, null, null, "SIGNED_OUT", googleConfigured, googleNonce);
    }

    public static AuthStateMessage sessionExpired(boolean googleConfigured) {
        return sessionExpired(googleConfigured, null);
    }

    public static AuthStateMessage sessionExpired(boolean googleConfigured, String googleNonce) {
        return new AuthStateMessage(false, null, null, "SESSION_EXPIRED", googleConfigured, googleNonce);
    }

    public static AuthStateMessage guest(boolean googleConfigured) {
        return guest(googleConfigured, null);
    }

    public static AuthStateMessage guest(boolean googleConfigured, String googleNonce) {
        return new AuthStateMessage(false, null, null, null, googleConfigured, googleNonce);
    }
}
