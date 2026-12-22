package com.uttt.utttapi.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.corundumstudio.socketio.SocketIOClient;
import com.corundumstudio.socketio.SocketIOServer;
import com.uttt.utttapi.config.DebugProperties;
import com.uttt.utttapi.game.UltimateTicTacToe;
import com.uttt.utttapi.messages.Message;
import com.uttt.utttapi.messages.MessageType;
import com.uttt.utttapi.messages.serverMessages.StateMessage;
import com.uttt.utttapi.room.Room;
import com.uttt.utttapi.room.RoomIdGenerator;
import com.uttt.utttapi.room.RoomStatus;

import lombok.extern.slf4j.Slf4j;

// TODO: Refactor SocketService and SocketListener to have distinct purposes
@Service
@Slf4j
public class SocketService {

    public static final int MAX_CHAT_MESSAGE_LENGTH = 500;

    private final RoomService roomService;
    private final SocketIOServer server;
    private final boolean almostWonEnabled;

    public SocketService(RoomService roomService, SocketIOServer server) {
        this(roomService, server, true);
    }

    @Autowired
    public SocketService(RoomService roomService, SocketIOServer server, DebugProperties debugProperties) {
        this(roomService, server, debugProperties != null && debugProperties.isAlmostWonEnabled());
    }

    SocketService(RoomService roomService, SocketIOServer server, boolean almostWonEnabled) {
        this.roomService = roomService;
        this.server = server;
        this.almostWonEnabled = almostWonEnabled;
    }

    public void sendMessage(String room, String eventName, SocketIOClient senderClient, String message) {
        String roomId = RoomIdGenerator.normalize(room);
        if (roomId == null || roomId.isEmpty()) {
            log.warn("Chat message sent with missing room ID from session {}", senderClient.getSessionId());
            senderClient.sendEvent("error", new Message(MessageType.SERVER, "Room does not exist"));
            return;
        }

        if (message == null || message.isBlank()) {
            senderClient.sendEvent("error", new Message(MessageType.SERVER, "Chat message cannot be empty"));
            return;
        }
        String trimmedMessage = message.trim();
        if (trimmedMessage.length() > MAX_CHAT_MESSAGE_LENGTH) {
            log.warn("Rejected oversized chat message ({} chars) in room {} from session {}",
                    trimmedMessage.length(), roomId, senderClient.getSessionId());
            senderClient.sendEvent("error", new Message(MessageType.SERVER,
                    "Chat message cannot exceed " + MAX_CHAT_MESSAGE_LENGTH + " characters"));
            return;
        }
        for (int idx = 0; idx < trimmedMessage.length(); idx++) {
            if (Character.isISOControl(trimmedMessage.charAt(idx))) {
                senderClient.sendEvent("error", new Message(MessageType.SERVER,
                        "Chat message contains invalid control characters"));
                return;
            }
        }

        Room roomObj = roomService.getRoom(roomId);
        if (roomObj == null) {
            log.warn("Chat message sent to non-existent room {} from session {}", roomId, senderClient.getSessionId());
            senderClient.sendEvent("error", new Message(MessageType.SERVER, "Room does not exist"));
            return;
        }

        String senderRole = roomObj.getPlayerRole(senderClient);
        if (senderRole == null) {
            log.warn("Unauthorized chat message attempt in room {} from non-member session {}",
                    roomId, senderClient.getSessionId());
            senderClient.sendEvent("error", new Message(MessageType.SERVER, "You are not in this room"));
            return;
        }

        String senderName = roomObj.getDisplayNameForRole(senderRole);
        String senderAvatarUrl = roomObj.getAvatarUrlForRole(senderRole);

        int recipients = 0;
        for (SocketIOClient client : server.getRoomOperations(roomId).getClients()) {
            if (!client.getSessionId().equals(senderClient.getSessionId())) {
                client.sendEvent(eventName,
                        new Message(MessageType.SERVER, trimmedMessage, roomId, senderName, senderRole, senderAvatarUrl));
                recipients++;
            }
        }
        log.debug("Relayed chat event {} in room {} from session {} to {} recipient(s)",
                eventName, roomId, senderClient.getSessionId(), recipients);
    }

    public void moveMade(String room, String eventName, SocketIOClient senderClient, int i, int j) {
        String roomId = RoomIdGenerator.normalize(room);
        log.debug("Move received: square={}, board={} in room {}", i, j, roomId);

        if (roomId == null || roomId.isEmpty()) {
            log.warn("Move made with missing room ID");
            senderClient.sendEvent("error", new Message(MessageType.SERVER, "Room does not exist"));
            return;
        }

        Object lock = roomService.getRoomLock(roomId);
        synchronized (lock) {
            // Validate room exists
            Room roomObj = roomService.getRoom(roomId);
            if (roomObj == null) {
                log.warn("Room {} does not exist", roomId);
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Room does not exist"));
                return;
            }

            if (!isPlayerInRoom(roomObj, senderClient)) {
                log.warn("Player {} is not in room {}", senderClient.getSessionId(), roomId);
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "You are not in this room"));
                return;
            }

            if (!isActivePlay(roomObj)) {
                log.warn("Room {} is not in active play. Status: {}", roomId, roomObj.getStatus());
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Game is not in progress"));
                return;
            }

            UltimateTicTacToe game = roomService.getGame(roomId);
            if (game == null) {
                log.error("Game instance not found for room {}", roomId);
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Game instance not found"));
                return;
            }

            String playerRole = roomObj.getPlayerRole(senderClient);
            boolean isPlayerX = "X".equals(playerRole);

            // Check if it's the correct player's turn
            if (game.isXNext() != isPlayerX) {
                log.warn("Not {}'s turn in room {}", playerRole, roomId);
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Not your turn"));
                return;
            }

            // Call game logic
            if (!game.applyMove(i, j)) {
                log.warn("Invalid move: {} {} in room {}", i, j, roomId);
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Invalid move"));
                return;
            }

            try {
                roomService.saveRoom(roomObj);
            } catch (Exception ex) {
                game.undoLastMove();
                roomObj.setGameResult(null);
                roomObj.setStatus(RoomStatus.IN_PROGRESS);
                log.error("Failed to persist move {} {} in room {}; rolled back in-memory state",
                        i, j, roomId, ex);
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Failed to save move"));
                return;
            }

            log.info("Move applied in room {}: player={}, square={}, board={}, moveCount={}, nextBoard={}, xIsNext={}",
                    roomId, playerRole, i, j, game.getMoveCount(), game.getAvailableBoard(), game.isXNext());

            // Send compact state update to every client in the room
            StateMessage stateMessage = StateMessage.fromGame(game);
            for (SocketIOClient client : server.getRoomOperations(roomId).getClients()) {
                client.sendEvent("state_update", stateMessage);
            }

            roomService.maybeScheduleAiTurn(roomObj);
        }
    }

    public void resetBoard(String room, String eventName, SocketIOClient senderClient) {
        String roomId = RoomIdGenerator.normalize(room);
        log.info("Resetting board in room {}", roomId);

        if (roomId == null || roomId.isEmpty()) {
            log.warn("Reset board requested with missing room ID");
            senderClient.sendEvent("error", new Message(MessageType.SERVER, "Room does not exist"));
            return;
        }

        Object lock = roomService.getRoomLock(roomId);
        synchronized (lock) {
            // Validate room exists
            Room roomObj = roomService.getRoom(roomId);
            if (roomObj == null) {
                log.warn("Room {} does not exist", roomId);
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Room does not exist"));
                return;
            }

            if (!isPlayerInRoom(roomObj, senderClient)) {
                log.warn("Player {} is not in room {}", senderClient.getSessionId(), roomId);
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "You are not in this room"));
                return;
            }

            roomService.resetGameState(roomObj);
            UltimateTicTacToe game = roomObj.getGame();
            log.info("Board reset in room {}: moveCount={}, nextBoard={}, xIsNext={}",
                    roomId, game.getMoveCount(), game.getAvailableBoard(), game.isXNext());

            // Send compact state update to every client in the room
            StateMessage stateMessage = StateMessage.fromGame(game);
            for (SocketIOClient client : server.getRoomOperations(roomId).getClients()) {
                client.sendEvent("state_update", stateMessage);
            }

            roomService.maybeScheduleAiTurn(roomObj);
        }
    }

    public void setAlmostWon(String room, SocketIOClient senderClient) {
        if (!almostWonEnabled) {
            log.warn("Rejected set_almost_won from session {} because debug test state is disabled",
                    senderClient.getSessionId());
            senderClient.sendEvent("error", new Message(MessageType.SERVER, "Debug test state is disabled"));
            return;
        }

        String roomId = RoomIdGenerator.normalize(room);
        log.info("Setting almost won test state in room {}", roomId);

        if (roomId == null || roomId.isEmpty()) {
            log.warn("Set almost won requested with missing room ID");
            senderClient.sendEvent("error", new Message(MessageType.SERVER, "Room does not exist"));
            return;
        }

        Object lock = roomService.getRoomLock(roomId);
        synchronized (lock) {
            Room roomObj = roomService.getRoom(roomId);
            if (roomObj == null) {
                log.warn("Room {} does not exist", roomId);
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Room does not exist"));
                return;
            }

            if (!isPlayerInRoom(roomObj, senderClient)) {
                log.warn("Player {} is not in room {}", senderClient.getSessionId(), roomId);
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "You are not in this room"));
                return;
            }

            if (!isActivePlay(roomObj)) {
                log.warn("Room {} is not in active play. Status: {}", roomId, roomObj.getStatus());
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Game is not in progress"));
                return;
            }

            UltimateTicTacToe game = roomObj.getGame();
            if (game == null) {
                log.error("Game instance not found for room {}", roomId);
                senderClient.sendEvent("error", new Message(MessageType.SERVER, "Game instance not found"));
                return;
            }

            roomService.cancelPendingAiMove(roomId);
            roomObj.setDebugModified(true);
            game.applyAlmostWonTestState();
            roomService.saveRoom(roomObj);
            log.info("Applied almost-won test state in room {}", roomId);

            StateMessage stateMessage = StateMessage.fromGame(game);
            for (SocketIOClient client : server.getRoomOperations(roomId).getClients()) {
                client.sendEvent("state_update", stateMessage);
            }

            roomService.maybeScheduleAiTurn(roomObj);
        }
    }

    private static boolean isActivePlay(Room room) {
        return room.getStatus() == RoomStatus.IN_PROGRESS && room.getGameResult() == null;
    }

    private boolean isPlayerInRoom(Room room, SocketIOClient client) {
        if (room.containsPlayer(client)) {
            return true;
        }
        return roomService.isSessionInRoom(room.getRoomId(), client.getSessionId());
    }
}