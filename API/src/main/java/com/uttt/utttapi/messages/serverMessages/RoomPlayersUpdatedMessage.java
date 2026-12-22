package com.uttt.utttapi.messages.serverMessages;

import com.uttt.utttapi.auth.RoomPlayersDto;
import com.uttt.utttapi.messages.MessageType;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class RoomPlayersUpdatedMessage {
    private MessageType type;
    private String room;
    private RoomPlayersDto players;
}
