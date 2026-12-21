package com.uttt.utttapi.messages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.uttt.utttapi.game.CompactBoard;
import com.uttt.utttapi.game.UltimateTicTacToe;
import com.uttt.utttapi.game.state.State;
import com.uttt.utttapi.messages.serverMessages.StateMessage;
import com.uttt.utttapi.persistence.GameStateCodec;
import com.uttt.utttapi.persistence.PersistedGameState;

class StateMessageTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void initialGameSerializesToMinimalV2PayloadWithoutNullEnvelopeFields() throws Exception {
        UltimateTicTacToe game = new UltimateTicTacToe();
        StateMessage msg = StateMessage.fromGame(game);

        String json = objectMapper.writeValueAsString(msg);
        assertEquals("{\"state\":{\"v\":2,\"moves\":[]}}", json);
        assertFalse(json.contains("\"history\""));
        assertFalse(json.contains("\"type\""));
        assertFalse(json.contains("\"room\""));
    }

    @Test
    void thirtyMoveGamePayloadRemainsCompactUnder300Bytes() throws Exception {
        UltimateTicTacToe game = new UltimateTicTacToe();
        int[] legal = new int[81];
        int movesPlayed = 0;

        while (movesPlayed < 30) {
            CompactBoard snap = game.snapshotCompactBoard();
            int count = snap.generateLegalMoves(legal);
            if (count == 0) {
                break;
            }
            // Pick a move that avoids immediately winning a sub-board when possible
            int chosen = legal[0];
            for (int idx = 0; idx < count; idx++) {
                int b = CompactBoard.decodeBoard(legal[idx]);
                int s = CompactBoard.decodeSquare(legal[idx]);
                if (!snap.isSubBoardWin(b, s, snap.xIsNext())) {
                    chosen = legal[idx];
                    break;
                }
            }
            assertTrue(game.applyMove(CompactBoard.decodeSquare(chosen), CompactBoard.decodeBoard(chosen)));
            movesPlayed++;
        }

        assertEquals(30, movesPlayed);
        assertEquals(30, game.getMoveCount());

        StateMessage msg = StateMessage.fromGame(game);
        String json = objectMapper.writeValueAsString(msg);

        assertEquals(PersistedGameState.FORMAT_VERSION_COMPACT, msg.getState().getV());
        assertNull(msg.getState().getInitial());
        assertNull(msg.getState().getHistory());
        assertEquals(30, msg.getState().getMoves().size());
        assertTrue(json.length() < 300,
                "Expected compact v2 StateMessage at move 30 to be < 300 B, got " + json.length() + " B");

        // Verify wire round-trip reconstructs the exact full history
        StateMessage roundTripped = objectMapper.readValue(json, StateMessage.class);
        State decoded = GameStateCodec.decode(roundTripped.getState());
        assertEquals(game.getState(), decoded);
    }

    @Test
    void almostWonPresetSerializesWithCustomInitialAndCompactSubsequentMoves() throws Exception {
        UltimateTicTacToe game = new UltimateTicTacToe();
        game.applyAlmostWonTestState();
        assertTrue(game.applyMove(0, 2)); // O wins board 2 and overall game

        StateMessage msg = StateMessage.fromGame(game);
        assertNotNull(msg.getState().getInitial());
        assertEquals(1, msg.getState().getMoves().size());

        String json = objectMapper.writeValueAsString(msg);
        StateMessage roundTripped = objectMapper.readValue(json, StateMessage.class);
        assertEquals(game.getState(), GameStateCodec.decode(roundTripped.getState()));
    }

    @Test
    void stateAndPersistedGameStateToStringAreCompactSummaries() {
        UltimateTicTacToe game = new UltimateTicTacToe();
        assertTrue(game.applyMove(0, 4));
        assertTrue(game.applyMove(1, 0));

        String stateSummary = game.getState().toString();
        assertEquals("State(historySize=3)", stateSummary);

        String wireSummary = GameStateCodec.encode(game).toString();
        assertEquals("PersistedGameState(v=2, moves=2, hasInitial=false, legacyHistorySize=0)", wireSummary);
    }
}
