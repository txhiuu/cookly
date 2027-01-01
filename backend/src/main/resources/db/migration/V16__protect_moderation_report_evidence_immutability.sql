-- ============================================================================
-- Cookly Database Schema — V16: Report Evidence Immutability Guard
-- Phase / WP: Batch 05 / WP05-5.1B (Acceptance Evidence Audit Remediation)
-- Note: Preserves V1-V15 untouched. Protects moderation_reports immutable
--       evidence columns and forbids row deletion at PostgreSQL layer while
--       permitting legitimate status/resolution transitions (OPEN -> IN_REVIEW -> RESOLVED_*).
-- ============================================================================

CREATE OR REPLACE FUNCTION prevent_moderation_report_evidence_mutation()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'moderation_reports rows cannot be deleted once recorded'
            USING ERRCODE = '55000';
    END IF;

    IF NEW.id IS DISTINCT FROM OLD.id
        OR NEW.reporter_id IS DISTINCT FROM OLD.reporter_id
        OR NEW.target_type IS DISTINCT FROM OLD.target_type
        OR NEW.target_recipe_id IS DISTINCT FROM OLD.target_recipe_id
        OR NEW.target_review_id IS DISTINCT FROM OLD.target_review_id
        OR NEW.target_comment_id IS DISTINCT FROM OLD.target_comment_id
        OR NEW.target_community_comment_id IS DISTINCT FROM OLD.target_community_comment_id
        OR NEW.target_community_post_id IS DISTINCT FROM OLD.target_community_post_id
        OR NEW.target_author_id IS DISTINCT FROM OLD.target_author_id
        OR NEW.target_content_snapshot IS DISTINCT FROM OLD.target_content_snapshot
        OR NEW.reason_type IS DISTINCT FROM OLD.reason_type
        OR NEW.reason_detail IS DISTINCT FROM OLD.reason_detail
        OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'moderation_reports immutable evidence fields cannot be modified'
            USING ERRCODE = '55000';
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_moderation_reports_evidence_immutable
    BEFORE UPDATE OR DELETE ON moderation_reports
    FOR EACH ROW
    EXECUTE FUNCTION prevent_moderation_report_evidence_mutation();
