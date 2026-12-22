package com.uttt.utttapi.auth;

public interface GoogleIdTokenVerifier {

    default GoogleTokenClaims verify(String idToken) {
        return verify(idToken, null);
    }

    GoogleTokenClaims verify(String idToken, String expectedNonce);
}
