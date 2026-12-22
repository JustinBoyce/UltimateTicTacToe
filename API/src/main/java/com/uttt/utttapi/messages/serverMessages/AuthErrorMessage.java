package com.uttt.utttapi.messages.serverMessages;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AuthErrorMessage {
    private String code;
    private String message;
}
