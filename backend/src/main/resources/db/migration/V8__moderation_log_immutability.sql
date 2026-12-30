-- =============================================================================
-- V8: Database-Level Immutability & Retention for moderation_logs
-- Cookly - Batch 04 / WP04-B-R1
-- =============================================================================

-- Prevent physical deletion of recipes from cascading away moderation history.
ALTER TABLE moderation_logs
    DROP CONSTRAINT fk_moderation_logs_recipe;

ALTER TABLE moderation_logs
    ADD CONSTRAINT fk_moderation_logs_recipe
        FOREIGN KEY (recipe_id) REFERENCES recipes (id) ON DELETE RESTRICT;

-- Unconditionally enforce append-only behavior at the database trigger layer.
CREATE OR REPLACE FUNCTION prevent_moderation_log_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog
AS $$
BEGIN
    RAISE EXCEPTION 'moderation_logs is append-only and immutable; % operations are not allowed', TG_OP
        USING ERRCODE = '55000';
    RETURN NULL;
END;
$$;

DROP TRIGGER IF EXISTS trg_moderation_logs_immutable ON moderation_logs;

CREATE TRIGGER trg_moderation_logs_immutable
    BEFORE UPDATE OR DELETE
    ON moderation_logs
    FOR EACH ROW
    EXECUTE FUNCTION prevent_moderation_log_mutation();
