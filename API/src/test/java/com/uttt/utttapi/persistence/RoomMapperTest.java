package com.uttt.utttapi.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.uttt.utttapi.game.ai.AiDifficulty;
import com.uttt.utttapi.room.GameMode;
import com.uttt.utttapi.room.GameResult;
import com.uttt.utttapi.room.RecordStatus;
import com.uttt.utttapi.room.Room;
import com.uttt.utttapi.room.RoomStatus;

class RoomMapperTest {

    private final RoomMapper mapper = new RoomMapper();

    @Test
    void roundTripNewEntityAndRoom() {
        String roomId = "XYZ789";
        UUID xToken = UUID.randomUUID();
        RoomEntity entity = mapper.toNewEntity(roomId, xToken);
        entity.setId(1L);

        Room room = mapper.toRoom(entity);
        assertEquals(roomId, room.getRoomId());
        assertEquals(1L, room.getDbId());
        assertEquals(xToken, room.getPlayerXToken());
        assertEquals(GameMode.PVP, room.getGameMode());
        assertNull(room.getAiDifficulty());
        assertNull(room.getAiRole());
        assertEquals(RoomStatus.WAITING_FOR_PLAYER, room.getStatus());
        assertEquals(1, room.getGame().getState().getHistory().size());
    }

    @Test
    void roundTripNewAiEntityAndRoom() {
        String roomId = "BOT123";
        UUID humanToken = UUID.randomUUID();
        RoomEntity entity = mapper.toNewAiEntity(roomId, humanToken, "O", AiDifficulty.HARD, "X");
        entity.setId(2L);

        Room room = mapper.toRoom(entity);
        assertEquals(roomId, room.getRoomId());
        assertEquals(GameMode.AI, room.getGameMode());
        assertEquals(AiDifficulty.HARD, room.getAiDifficulty());
        assertEquals("X", room.getAiRole());
        assertNull(room.getPlayerXToken());
        assertEquals(humanToken, room.getPlayerOToken());
        assertEquals(RoomStatus.IN_PROGRESS, room.getStatus());
        assertTrue(room.isAiGame());
        assertTrue(room.isFull());
        assertTrue(room.isAiTurn());
    }

    @Test
    void applySoftCloseClearsTokensButPreservesAiMetadata() {
        RoomEntity entity = mapper.toNewAiEntity("ABC123", UUID.randomUUID(), "X", AiDifficulty.MEDIUM, "O");
        mapper.applySoftClose(entity, GameResult.CANCELLED);
        assertEquals(RecordStatus.INACTIVE, entity.getRecordStatus());
        assertEquals(RoomStatus.ENDED, entity.getGameStatus());
        assertEquals(GameResult.CANCELLED, entity.getGameResult());
        assertEquals(GameMode.AI, entity.getGameMode());
        assertEquals(AiDifficulty.MEDIUM, entity.getAiDifficulty());
        assertEquals("O", entity.getAiRole());
        assertNull(entity.getPlayerXToken());
        assertNull(entity.getPlayerOToken());
    }
}
