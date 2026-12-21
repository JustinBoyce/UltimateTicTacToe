package com.uttt.utttapi.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uttt.utttapi.game.UltimateTicTacToe;
import com.uttt.utttapi.game.state.BoardState;
import com.uttt.utttapi.game.state.State;

class GameStateCodecTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void encodesAndDecodesInitialGameCompactly() throws Exception {
        UltimateTicTacToe game = new UltimateTicTacToe();
        PersistedGameState encoded = GameStateCodec.encode(game.getState());

        assertEquals(PersistedGameState.FORMAT_VERSION_COMPACT, encoded.getV());
        assertNull(encoded.getInitial());
        assertNull(encoded.getHistory());
        assertTrue(encoded.getMoves().isEmpty());

        String json = objectMapper.writeValueAsString(encoded);
        assertEquals("{\"v\":2,\"moves\":[]}", json);

        PersistedGameState deserialized = objectMapper.readValue(json, PersistedGameState.class);
        State decoded = GameStateCodec.decode(deserialized);
        assertEquals(game.getState(), decoded);
    }

    @Test
    void encodesAndDecodesMultiMoveGameWithHighCompressionRatio() throws Exception {
        UltimateTicTacToe game = new UltimateTicTacToe();
        int movesPlayed = 0;
        // Play 20 legal moves (including winning small boards and free-choice turns)
        while (movesPlayed < 20) {
            BoardState current = game.getState().getHistory().getLast();
            boolean moved = false;
            int avail = current.getAvailableBoard();
            for (int b = 0; b < 9 && !moved; b++) {
                if (avail != 4 && avail != b) {
                    continue;
                }
                if (current.getBigSquares().get(b) != null) {
                    continue;
                }
                for (int s = 0; s < 9 && !moved; s++) {
                    if (current.getSquares().get(b).get(s) == null) {
                        if (game.makeMove(s, b) != null) {
                            movesPlayed++;
                            moved = true;
                        }
                    }
                }
            }
            assertTrue(moved, "Expected a legal move at ply " + movesPlayed);
        }

        PersistedGameState encoded = GameStateCodec.encode(game.getState());
        assertEquals(PersistedGameState.FORMAT_VERSION_COMPACT, encoded.getV());
        assertNull(encoded.getInitial());
        assertEquals(20, encoded.getMoves().size());

        String compactJson = objectMapper.writeValueAsString(encoded);
        String legacyJson = objectMapper.writeValueAsString(game.getState());
        assertTrue(compactJson.length() < 250,
                "Expected compact JSON < 250 bytes, got " + compactJson.length());
        assertTrue(compactJson.length() * 20 < legacyJson.length(),
                "Expected >20x reduction vs legacy (" + compactJson.length() + " vs " + legacyJson.length() + ")");

        PersistedGameState deserialized = objectMapper.readValue(compactJson, PersistedGameState.class);
        State decoded = GameStateCodec.decode(deserialized);
        assertEquals(game.getState(), decoded);
    }

    @Test
    void encodesAndDecodesPresetAlmostWonStateAndSubsequentMoves() throws Exception {
        UltimateTicTacToe game = new UltimateTicTacToe();
        game.setAlmostWonTestState();
        assertNotNull(game.makeMove(0, 2)); // O wins board 2 and overall game

        PersistedGameState encoded = GameStateCodec.encode(game.getState());
        assertEquals(PersistedGameState.FORMAT_VERSION_COMPACT, encoded.getV());
        assertNotNull(encoded.getInitial());
        assertEquals(1, encoded.getMoves().size());

        String json = objectMapper.writeValueAsString(encoded);
        PersistedGameState deserialized = objectMapper.readValue(json, PersistedGameState.class);
        State decoded = GameStateCodec.decode(deserialized);
        assertEquals(game.getState(), decoded);
    }

    @Test
    void decodesLegacyV1HistoryJsonLosslessly() throws Exception {
        UltimateTicTacToe game = new UltimateTicTacToe();
        game.makeMove(0, 4);
        game.makeMove(4, 0);

        // Simulate existing v1 JSONB row written before compact format
        String legacyJson = objectMapper.writeValueAsString(game.getState());
        PersistedGameState deserialized = objectMapper.readValue(legacyJson, PersistedGameState.class);
        assertNull(deserialized.getV());
        assertNotNull(deserialized.getHistory());

        State decoded = GameStateCodec.decode(deserialized);
        assertEquals(game.getState(), decoded);
        // Verify decoded history lists are mutable so subsequent makeMove calls succeed
        List<BoardState> hist = decoded.getHistory();
        assertEquals(3, hist.size());
        UltimateTicTacToe resumed = new UltimateTicTacToe(decoded);
        assertNotNull(resumed.makeMove(1, 4));
    }

    @Test
    void directGameEncodeMatchesStateEncodeAndDecodeToGameRestoresExactState() throws Exception {
        UltimateTicTacToe game = new UltimateTicTacToe();
        assertNotNull(game.makeMove(0, 4));
        assertNotNull(game.makeMove(3, 0));
        assertNotNull(game.makeMove(4, 3));

        PersistedGameState directEncoded = GameStateCodec.encode(game);
        PersistedGameState stateEncoded = GameStateCodec.encode(game.getState());
        assertEquals(
                objectMapper.writeValueAsString(stateEncoded),
                objectMapper.writeValueAsString(directEncoded));

        UltimateTicTacToe decodedGame = GameStateCodec.decodeToGame(directEncoded);
        assertEquals(game.getHistorySize(), decodedGame.getHistorySize());
        assertEquals(game.isXNext(), decodedGame.isXNext());
        assertTrue(game.snapshotCompactBoard().samePosition(decodedGame.snapshotCompactBoard()));
        assertEquals(game.getState(), decodedGame.getState());
    }
}
