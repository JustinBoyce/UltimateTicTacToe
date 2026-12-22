package com.uttt.utttapi.match;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.uttt.utttapi.game.ai.AiDifficulty;
import com.uttt.utttapi.room.GameMode;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class MatchHistoryItemDto {
    private long id;
    private String roomCode;
    private GameMode gameMode;
    private AiDifficulty aiDifficulty;
    private String myRole;
    private String opponentName;
    private String opponentAvatarUrl;
    private String outcome; // "WIN" | "LOSS" | "DRAW"
    private int moveCount;
    @JsonProperty("isDebugModified")
    private boolean debugModified;
    private String endedAt;
}
