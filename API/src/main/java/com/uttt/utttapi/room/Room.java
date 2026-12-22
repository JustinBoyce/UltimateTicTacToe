package com.uttt.utttapi.room;

import java.time.Instant;
import java.util.UUID;

import com.corundumstudio.socketio.SocketIOClient;
import com.uttt.utttapi.auth.PlayerIdentityDto;
import com.uttt.utttapi.auth.RoomPlayersDto;
import com.uttt.utttapi.game.UltimateTicTacToe;
import com.uttt.utttapi.game.ai.AiDifficulty;
import com.uttt.utttapi.game.state.State;
import com.uttt.utttapi.match.MatchHistoryService;

import lombok.Data;

@Data
public class Room {
    private Long dbId;
    private Long version;
    private String roomId;
    private SocketIOClient player1;
    private SocketIOClient player2;
    private UltimateTicTacToe game;
    private RoomStatus status;
    private GameResult gameResult;
    private GameMode gameMode = GameMode.PVP;
    private AiDifficulty aiDifficulty;
    private String aiRole;
    private Instant createdAt;
    private Instant lastActivity;
    private Instant disconnectTime;
    private UUID playerXToken;
    private UUID playerOToken;
    private UUID disconnectedPlayerToken;
    private UUID playerXUserId;
    private UUID playerOUserId;
    private String playerXDisplayName;
    private String playerXAvatarUrl;
    private String playerODisplayName;
    private String playerOAvatarUrl;
    private int roundNumber = 1;
    private boolean debugModified;
    private boolean matchRecordedForRound;

    public Room(String roomId) {
        this.roomId = roomId;
        this.status = RoomStatus.WAITING_FOR_PLAYER;
        this.createdAt = Instant.now();
        this.lastActivity = Instant.now();
        this.game = new UltimateTicTacToe();
    }

    public Room(String roomId, Long dbId, State persistedState) {
        this(roomId, dbId, new UltimateTicTacToe(persistedState));
    }

    public Room(String roomId, Long dbId, UltimateTicTacToe game) {
        this.roomId = roomId;
        this.dbId = dbId;
        this.game = game != null ? game : new UltimateTicTacToe();
        this.createdAt = Instant.now();
        this.lastActivity = Instant.now();
    }

    public boolean isAiGame() {
        return gameMode == GameMode.AI;
    }

    public boolean isFull() {
        if (isAiGame()) {
            return true;
        }
        return player1 != null && player2 != null;
    }

    public boolean isAiTurn() {
        if (!isAiGame() || aiRole == null || game == null) {
            return false;
        }
        boolean xIsNext = game.isXNext();
        return "X".equals(aiRole) ? xIsNext : !xIsNext;
    }

    public String getPlayerRole(SocketIOClient client) {
        if (client == null) {
            return null;
        }
        UUID sessionId = client.getSessionId();
        if (player1 != null && player1.getSessionId().equals(sessionId)) {
            return "X";
        } else if (player2 != null && player2.getSessionId().equals(sessionId)) {
            return "O";
        }
        return null;
    }

    public UUID getPlayerTokenForRole(String role) {
        if ("X".equals(role)) {
            return playerXToken;
        }
        if ("O".equals(role)) {
            return playerOToken;
        }
        return null;
    }

    public String getRoleForToken(UUID token) {
        if (token == null) {
            return null;
        }
        if (token.equals(playerXToken)) {
            return "X";
        }
        if (token.equals(playerOToken)) {
            return "O";
        }
        return null;
    }

    public SocketIOClient getOtherPlayer(SocketIOClient client) {
        if (client == null) {
            return null;
        }
        UUID sessionId = client.getSessionId();
        if (player1 != null && player1.getSessionId().equals(sessionId)) {
            return player2;
        } else if (player2 != null && player2.getSessionId().equals(sessionId)) {
            return player1;
        }
        return null;
    }

    public boolean containsPlayer(SocketIOClient client) {
        if (client == null) {
            return false;
        }
        UUID sessionId = client.getSessionId();
        if (player1 != null && player1.getSessionId().equals(sessionId)) {
            return true;
        }
        if (player2 != null && player2.getSessionId().equals(sessionId)) {
            return true;
        }
        return false;
    }

    public void updateActivity() {
        this.lastActivity = Instant.now();
    }

    public UUID getUserIdForRole(String role) {
        if ("X".equals(role)) {
            return playerXUserId;
        }
        if ("O".equals(role)) {
            return playerOUserId;
        }
        return null;
    }

    public String getDisplayNameForRole(String role) {
        if (isAiGame() && role != null && role.equals(aiRole)) {
            return MatchHistoryService.formatAiDisplayName(aiDifficulty);
        }
        if ("X".equals(role)) {
            return playerXDisplayName != null && !playerXDisplayName.isBlank() ? playerXDisplayName : "Guest";
        }
        if ("O".equals(role)) {
            return playerODisplayName != null && !playerODisplayName.isBlank() ? playerODisplayName : "Guest";
        }
        return "Guest";
    }

    public String getAvatarUrlForRole(String role) {
        if (isAiGame() && role != null && role.equals(aiRole)) {
            return null;
        }
        if ("X".equals(role)) {
            return playerXAvatarUrl;
        }
        if ("O".equals(role)) {
            return playerOAvatarUrl;
        }
        return null;
    }

    public RoomPlayersDto buildRoomPlayers() {
        return new RoomPlayersDto(buildIdentityForRole("X"), buildIdentityForRole("O"));
    }

    private PlayerIdentityDto buildIdentityForRole(String role) {
        if (isAiGame() && role.equals(aiRole)) {
            return PlayerIdentityDto.ai(MatchHistoryService.formatAiDisplayName(aiDifficulty));
        }
        UUID userId = "X".equals(role) ? playerXUserId : playerOUserId;
        if (userId != null) {
            String name = "X".equals(role) ? playerXDisplayName : playerODisplayName;
            String avatar = "X".equals(role) ? playerXAvatarUrl : playerOAvatarUrl;
            return PlayerIdentityDto.user(
                    name != null && !name.isBlank() ? name : "Player",
                    avatar);
        }
        boolean seatOccupied = "X".equals(role)
                ? (playerXToken != null || player1 != null)
                : (playerOToken != null || player2 != null);
        return seatOccupied ? PlayerIdentityDto.guest() : null;
    }
}
