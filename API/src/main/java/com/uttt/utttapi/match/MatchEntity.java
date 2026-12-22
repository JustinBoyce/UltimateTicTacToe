package com.uttt.utttapi.match;

import java.time.Instant;
import java.util.UUID;

import com.uttt.utttapi.game.ai.AiDifficulty;
import com.uttt.utttapi.room.GameMode;
import com.uttt.utttapi.room.GameResult;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "matches")
@Getter
@Setter
public class MatchEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "room_db_id")
    private Long roomDbId;

    @Column(name = "room_code", nullable = false, length = 6)
    private String roomCode;

    @Column(name = "round_number", nullable = false)
    private Integer roundNumber = 1;

    @Enumerated(EnumType.STRING)
    @Column(name = "game_mode", nullable = false, length = 16)
    private GameMode gameMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "ai_difficulty", length = 16)
    private AiDifficulty aiDifficulty;

    @Column(name = "ai_role", length = 1)
    private String aiRole;

    @Column(name = "player_x_user_id")
    private UUID playerXUserId;

    @Column(name = "player_o_user_id")
    private UUID playerOUserId;

    @Column(name = "player_x_name", nullable = false, length = 64)
    private String playerXName;

    @Column(name = "player_o_name", nullable = false, length = 64)
    private String playerOName;

    @Enumerated(EnumType.STRING)
    @Column(name = "result", nullable = false, length = 32)
    private GameResult result;

    @Column(name = "move_count", nullable = false)
    private Integer moveCount;

    @Column(name = "is_debug_modified", nullable = false)
    private boolean debugModified;

    @Column(name = "ended_at", nullable = false)
    private Instant endedAt;
}
