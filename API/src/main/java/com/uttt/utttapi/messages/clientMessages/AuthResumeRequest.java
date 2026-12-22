package com.uttt.utttapi.messages.clientMessages;

import lombok.Data;

@Data
public class AuthResumeRequest {
    private String sessionToken;
}
