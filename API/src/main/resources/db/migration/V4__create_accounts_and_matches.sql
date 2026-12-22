-- User accounts, provider identities, revocable sessions, room linking, and immutable match history

CREATE TABLE users (
    id            UUID PRIMARY KEY,
    display_name  VARCHAR(32) NOT NULL,
    avatar_url    VARCHAR(512),
    email         VARCHAR(320),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_login_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE user_identities (
    id               BIGSERIAL PRIMARY KEY,
    user_id          UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    provider         VARCHAR(32) NOT NULL,
    provider_subject VARCHAR(255) NOT NULL,
    provider_email   VARCHAR(320),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_user_identities_provider CHECK (provider IN ('GOOGLE')),
    CONSTRAINT uq_user_identities_provider_sub UNIQUE (provider, provider_subject)
);

CREATE INDEX idx_user_identities_user_id ON user_identities (user_id);

CREATE TABLE user_sessions (
    id           UUID PRIMARY KEY,
    user_id      UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash   VARCHAR(64) NOT NULL UNIQUE,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_used_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at   TIMESTAMPTZ NOT NULL,
    revoked_at   TIMESTAMPTZ
);

CREATE INDEX idx_user_sessions_user_id ON user_sessions (user_id);
CREATE INDEX idx_user_sessions_expires_at ON user_sessions (expires_at);

ALTER TABLE rooms
    ADD COLUMN player_x_user_id  UUID REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN player_o_user_id  UUID REFERENCES users(id) ON DELETE SET NULL,
    ADD COLUMN round_number      INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN is_debug_modified BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE matches (
    id                BIGSERIAL PRIMARY KEY,
    room_db_id        BIGINT REFERENCES rooms(id) ON DELETE SET NULL,
    room_code         VARCHAR(6) NOT NULL,
    round_number      INTEGER NOT NULL DEFAULT 1,
    game_mode         VARCHAR(16) NOT NULL,
    ai_difficulty     VARCHAR(16),
    ai_role           VARCHAR(1),
    player_x_user_id  UUID REFERENCES users(id) ON DELETE SET NULL,
    player_o_user_id  UUID REFERENCES users(id) ON DELETE SET NULL,
    player_x_name     VARCHAR(64) NOT NULL,
    player_o_name     VARCHAR(64) NOT NULL,
    result            VARCHAR(32) NOT NULL,
    move_count        INTEGER NOT NULL,
    is_debug_modified BOOLEAN NOT NULL DEFAULT FALSE,
    ended_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_matches_game_mode CHECK (game_mode IN ('PVP', 'AI')),
    CONSTRAINT chk_matches_ai_difficulty CHECK (
        ai_difficulty IS NULL OR ai_difficulty IN ('EASY', 'MEDIUM', 'HARD')
    ),
    CONSTRAINT chk_matches_ai_role CHECK (
        ai_role IS NULL OR ai_role IN ('X', 'O')
    ),
    CONSTRAINT chk_matches_result CHECK (result IN ('X_WIN', 'O_WIN', 'DRAW'))
);

CREATE UNIQUE INDEX uq_matches_room_round
    ON matches (room_db_id, round_number)
    WHERE room_db_id IS NOT NULL;

CREATE INDEX idx_matches_player_x_ended
    ON matches (player_x_user_id, ended_at DESC)
    WHERE player_x_user_id IS NOT NULL;

CREATE INDEX idx_matches_player_o_ended
    ON matches (player_o_user_id, ended_at DESC)
    WHERE player_o_user_id IS NOT NULL;

-- Defense-in-depth: block unintended Supabase Data API access; table owner / BYPASSRLS roles are unaffected
ALTER TABLE users ENABLE ROW LEVEL SECURITY;
ALTER TABLE user_identities ENABLE ROW LEVEL SECURITY;
ALTER TABLE user_sessions ENABLE ROW LEVEL SECURITY;
ALTER TABLE matches ENABLE ROW LEVEL SECURITY;
