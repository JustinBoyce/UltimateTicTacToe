package com.uttt.utttapi.game.ai;

public enum AiDifficulty {
    EASY,
    MEDIUM,
    HARD;

    public static AiDifficulty fromString(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return AiDifficulty.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
