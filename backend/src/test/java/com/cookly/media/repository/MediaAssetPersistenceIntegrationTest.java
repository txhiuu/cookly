package com.cookly.media.repository;

import com.cookly.config.JpaAuditingConfig;
import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.entity.MediaAssetStatus;
import com.cookly.user.entity.User;
import com.cookly.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@Import(JpaAuditingConfig.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class MediaAssetPersistenceIntegrationTest {

    @Autowired
    private MediaAssetRepository mediaAssetRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final List<UUID> createdUserIds = new ArrayList<>();
    private final List<UUID> createdMediaIds = new ArrayList<>();

    @AfterEach
    void cleanupTestRows() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            for (UUID mediaId : createdMediaIds) {
                jdbcTemplate.update("DELETE FROM media_assets WHERE id = ?", mediaId);
            }
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM media_assets WHERE uploaded_by = ?", userId);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        createdMediaIds.clear();
        createdUserIds.clear();
    }

    @Test
    void flywayShouldHaveAppliedV1ThroughV6Successfully() {
        List<String> versions = jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = true AND version IS NOT NULL ORDER BY installed_rank",
                String.class
        );
        assertThat(versions).contains("1", "2", "3", "4", "5", "6");
    }

    @Test
    void shouldPersistAndTransitionMediaAssetLifecycleStatesAndQueryMethods() {
        UUID uploaderId = createTestUser("media-lifecycle@cookly.vn", "media_life");
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        UUID asset1Id = tx.execute(status -> {
            MediaAsset pending = MediaAsset.createUploadPending(
                    "cookly/test/recipes/" + UUID.randomUUID(),
                    MediaAssetScope.RECIPE_IMAGE,
                    uploaderId,
                    now.plusSeconds(120)
            );
            MediaAsset saved = mediaAssetRepository.saveAndFlush(pending);
            createdMediaIds.add(saved.getId());
            return saved.getId();
        });

        MediaAsset loadedPending = tx.execute(status -> {
            MediaAsset found = mediaAssetRepository.findById(asset1Id).orElseThrow();
            assertThat(found.getStatus()).isEqualTo(MediaAssetStatus.UPLOAD_PENDING);
            assertThat(found.getResourceType()).isEqualTo("image");
            assertThat(found.getSecureUrl()).isNull();
            assertThat(found.getCreatedAt()).isNotNull();
            assertThat(found.getUpdatedAt()).isNotNull();

            List<MediaAsset> expiredPending = mediaAssetRepository
                    .findAllByStatusAndUploadLeaseExpiresAtBefore(MediaAssetStatus.UPLOAD_PENDING, now.plusSeconds(300));
            assertThat(expiredPending).extracting(MediaAsset::getId).contains(asset1Id);

            found.markStaged(
                    "https://res.cloudinary.com/demo/image/upload/v1/sample.webp",
                    "webp",
                    1280,
                    720,
                    145000L,
                    now.plusSeconds(3600)
            );
            return mediaAssetRepository.saveAndFlush(found);
        });
        assertThat(loadedPending.getStatus()).isEqualTo(MediaAssetStatus.STAGED);
        assertThat(loadedPending.getUploadLeaseExpiresAt()).isNull();

        tx.executeWithoutResult(status -> {
            List<MediaAsset> expiredStaged = mediaAssetRepository
                    .findAllByStatusAndStagedExpiresAtBefore(MediaAssetStatus.STAGED, now.plusSeconds(7200));
            assertThat(expiredStaged).extracting(MediaAsset::getId).contains(asset1Id);

            MediaAsset found = mediaAssetRepository.findByPublicId(loadedPending.getPublicId()).orElseThrow();
            found.markAttached(now.plusSeconds(10));
            mediaAssetRepository.saveAndFlush(found);
        });

        tx.executeWithoutResult(status -> {
            MediaAsset attached = mediaAssetRepository.findById(asset1Id).orElseThrow();
            assertThat(attached.getStatus()).isEqualTo(MediaAssetStatus.ATTACHED);
            assertThat(attached.getStagedExpiresAt()).isNull();
            assertThat(attached.getAttachedAt()).isNotNull();
            assertThat(mediaAssetRepository.findAllByPublicIdIn(List.of(attached.getPublicId()))).hasSize(1);
            assertThat(mediaAssetRepository.findAllByUploadedByAndStatus(uploaderId, MediaAssetStatus.ATTACHED))
                    .extracting(MediaAsset::getId).contains(asset1Id);
            assertThat(mediaAssetRepository.findAllByUploadedByAndAssetScopeAndStatus(
                    uploaderId, MediaAssetScope.RECIPE_IMAGE, MediaAssetStatus.ATTACHED))
                    .extracting(MediaAsset::getId).contains(asset1Id);

            attached.markDeletePending(now.plusSeconds(30), "Replaced image");
            mediaAssetRepository.saveAndFlush(attached);
        });

        tx.executeWithoutResult(status -> {
            List<MediaAsset> retryDue = mediaAssetRepository
                    .findAllByStatusAndNextDeleteAttemptAtBefore(MediaAssetStatus.DELETE_PENDING, now.plusSeconds(60));
            assertThat(retryDue).extracting(MediaAsset::getId).contains(asset1Id);

            MediaAsset pendingDelete = mediaAssetRepository.findById(asset1Id).orElseThrow();
            pendingDelete.recordDeleteRetryFailure(now.plusSeconds(90), "Upstream timeout", 2);
            assertThat(pendingDelete.getStatus()).isEqualTo(MediaAssetStatus.DELETE_PENDING);
            assertThat(pendingDelete.getDeleteAttempts()).isEqualTo(1);

            pendingDelete.recordDeleteRetryFailure(now.plusSeconds(180), "Permanent 5xx", 2);
            assertThat(pendingDelete.getStatus()).isEqualTo(MediaAssetStatus.DELETE_FAILED);
            assertThat(pendingDelete.getDeleteAttempts()).isEqualTo(2);
            assertThat(pendingDelete.getNextDeleteAttemptAt()).isNull();
            mediaAssetRepository.saveAndFlush(pendingDelete);
        });

        UUID asset2Id = tx.execute(status -> {
            MediaAsset stagedOrPending = MediaAsset.createUploadPending(
                    "cookly/test/categories/" + UUID.randomUUID(),
                    MediaAssetScope.CATEGORY_IMAGE,
                    uploaderId,
                    now.plusSeconds(120)
            );
            stagedOrPending.markDeletePending(now.plusSeconds(15), "Expired upload lease cleanup");
            stagedOrPending.markDeleted(now.plusSeconds(20));
            MediaAsset saved = mediaAssetRepository.saveAndFlush(stagedOrPending);
            createdMediaIds.add(saved.getId());
            return saved.getId();
        });

        MediaAsset deletedAsset = mediaAssetRepository.findById(asset2Id).orElseThrow();
        assertThat(deletedAsset.getStatus()).isEqualTo(MediaAssetStatus.DELETED);
        assertThat(deletedAsset.getDeletedAt()).isNotNull();
    }

    @Test
    void shouldEnforceAllV6ConstraintsInIndependentTransactions() {
        UUID uploaderId = createTestUser("media-constraints@cookly.vn", "media_const");
        Instant now = Instant.now();
        String existingPublicId = "cookly/test/recipes/" + UUID.randomUUID();

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            MediaAsset existing = MediaAsset.createUploadPending(
                    existingPublicId,
                    MediaAssetScope.RECIPE_IMAGE,
                    uploaderId,
                    now.plusSeconds(120)
            );
            MediaAsset saved = mediaAssetRepository.saveAndFlush(existing);
            createdMediaIds.add(saved.getId());
        });

        // 1. Unique public_id
        assertConstraintFailure("uq_media_assets_public_id", () ->
                jdbcTemplate.update(
                        "INSERT INTO media_assets (public_id, asset_scope, resource_type, uploaded_by, status, upload_lease_expires_at) VALUES (?, 'RECIPE_IMAGE', 'image', ?, 'UPLOAD_PENDING', ?)",
                        existingPublicId, uploaderId, Timestamp.from(now.plusSeconds(60))
                )
        );

        // 2. FK uploaded_by
        assertConstraintFailure("fk_media_assets_uploaded_by", () ->
                jdbcTemplate.update(
                        "INSERT INTO media_assets (public_id, asset_scope, resource_type, uploaded_by, status, upload_lease_expires_at) VALUES (?, 'RECIPE_IMAGE', 'image', ?, 'UPLOAD_PENDING', ?)",
                        "cookly/test/recipes/" + UUID.randomUUID(), UUID.randomUUID(), Timestamp.from(now.plusSeconds(60))
                )
        );

        // 3. Blank public_id check
        assertConstraintFailure("ck_media_assets_public_id_not_blank", () ->
                jdbcTemplate.update(
                        "INSERT INTO media_assets (public_id, asset_scope, resource_type, uploaded_by, status, upload_lease_expires_at) VALUES ('   ', 'RECIPE_IMAGE', 'image', ?, 'UPLOAD_PENDING', ?)",
                        uploaderId, Timestamp.from(now.plusSeconds(60))
                )
        );

        // 4. Invalid asset_scope check
        assertConstraintFailure("ck_media_assets_scope", () ->
                jdbcTemplate.update(
                        "INSERT INTO media_assets (public_id, asset_scope, resource_type, uploaded_by, status, upload_lease_expires_at) VALUES (?, 'USER_AVATAR', 'image', ?, 'UPLOAD_PENDING', ?)",
                        "cookly/test/recipes/" + UUID.randomUUID(), uploaderId, Timestamp.from(now.plusSeconds(60))
                )
        );

        // 5. Invalid resource_type check
        assertConstraintFailure("ck_media_assets_resource_type", () ->
                jdbcTemplate.update(
                        "INSERT INTO media_assets (public_id, asset_scope, resource_type, uploaded_by, status, upload_lease_expires_at) VALUES (?, 'INGREDIENT_IMAGE', 'video', ?, 'UPLOAD_PENDING', ?)",
                        "cookly/test/ingredients/" + UUID.randomUUID(), uploaderId, Timestamp.from(now.plusSeconds(60))
                )
        );

        // 6. Invalid status check
        assertConstraintFailure("ck_media_assets_status", () ->
                jdbcTemplate.update(
                        "INSERT INTO media_assets (public_id, asset_scope, resource_type, uploaded_by, status, upload_lease_expires_at) VALUES (?, 'INGREDIENT_IMAGE', 'image', ?, 'INVALID_STATUS', ?)",
                        "cookly/test/ingredients/" + UUID.randomUUID(), uploaderId, Timestamp.from(now.plusSeconds(60))
                )
        );

        // 7. Non-HTTPS secure_url rejected
        assertConstraintFailure("ck_media_assets_secure_url_https", () ->
                jdbcTemplate.update(
                        "INSERT INTO media_assets (public_id, secure_url, asset_scope, resource_type, format, width, height, bytes, uploaded_by, status, staged_expires_at) VALUES (?, 'http://res.cloudinary.com/demo/img.jpg', 'RECIPE_IMAGE', 'image', 'jpg', 100, 100, 1000, ?, 'STAGED', ?)",
                        "cookly/test/recipes/" + UUID.randomUUID(), uploaderId, Timestamp.from(now.plusSeconds(3600))
                )
        );

        // 8. Positive width/bytes checks
        assertConstraintFailure("ck_media_assets_width_positive", () ->
                jdbcTemplate.update(
                        "INSERT INTO media_assets (public_id, secure_url, asset_scope, resource_type, format, width, height, bytes, uploaded_by, status, staged_expires_at) VALUES (?, 'https://res.cloudinary.com/demo/img.jpg', 'RECIPE_IMAGE', 'image', 'jpg', 0, 100, 1000, ?, 'STAGED', ?)",
                        "cookly/test/recipes/" + UUID.randomUUID(), uploaderId, Timestamp.from(now.plusSeconds(3600))
                )
        );

        // 9. Negative delete_attempts check
        assertConstraintFailure("ck_media_assets_delete_attempts_non_neg", () ->
                jdbcTemplate.update(
                        "INSERT INTO media_assets (public_id, asset_scope, resource_type, uploaded_by, status, delete_attempts, next_delete_attempt_at) VALUES (?, 'RECIPE_IMAGE', 'image', ?, 'DELETE_PENDING', -1, ?)",
                        "cookly/test/recipes/" + UUID.randomUUID(), uploaderId, Timestamp.from(now.plusSeconds(30))
                )
        );

        // 10. UPLOAD_PENDING requires lease
        assertConstraintFailure("ck_media_assets_upload_pending_lease", () ->
                jdbcTemplate.update(
                        "INSERT INTO media_assets (public_id, asset_scope, resource_type, uploaded_by, status, upload_lease_expires_at) VALUES (?, 'RECIPE_IMAGE', 'image', ?, 'UPLOAD_PENDING', NULL)",
                        "cookly/test/recipes/" + UUID.randomUUID(), uploaderId
                )
        );

        // 11. STAGED requires staged_expires_at
        assertConstraintFailure("ck_media_assets_staged_expiry", () ->
                jdbcTemplate.update(
                        "INSERT INTO media_assets (public_id, secure_url, asset_scope, resource_type, format, width, height, bytes, uploaded_by, status, staged_expires_at) VALUES (?, 'https://res.cloudinary.com/demo/img.jpg', 'RECIPE_IMAGE', 'image', 'jpg', 100, 100, 1000, ?, 'STAGED', NULL)",
                        "cookly/test/recipes/" + UUID.randomUUID(), uploaderId
                )
        );

        // 12. STAGED/ATTACHED require full metadata
        assertConstraintFailure("ck_media_assets_staged_attached_metadata", () ->
                jdbcTemplate.update(
                        "INSERT INTO media_assets (public_id, secure_url, asset_scope, resource_type, format, width, height, bytes, uploaded_by, status) VALUES (?, 'https://res.cloudinary.com/demo/img.jpg', 'RECIPE_IMAGE', 'image', NULL, 100, 100, 1000, ?, 'ATTACHED')",
                        "cookly/test/recipes/" + UUID.randomUUID(), uploaderId
                )
        );
    }

    @Test
    void shouldDefinePartialIndexesAndTimezoneAwareTimestamps() {
        List<Map<String, Object>> indexes = jdbcTemplate.queryForList(
                "SELECT indexname, indexdef FROM pg_indexes WHERE schemaname = 'public' AND tablename = 'media_assets'"
        );
        assertThat(indexes)
                .extracting(row -> row.get("indexname").toString())
                .contains(
                        "uq_media_assets_public_id",
                        "idx_media_assets_upload_pending_lease",
                        "idx_media_assets_staged_expires",
                        "idx_media_assets_delete_pending_retry",
                        "idx_media_assets_uploaded_by_status"
                );

        Map<String, String> indexDefs = indexes.stream()
                .collect(java.util.stream.Collectors.toMap(
                        r -> r.get("indexname").toString(),
                        r -> r.get("indexdef").toString()
                ));
        assertThat(indexDefs.get("idx_media_assets_upload_pending_lease")).contains("WHERE ((status)::text = 'UPLOAD_PENDING'");
        assertThat(indexDefs.get("idx_media_assets_staged_expires")).contains("WHERE ((status)::text = 'STAGED'");
        assertThat(indexDefs.get("idx_media_assets_delete_pending_retry")).contains("WHERE ((status)::text = 'DELETE_PENDING'");

        List<String> timestampCols = jdbcTemplate.queryForList(
                """
                SELECT column_name
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'media_assets'
                  AND data_type = 'timestamp with time zone'
                """,
                String.class
        );
        assertThat(timestampCols).containsExactlyInAnyOrder(
                "upload_lease_expires_at",
                "staged_expires_at",
                "attached_at",
                "next_delete_attempt_at",
                "deleted_at",
                "created_at",
                "updated_at"
        );
    }

    private UUID createTestUser(String email, String username) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        return tx.execute(status -> {
            User saved = userRepository.saveAndFlush(new User(email, username, "$2a$10$hash", "Test " + username));
            createdUserIds.add(saved.getId());
            return saved.getId();
        });
    }

    private void assertConstraintFailure(String expectedConstraintName, Runnable sqlAction) {
        TransactionTemplate requiresNew = new TransactionTemplate(transactionManager);
        requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        assertThatThrownBy(() -> requiresNew.executeWithoutResult(status -> sqlAction.run()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(ex -> assertThat(collectExceptionMessages(ex))
                        .containsIgnoringCase(expectedConstraintName));
    }

    private static String collectExceptionMessages(Throwable ex) {
        StringBuilder sb = new StringBuilder();
        Throwable cur = ex;
        for (int i = 0; cur != null && i < 10; i++) {
            if (cur.getMessage() != null) {
                sb.append(cur.getMessage()).append('\n');
            }
            cur = cur.getCause();
        }
        return sb.toString();
    }
}
