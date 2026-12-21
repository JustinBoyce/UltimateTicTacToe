package com.uttt.utttapi.messages.serverMessages;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.uttt.utttapi.game.UltimateTicTacToe;
import com.uttt.utttapi.messages.Message;
import com.uttt.utttapi.persistence.GameStateCodec;
import com.uttt.utttapi.persistence.PersistedGameState;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class StateMessage extends Message {
    private PersistedGameState state;

    public static StateMessage fromGame(UltimateTicTacToe game) {
        return new StateMessage(GameStateCodec.encode(game));
    }
}
