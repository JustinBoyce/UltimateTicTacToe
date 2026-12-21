package com.uttt.utttapi.persistence;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.uttt.utttapi.game.UltimateTicTacToe;
import com.uttt.utttapi.game.ai.AiDifficulty;
import com.uttt.utttapi.room.GameMode;
import com.uttt.utttapi.room.GameResult;
import com.uttt.utttapi.room.RecordStatus;
import com.uttt.utttapi.room.Room;
import com.uttt.utttapi.room.RoomStatus;

@Component
public class RoomMapper {

    public RoomEntity toNewEntity(String roomId, UUID playerXToken) {
        RoomEntity entity = new RoomEntity();
        entity.setRoomId(roomId);
        entity.setRecordStatus(RecordStatus.ACTIVE);
        entity.setGameStatus(RoomStatus.WAITING_FOR_PLAYER);
        entity.setGameResult(null);
        entity.setGameMode(GameMode.PVP);
        entity.setAiDifficulty(null);
        entity.setAiRole(null);
        entity.setGameState(GameStateCodec.encode(new UltimateTicTacToe().getState()));
        entity.setPlayerXToken(playerXToken);
        entity.setPlayerOToken(null);
        entity.setDisconnectedPlayerToken(null);
        entity.setDisconnectAt(null);
        Instant now = Instant.now();
        entity.setCreatedAt(now);
        entity.setLastActivity(now);
        entity.setClosedAt(null);
        return entity;
    }

    public RoomEntity toNewAiEntity(
            String roomId,
            UUID humanToken,
            String humanRole,
            AiDifficulty aiDifficulty,
            String aiRole) {
        RoomEntity entity = new RoomEntity();
        entity.setRoomId(roomId);
        entity.setRecordStatus(RecordStatus.ACTIVE);
        entity.setGameStatus(RoomStatus.IN_PROGRESS);
        entity.setGameResult(null);
        entity.setGameMode(GameMode.AI);
        entity.setAiDifficulty(aiDifficulty);
        entity.setAiRole(aiRole);
        entity.setGameState(GameStateCodec.encode(new UltimateTicTacToe().getState()));
        entity.setPlayerXToken("X".equals(humanRole) ? humanToken : null);
        entity.setPlayerOToken("O".equals(humanRole) ? humanToken : null);
        entity.setDisconnectedPlayerToken(null);
        entity.setDisconnectAt(null);
        Instant now = Instant.now();
        entity.setCreatedAt(now);
        entity.setLastActivity(now);
        entity.setClosedAt(null);
        return entity;
    }

    public void syncToEntity(Room room, RoomEntity entity) {
        entity.setGameStatus(room.getStatus());
        entity.setGameResult(room.getGameResult());
        entity.setGameMode(room.getGameMode() != null ? room.getGameMode() : GameMode.PVP);
        entity.setAiDifficulty(room.getAiDifficulty());
        entity.setAiRole(room.getAiRole());
        entity.setGameState(GameStateCodec.encode(room.getGame().getState()));
        entity.setPlayerXToken(room.getPlayerXToken());
        entity.setPlayerOToken(room.getPlayerOToken());
        entity.setDisconnectedPlayerToken(room.getDisconnectedPlayerToken());
        entity.setDisconnectAt(room.getDisconnectTime());
        entity.setLastActivity(room.getLastActivity() != null ? room.getLastActivity() : Instant.now());
    }

    public Room toRoom(RoomEntity entity) {
        Room room = new Room(entity.getRoomId(), entity.getId(), GameStateCodec.decode(entity.getGameState()));
        room.setVersion(entity.getVersion());
        room.setStatus(entity.getGameStatus() != null ? entity.getGameStatus() : RoomStatus.WAITING_FOR_PLAYER);
        room.setGameResult(entity.getGameResult());
        room.setGameMode(entity.getGameMode() != null ? entity.getGameMode() : GameMode.PVP);
        room.setAiDifficulty(entity.getAiDifficulty());
        room.setAiRole(entity.getAiRole());
        room.setPlayerXToken(entity.getPlayerXToken());
        room.setPlayerOToken(entity.getPlayerOToken());
        room.setDisconnectedPlayerToken(entity.getDisconnectedPlayerToken());
        room.setDisconnectTime(entity.getDisconnectAt());
        room.setCreatedAt(entity.getCreatedAt());
        room.setLastActivity(entity.getLastActivity());
        return room;
    }

    public void applySoftClose(RoomEntity entity, GameResult gameResult) {
        entity.setRecordStatus(RecordStatus.INACTIVE);
        entity.setGameStatus(RoomStatus.ENDED);
        entity.setGameResult(gameResult);
        entity.setPlayerXToken(null);
        entity.setPlayerOToken(null);
        entity.setDisconnectedPlayerToken(null);
        entity.setDisconnectAt(null);
        entity.setClosedAt(Instant.now());
    }
}
