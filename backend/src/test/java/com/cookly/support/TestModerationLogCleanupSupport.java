package com.cookly.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Collection;
import java.util.UUID;

/**
 * Test-only PostgreSQL cleanup helper executed strictly within an active test teardown
 * transaction against {@code cookly_test}. Never packaged into {@code src/main}.
 * Suspends {@code trg_moderation_logs_immutable} only within the calling MVCC transaction
 * so synthetic test recipes and actor users can be removed cleanly while preserving full
 * trigger and FK enforcement for all application execution.
 */
public final class TestModerationLogCleanupSupport {

    private TestModerationLogCleanupSupport() {
    }

    public static void deleteLogsForRecipesAndActors(
            JdbcTemplate jdbcTemplate,
            Collection<UUID> recipeIds,
            Collection<UUID> actorIds
    ) {
        boolean hasRecipes = recipeIds != null && !recipeIds.isEmpty();
        boolean hasActors = actorIds != null && !actorIds.isEmpty();
        if (!hasRecipes && !hasActors) {
            return;
        }
        jdbcTemplate.execute("ALTER TABLE moderation_logs DISABLE TRIGGER trg_moderation_logs_immutable");
        try {
            if (hasRecipes) {
                for (UUID recipeId : recipeIds) {
                    jdbcTemplate.update("DELETE FROM moderation_logs WHERE recipe_id = ?", recipeId);
                }
            }
            if (hasActors) {
                for (UUID actorId : actorIds) {
                    jdbcTemplate.update("DELETE FROM moderation_logs WHERE actor_id = ?", actorId);
                }
            }
        } finally {
            jdbcTemplate.execute("ALTER TABLE moderation_logs ENABLE TRIGGER trg_moderation_logs_immutable");
        }
    }

    public static void deleteReportsAndLogsForActors(
            JdbcTemplate jdbcTemplate,
            Collection<UUID> actorIds
    ) {
        if (actorIds == null || actorIds.isEmpty()) {
            return;
        }
        jdbcTemplate.execute("ALTER TABLE report_moderation_logs DISABLE TRIGGER trg_report_moderation_logs_immutable");
        jdbcTemplate.execute("ALTER TABLE moderation_reports DISABLE TRIGGER trg_moderation_reports_evidence_immutable");
        try {
            for (UUID actorId : actorIds) {
                jdbcTemplate.update(
                        "DELETE FROM report_moderation_logs WHERE actor_id = ? OR moderation_report_id IN "
                                + "(SELECT id FROM moderation_reports WHERE reporter_id = ? OR target_author_id = ? OR resolved_by = ?)",
                        actorId, actorId, actorId, actorId
                );
            }
            for (UUID actorId : actorIds) {
                jdbcTemplate.update(
                        "DELETE FROM moderation_reports WHERE reporter_id = ? OR target_author_id = ? OR resolved_by = ?",
                        actorId, actorId, actorId
                );
            }
        } finally {
            jdbcTemplate.execute("ALTER TABLE moderation_reports ENABLE TRIGGER trg_moderation_reports_evidence_immutable");
            jdbcTemplate.execute("ALTER TABLE report_moderation_logs ENABLE TRIGGER trg_report_moderation_logs_immutable");
        }
    }
}
