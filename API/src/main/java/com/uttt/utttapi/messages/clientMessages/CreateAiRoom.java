package com.uttt.utttapi.messages.clientMessages;

import com.uttt.utttapi.messages.Message;

import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = false)
public class CreateAiRoom extends Message {
    private String difficulty;
    private String preferredRole;
}
