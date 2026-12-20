ALTER TABLE rooms
    ADD COLUMN game_mode     VARCHAR(16) NOT NULL DEFAULT 'PVP',
    ADD COLUMN ai_difficulty VARCHAR(16),
    ADD COLUMN ai_role       VARCHAR(1),
    ADD CONSTRAINT chk_game_mode CHECK (game_mode IN ('PVP', 'AI')),
    ADD CONSTRAINT chk_ai_difficulty CHECK (
        ai_difficulty IS NULL OR ai_difficulty IN ('EASY', 'MEDIUM', 'HARD')
    ),
    ADD CONSTRAINT chk_ai_role CHECK (
        ai_role IS NULL OR ai_role IN ('X', 'O')
    ),
    ADD CONSTRAINT chk_ai_fields_consistency CHECK (
        (game_mode = 'PVP' AND ai_difficulty IS NULL AND ai_role IS NULL)
        OR (game_mode = 'AI' AND ai_difficulty IS NOT NULL AND ai_role IS NOT NULL)
    );
