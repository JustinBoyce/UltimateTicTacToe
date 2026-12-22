package com.uttt.utttapi.messages.serverMessages;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.uttt.utttapi.auth.RoomPlayersDto;
import com.uttt.utttapi.game.ai.AiDifficulty;
import com.uttt.utttapi.messages.Message;
import com.uttt.utttapi.messages.MessageType;
import com.uttt.utttapi.room.GameMode;
import com.uttt.utttapi.room.RoomStatus;

import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = false)
public class RoomMessage extends Message {
    private String playerRole; // "X" or "O"
    private RoomStatus roomStatus;
    private String playerToken;
    private GameMode gameMode;
    private AiDifficulty aiDifficulty;
    private String aiRole;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private RoomPlayersDto players;

    public RoomMessage() {
        super();
    }

    public RoomMessage(MessageType type, String message, String roomId, String playerRole, RoomStatus roomStatus) {
        this(type, message, roomId, playerRole, roomStatus, null, null, null, null, null);
    }

    public RoomMessage(MessageType type, String message, String roomId, String playerRole,
            RoomStatus roomStatus, String playerToken) {
        this(type, message, roomId, playerRole, roomStatus, playerToken, null, null, null, null);
    }

    public RoomMessage(MessageType type, String message, String roomId, String playerRole,
            RoomStatus roomStatus, String playerToken,
            GameMode gameMode, AiDifficulty aiDifficulty, String aiRole) {
        this(type, message, roomId, playerRole, roomStatus, playerToken, gameMode, aiDifficulty, aiRole, null);
    }

    public RoomMessage(MessageType type, String message, String roomId, String playerRole,
            RoomStatus roomStatus, String playerToken,
            GameMode gameMode, AiDifficulty aiDifficulty, String aiRole,
            RoomPlayersDto players) {
        super(type, message);
        this.setRoom(roomId);
        this.playerRole = playerRole;
        this.roomStatus = roomStatus;
        this.playerToken = playerToken;
        this.gameMode = gameMode;
        this.aiDifficulty = aiDifficulty;
        this.aiRole = aiRole;
        this.players = players;
    }
}


