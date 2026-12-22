package com.uttt.utttapi.messages.clientMessages;

import lombok.Data;

@Data
public class AuthDevLoginRequest {
    private String subject;
    private String displayName;
    private String email;
    private String avatarUrl;
}
