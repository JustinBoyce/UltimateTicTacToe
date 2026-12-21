package com.uttt.utttapi.game.state;

import java.util.List;

import lombok.Data;
import lombok.Setter;

@Data
@Setter
public class State {
    private List<BoardState> history;

    @Override
    public String toString() {
        int size = history == null ? 0 : history.size();
        return "State(historySize=" + size + ")";
    }
}
