package com.uttt.utttapi.messages;

import com.fasterxml.jackson.annotation.JsonInclude;

import lombok.Data;

@Data
public class Message {
    // TODO: We should probably refactor to remove the redundancy from MessageType and message fields
    private MessageType type;
    private String message;
    private String room;
    private String playerToken;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String senderName;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String senderRole;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String senderAvatarUrl;

    public Message() {
    }

    public Message(MessageType type, String message) {
        this.type = type;
        this.message = message;
    }

    public Message(MessageType type, String message, String room, String senderName, String senderRole, String senderAvatarUrl) {
        this.type = type;
        this.message = message;
        this.room = room;
        this.senderName = senderName;
        this.senderRole = senderRole;
        this.senderAvatarUrl = senderAvatarUrl;
    }
}
