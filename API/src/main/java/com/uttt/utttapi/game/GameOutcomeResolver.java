package com.uttt.utttapi.game;

import java.util.Optional;

import com.uttt.utttapi.game.state.BoardState;
import com.uttt.utttapi.game.state.State;
import com.uttt.utttapi.room.GameResult;

public final class GameOutcomeResolver {

    private GameOutcomeResolver() {
    }

    public static Optional<GameResult> resolveOutcome(UltimateTicTacToe game) {
        return game == null ? Optional.empty() : game.resolveOutcome();
    }

    public static Optional<GameResult> resolveOutcome(State state) {
        if (state == null || state.getHistory() == null || state.getHistory().isEmpty()) {
            return Optional.empty();
        }
        BoardState board = state.getHistory().getLast();
        if (board == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(CompactBoard.resolveMetaOutcome(board.getBigSquares()));
    }
}
