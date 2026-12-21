-- Drop unused duplicate index (active room lookups use uq_rooms_active_room_id)
DROP INDEX IF EXISTS idx_rooms_room_id;

-- Drop low-cardinality index duplicating partial index predicates and inhibiting HOT updates
DROP INDEX IF EXISTS idx_rooms_record_status;

-- Reserve 20% heap page free space so in-game move UPDATEs stay HOT (same page, no index churn)
ALTER TABLE rooms SET (fillfactor = 80);

-- Prefer faster LZ4 TOAST compression over pglz when supported by the PostgreSQL build
DO $$
BEGIN
    ALTER TABLE rooms ALTER COLUMN game_state SET COMPRESSION lz4;
EXCEPTION
    WHEN feature_not_supported THEN
        RAISE NOTICE 'LZ4 compression not supported by this PostgreSQL build; retaining default compression';
END
$$;

-- Partial index to make periodic cleanup of old INACTIVE rooms fast without touching ACTIVE rows
CREATE INDEX IF NOT EXISTS idx_rooms_inactive_closed_at
    ON rooms (closed_at)
    WHERE record_status = 'INACTIVE' AND closed_at IS NOT NULL;

-- Defense-in-depth: block unintended Data API access; table owner / BYPASSRLS roles are unaffected
ALTER TABLE rooms ENABLE ROW LEVEL SECURITY;
