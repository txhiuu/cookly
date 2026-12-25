package com.cookly.media.service;

import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.media.config.CloudinaryFolderMode;
import com.cookly.media.config.MediaProperties;
import com.cookly.media.dto.MediaUploadResponse;
import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.entity.MediaAssetStatus;
import com.cookly.media.provider.MediaDeleteResult;
import com.cookly.media.provider.MediaPublicIdMismatchException;
import com.cookly.media.provider.MediaStorageErrorKind;
import com.cookly.media.provider.MediaStorageException;
import com.cookly.media.provider.MediaStorageProvider;
import com.cookly.media.provider.MediaUploadResult;
import com.cookly.media.validation.DetectedImageFormat;
import com.cookly.media.validation.ImageValidationService;
import com.cookly.media.validation.ValidatedImage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MediaServiceUnitTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-25T10:15:30Z");

    @Mock
    private ImageValidationService imageValidationService;

    @Mock
    private MediaAssetStateService stateService;

    @Mock
    private MediaStorageProvider storageProvider;

    @Mock
    private MediaActorAuthorizationPort mediaActorAuthorizationPort;

    private MediaProperties mediaProperties;
    private MediaServiceImpl mediaService;

    @BeforeEach
    void setUp() {
        mediaProperties = new MediaProperties();
        mediaProperties.setEnabled(true);
        mediaProperties.setRootFolder("cookly/test");
        mediaProperties.setUploadLeaseSeconds(120);
        mediaProperties.setStagedTtlHours(24);
        mediaProperties.getCloudinary().setFolderMode(CloudinaryFolderMode.DYNAMIC);

        mediaService = new MediaServiceImpl(
                mediaProperties,
                imageValidationService,
                stateService,
                storageProvider,
                mediaActorAuthorizationPort,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void shouldAllowUserToUploadRecipeImageUsingServerPublicIdNotClientFilename() {
        UUID actorId = UUID.randomUUID();
        MultipartFile file = new MockMultipartFile("file", "client-filename-secret.jpg", "image/jpeg", new byte[]{1, 2, 3});
        ValidatedImage validated = new ValidatedImage(DetectedImageFormat.JPEG, new byte[]{1, 2, 3}, 800, 600, 3L);
        when(imageValidationService.validateMultipart(file)).thenReturn(validated);

        UUID reservedAssetId = UUID.randomUUID();
        when(stateService.reserveUploadPending(eq(actorId), eq(MediaAssetScope.RECIPE_IMAGE), anyString(), any()))
                .thenAnswer(inv -> {
                    String publicId = inv.getArgument(2);
                    MediaAsset asset = MediaAsset.createUploadPending(publicId, MediaAssetScope.RECIPE_IMAGE, actorId, FIXED_NOW.plusSeconds(120));
                    ReflectionTestUtils.setField(asset, "id", reservedAssetId);
                    return asset;
                });

        when(storageProvider.uploadImage(eq(validated.bytes()), eq("cookly/test/recipes/2026/12"), anyString()))
                .thenAnswer(inv -> {
                    assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                    String fullId = inv.getArgument(1) + "/" + inv.getArgument(2);
                    return new MediaUploadResult(
                            fullId,
                            "https://res.cloudinary.com/demo/image/upload/v1/" + fullId + ".jpg",
                            "jpg",
                            800,
                            600,
                            3L
                    );
                });

        when(stateService.markStaged(eq(reservedAssetId), any(MediaUploadResult.class), eq(FIXED_NOW.plusSeconds(24 * 3600))))
                .thenAnswer(inv -> {
                    MediaUploadResult res = inv.getArgument(1);
                    MediaAsset staged = MediaAsset.createUploadPending(res.publicId(), MediaAssetScope.RECIPE_IMAGE, actorId, FIXED_NOW.plusSeconds(120));
                    ReflectionTestUtils.setField(staged, "id", reservedAssetId);
                    staged.markStaged(res.secureUrl(), res.format(), res.width(), res.height(), res.bytes(), inv.getArgument(2));
                    return staged;
                });

        MediaUploadResponse response = mediaService.uploadStaged(actorId, false, MediaAssetScope.RECIPE_IMAGE, file);

        ArgumentCaptor<String> folderCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> leafCaptor = ArgumentCaptor.forClass(String.class);
        verify(storageProvider).uploadImage(eq(validated.bytes()), folderCaptor.capture(), leafCaptor.capture());

        assertThat(folderCaptor.getValue()).isEqualTo("cookly/test/recipes/2026/12");
        assertThat(leafCaptor.getValue()).doesNotContain("client-filename");
        assertThat(UUID.fromString(leafCaptor.getValue())).isNotNull();

        assertThat(response.assetId()).isEqualTo(reservedAssetId);
        assertThat(response.publicId()).isEqualTo("cookly/test/recipes/2026/12/" + leafCaptor.getValue());
        assertThat(response.status()).isEqualTo(MediaAssetStatus.STAGED);
        assertThat(response.scope()).isEqualTo(MediaAssetScope.RECIPE_IMAGE);
        assertThat(response.imageUrl()).startsWith("https://");

        InOrder order = inOrder(stateService, storageProvider);
        order.verify(stateService).reserveUploadPending(eq(actorId), eq(MediaAssetScope.RECIPE_IMAGE), anyString(), any());
        order.verify(storageProvider).uploadImage(any(), any(), any());
        order.verify(stateService).markStaged(eq(reservedAssetId), any(), any());
    }

    @Test
    void shouldForbidNonAdminUserFromUploadingCategoryOrIngredientScope() {
        UUID userId = UUID.randomUUID();
        MultipartFile file = new MockMultipartFile("file", "cat.png", "image/png", new byte[]{1, 2});

        assertThatThrownBy(() -> mediaService.uploadStaged(userId, false, MediaAssetScope.CATEGORY_IMAGE, file))
                .isInstanceOf(ForbiddenException.class)
                .satisfies(ex -> assertThat(((ForbiddenException) ex).getErrorCode()).isEqualTo("MEDIA_SCOPE_FORBIDDEN"));

        assertThatThrownBy(() -> mediaService.uploadStaged(userId, false, MediaAssetScope.INGREDIENT_IMAGE, file))
                .isInstanceOf(ForbiddenException.class)
                .satisfies(ex -> assertThat(((ForbiddenException) ex).getErrorCode()).isEqualTo("MEDIA_SCOPE_FORBIDDEN"));

        verifyNoInteractions(imageValidationService, stateService, storageProvider);
    }

    @Test
    void shouldAllowAdminAcrossAllThreeScopesIncludingUploadStagedBytes() {
        UUID adminId = UUID.randomUUID();
        when(mediaActorAuthorizationPort.findActorAuthority(adminId))
                .thenReturn(Optional.of(new MediaActorAuthorizationPort.MediaActorAuthority(adminId, true, true)));

        byte[] raw = new byte[]{9, 8, 7};
        ValidatedImage validated = new ValidatedImage(DetectedImageFormat.PNG, raw, 512, 512, 3L);
        when(imageValidationService.validateBytes(raw, "beef.png")).thenReturn(validated);

        for (MediaAssetScope scope : MediaAssetScope.values()) {
            UUID assetId = UUID.randomUUID();
            when(stateService.reserveUploadPending(eq(adminId), eq(scope), anyString(), any()))
                    .thenAnswer(inv -> {
                        MediaAsset a = MediaAsset.createUploadPending(inv.getArgument(2), scope, adminId, FIXED_NOW.plusSeconds(120));
                        ReflectionTestUtils.setField(a, "id", assetId);
                        return a;
                    });
            when(storageProvider.uploadImage(eq(raw), anyString(), anyString()))
                    .thenAnswer(inv -> new MediaUploadResult(
                            inv.getArgument(1) + "/" + inv.getArgument(2),
                            "https://res.cloudinary.com/demo/image/upload/v1/ok.png",
                            "png", 512, 512, 3L
                    ));
            when(stateService.markStaged(eq(assetId), any(), any()))
                    .thenAnswer(inv -> {
                        MediaUploadResult res = inv.getArgument(1);
                        MediaAsset staged = MediaAsset.createUploadPending(res.publicId(), scope, adminId, FIXED_NOW.plusSeconds(120));
                        ReflectionTestUtils.setField(staged, "id", assetId);
                        staged.markStaged(res.secureUrl(), res.format(), 512, 512, 3L, inv.getArgument(2));
                        return staged;
                    });

            MediaUploadResponse res = mediaService.uploadStagedBytes(adminId, scope, raw, "beef.png");
            assertThat(res.scope()).isEqualTo(scope);
            assertThat(res.status()).isEqualTo(MediaAssetStatus.STAGED);
        }
    }

    @Test
    void shouldRetainUploadPendingOnTimeoutOrDbFailureAndMarkDeletedOnlyOnDefinitiveRejection() {
        UUID actorId = UUID.randomUUID();
        MultipartFile file = new MockMultipartFile("file", "img.jpg", "image/jpeg", new byte[]{1, 2});
        ValidatedImage validated = new ValidatedImage(DetectedImageFormat.JPEG, new byte[]{1, 2}, 100, 100, 2L);
        when(imageValidationService.validateMultipart(file)).thenReturn(validated);

        UUID timeoutAssetId = UUID.randomUUID();
        when(stateService.reserveUploadPending(eq(actorId), eq(MediaAssetScope.RECIPE_IMAGE), anyString(), any()))
                .thenAnswer(inv -> {
                    MediaAsset a = MediaAsset.createUploadPending(inv.getArgument(2), MediaAssetScope.RECIPE_IMAGE, actorId, FIXED_NOW.plusSeconds(120));
                    ReflectionTestUtils.setField(a, "id", timeoutAssetId);
                    return a;
                });
        when(storageProvider.uploadImage(eq(validated.bytes()), anyString(), anyString()))
                .thenThrow(new MediaStorageException(MediaStorageErrorKind.TIMEOUT, HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_TIMEOUT", "Timed out"));

        assertThatThrownBy(() -> mediaService.uploadStaged(actorId, false, MediaAssetScope.RECIPE_IMAGE, file))
                .isInstanceOf(MediaStorageException.class);
        verify(stateService).recordUploadPendingNote(eq(timeoutAssetId), anyString());
        verify(stateService, never()).markUploadRejectedDefinitively(eq(timeoutAssetId), anyString());

        UUID rejectedAssetId = UUID.randomUUID();
        when(stateService.reserveUploadPending(eq(actorId), eq(MediaAssetScope.RECIPE_IMAGE), anyString(), any()))
                .thenAnswer(inv -> {
                    MediaAsset a = MediaAsset.createUploadPending(inv.getArgument(2), MediaAssetScope.RECIPE_IMAGE, actorId, FIXED_NOW.plusSeconds(120));
                    ReflectionTestUtils.setField(a, "id", rejectedAssetId);
                    return a;
                });
        when(storageProvider.uploadImage(eq(validated.bytes()), anyString(), anyString()))
                .thenThrow(new MediaStorageException(MediaStorageErrorKind.INVALID_REQUEST, HttpStatus.BAD_REQUEST, "MEDIA_STORAGE_BAD_REQUEST", "Bad image"));

        assertThatThrownBy(() -> mediaService.uploadStaged(actorId, false, MediaAssetScope.RECIPE_IMAGE, file))
                .isInstanceOf(MediaStorageException.class);
        verify(stateService).markUploadRejectedDefinitively(eq(rejectedAssetId), anyString());

        UUID dbFailAssetId = UUID.randomUUID();
        when(stateService.reserveUploadPending(eq(actorId), eq(MediaAssetScope.RECIPE_IMAGE), anyString(), any()))
                .thenAnswer(inv -> {
                    MediaAsset a = MediaAsset.createUploadPending(inv.getArgument(2), MediaAssetScope.RECIPE_IMAGE, actorId, FIXED_NOW.plusSeconds(120));
                    ReflectionTestUtils.setField(a, "id", dbFailAssetId);
                    return a;
                });
        when(storageProvider.uploadImage(eq(validated.bytes()), anyString(), anyString()))
                .thenAnswer(inv -> {
                    String fullId = inv.getArgument(1) + "/" + inv.getArgument(2);
                    return new MediaUploadResult(
                            fullId,
                            "https://res.cloudinary.com/demo/" + fullId + ".jpg",
                            "jpg", 100, 100, 2L
                    );
                });
        when(stateService.markStaged(eq(dbFailAssetId), any(), any()))
                .thenThrow(new DataAccessResourceFailureException("DB commit failed"));

        assertThatThrownBy(() -> mediaService.uploadStaged(actorId, false, MediaAssetScope.RECIPE_IMAGE, file))
                .isInstanceOf(DataAccessResourceFailureException.class);
        verify(stateService, never()).markUploadRejectedDefinitively(eq(dbFailAssetId), anyString());
    }

    @Test
    void shouldHandleDiscardOwnershipConflictAndFailureRetentionOutsideTransactions() {
        UUID ownerId = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();
        UUID assetId = UUID.randomUUID();
        String publicId = "cookly/test/recipes/2026/12/" + UUID.randomUUID();

        when(stateService.prepareStagedDiscard(eq(assetId), eq(ownerId), eq(false), any()))
                .thenReturn(new MediaAssetStateService.StagedDiscardPreparation(assetId, publicId, false));
        when(storageProvider.destroyImage(publicId))
                .thenReturn(new MediaDeleteResult(publicId, true, false, "ok"));

        mediaService.discardStagedAsset(ownerId, false, assetId);

        InOrder order = inOrder(stateService, storageProvider);
        order.verify(stateService).prepareStagedDiscard(eq(assetId), eq(ownerId), eq(false), any());
        order.verify(storageProvider).destroyImage(publicId);
        order.verify(stateService).markDeletedAfterDestroy(assetId);

        when(stateService.prepareStagedDiscard(eq(assetId), eq(otherId), eq(false), any()))
                .thenThrow(new ForbiddenException("MEDIA_ASSET_FORBIDDEN", "Denied"));
        assertThatThrownBy(() -> mediaService.discardStagedAsset(otherId, false, assetId))
                .isInstanceOf(ForbiddenException.class);

        when(stateService.prepareStagedDiscard(eq(assetId), eq(ownerId), eq(false), any()))
                .thenThrow(new ConflictException("MEDIA_ASSET_ALREADY_ATTACHED", "Attached"));
        assertThatThrownBy(() -> mediaService.discardStagedAsset(ownerId, false, assetId))
                .isInstanceOf(ConflictException.class);

        UUID failedAssetId = UUID.randomUUID();
        String failedPublicId = "cookly/test/recipes/2026/12/" + UUID.randomUUID();
        when(stateService.prepareStagedDiscard(eq(failedAssetId), eq(ownerId), eq(false), any()))
                .thenReturn(new MediaAssetStateService.StagedDiscardPreparation(failedAssetId, failedPublicId, false));
        when(storageProvider.destroyImage(failedPublicId))
                .thenThrow(new MediaStorageException(MediaStorageErrorKind.UPSTREAM_SERVER_ERROR, HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_UNAVAILABLE", "Cloudinary 503"));
        assertThatThrownBy(() -> mediaService.discardStagedAsset(ownerId, false, failedAssetId))
                .isInstanceOf(MediaStorageException.class);
        verify(stateService).recordDeleteRetryFailure(eq(failedAssetId), any(), anyString(), anyInt());
        verify(stateService, never()).markDeletedAfterDestroy(eq(failedAssetId));
    }

    @Test
    void shouldEnforceAuthorizationPortForInternalUploadStagedBytes() {
        UUID inactiveId = UUID.randomUUID();
        UUID regularUserId = UUID.randomUUID();
        UUID missingUserId = UUID.randomUUID();
        byte[] raw = new byte[]{1, 2, 3};

        when(mediaActorAuthorizationPort.findActorAuthority(missingUserId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> mediaService.uploadStagedBytes(missingUserId, MediaAssetScope.RECIPE_IMAGE, raw, "a.jpg"))
                .isInstanceOf(UnauthorizedException.class);

        when(mediaActorAuthorizationPort.findActorAuthority(inactiveId))
                .thenReturn(Optional.of(new MediaActorAuthorizationPort.MediaActorAuthority(inactiveId, false, true)));
        assertThatThrownBy(() -> mediaService.uploadStagedBytes(inactiveId, MediaAssetScope.CATEGORY_IMAGE, raw, "a.jpg"))
                .isInstanceOf(ForbiddenException.class)
                .satisfies(ex -> assertThat(((ForbiddenException) ex).getErrorCode()).isEqualTo("ACCOUNT_NOT_ACTIVE"));

        when(mediaActorAuthorizationPort.findActorAuthority(regularUserId))
                .thenReturn(Optional.of(new MediaActorAuthorizationPort.MediaActorAuthority(regularUserId, true, false)));
        assertThatThrownBy(() -> mediaService.uploadStagedBytes(regularUserId, MediaAssetScope.INGREDIENT_IMAGE, raw, "a.jpg"))
                .isInstanceOf(ForbiddenException.class)
                .satisfies(ex -> assertThat(((ForbiddenException) ex).getErrorCode()).isEqualTo("MEDIA_SCOPE_FORBIDDEN"));

        verifyNoInteractions(imageValidationService, stateService, storageProvider);
    }

    @Test
    void shouldHandlePublicIdMismatchCompensationFailureOutOfNamespaceAndCollisionSafely() {
        UUID actorId = UUID.randomUUID();
        MultipartFile file = new MockMultipartFile("file", "dish.jpg", "image/jpeg", new byte[]{1, 2, 3});
        ValidatedImage validated = new ValidatedImage(DetectedImageFormat.JPEG, new byte[]{1, 2, 3}, 100, 100, 3L);
        when(imageValidationService.validateMultipart(file)).thenReturn(validated);

        // 1. Mismatch within namespace -> compensation destroy("ok") runs outside TX on actualId
        UUID okAssetId = UUID.randomUUID();
        String okActualId = "cookly/test/recipes/2026/12/orphan-actual-1";
        when(stateService.reserveUploadPending(eq(actorId), eq(MediaAssetScope.RECIPE_IMAGE), anyString(), any()))
                .thenAnswer(inv -> {
                    MediaAsset a = MediaAsset.createUploadPending(inv.getArgument(2), MediaAssetScope.RECIPE_IMAGE, actorId, FIXED_NOW.plusSeconds(120));
                    ReflectionTestUtils.setField(a, "id", okAssetId);
                    return a;
                });
        when(storageProvider.uploadImage(eq(validated.bytes()), anyString(), anyString()))
                .thenAnswer(inv -> {
                    String expectedId = inv.getArgument(1) + "/" + inv.getArgument(2);
                    throw new MediaPublicIdMismatchException("upload", expectedId, okActualId);
                });
        when(stateService.isPublicIdClaimedByAnotherAsset(okActualId, okAssetId)).thenReturn(false);
        when(storageProvider.destroyImage(okActualId))
                .thenAnswer(inv -> {
                    assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                    return new MediaDeleteResult(okActualId, true, false, "ok");
                });

        assertThatThrownBy(() -> mediaService.uploadStaged(actorId, false, MediaAssetScope.RECIPE_IMAGE, file))
                .isInstanceOf(MediaPublicIdMismatchException.class);
        verify(storageProvider).destroyImage(okActualId);
        verify(stateService, never()).markStaged(eq(okAssetId), any(), any());
        verify(stateService).markUploadMismatchCompensatedDeleted(eq(okAssetId), eq(FIXED_NOW), anyString());

        // 2. Mismatch within namespace where destroy returns "not found" -> NEVER falsely mark DELETED!
        UUID notFoundAssetId = UUID.randomUUID();
        String notFoundActualId = "cookly/test/recipes/2026/12/orphan-not-found";
        when(stateService.reserveUploadPending(eq(actorId), eq(MediaAssetScope.RECIPE_IMAGE), anyString(), any()))
                .thenAnswer(inv -> {
                    MediaAsset a = MediaAsset.createUploadPending(inv.getArgument(2), MediaAssetScope.RECIPE_IMAGE, actorId, FIXED_NOW.plusSeconds(120));
                    ReflectionTestUtils.setField(a, "id", notFoundAssetId);
                    return a;
                });
        when(storageProvider.uploadImage(eq(validated.bytes()), anyString(), anyString()))
                .thenAnswer(inv -> new MediaUploadResult(
                        notFoundActualId,
                        "https://res.cloudinary.com/demo/image/upload/v1/" + notFoundActualId + ".jpg",
                        "jpg", 100, 100, 3L
                ));
        when(stateService.isPublicIdClaimedByAnotherAsset(notFoundActualId, notFoundAssetId)).thenReturn(false);
        when(storageProvider.destroyImage(notFoundActualId))
                .thenReturn(new MediaDeleteResult(notFoundActualId, false, true, "not found"));

        assertThatThrownBy(() -> mediaService.uploadStaged(actorId, false, MediaAssetScope.RECIPE_IMAGE, file))
                .isInstanceOf(MediaPublicIdMismatchException.class);
        verify(stateService, never()).markStaged(eq(notFoundAssetId), any(), any());
        verify(stateService, never()).markUploadMismatchCompensatedDeleted(eq(notFoundAssetId), any(), any());

        ArgumentCaptor<String> notFoundJsonCaptor = ArgumentCaptor.forClass(String.class);
        verify(stateService).recordUploadMismatchRecovery(eq(notFoundAssetId), notFoundJsonCaptor.capture());
        MediaMismatchRecoveryDetails notFoundDetails =
                MediaMismatchRecoveryDetails.tryParse(notFoundJsonCaptor.getValue()).orElseThrow();
        assertThat(notFoundDetails.providerReportedPublicId()).isEqualTo(notFoundActualId);
        assertThat(notFoundDetails.withinNamespace()).isTrue();
        assertThat(notFoundDetails.compensationStatus()).isEqualTo(MediaMismatchRecoveryDetails.STATUS_DESTROY_RETURNED_NOT_FOUND);

        // 3. Outside namespace -> must NOT call destroyImage, keeps durable recovery payload
        UUID outScopeAssetId = UUID.randomUUID();
        String foreignId = "other-tenant/secret/file";
        when(stateService.reserveUploadPending(eq(actorId), eq(MediaAssetScope.RECIPE_IMAGE), anyString(), any()))
                .thenAnswer(inv -> {
                    MediaAsset a = MediaAsset.createUploadPending(inv.getArgument(2), MediaAssetScope.RECIPE_IMAGE, actorId, FIXED_NOW.plusSeconds(120));
                    ReflectionTestUtils.setField(a, "id", outScopeAssetId);
                    return a;
                });
        when(storageProvider.uploadImage(eq(validated.bytes()), anyString(), anyString()))
                .thenAnswer(inv -> {
                    throw new MediaPublicIdMismatchException("upload", inv.getArgument(1) + "/" + inv.getArgument(2), foreignId);
                });

        assertThatThrownBy(() -> mediaService.uploadStaged(actorId, false, MediaAssetScope.RECIPE_IMAGE, file))
                .isInstanceOf(MediaPublicIdMismatchException.class);
        verify(storageProvider, never()).destroyImage(foreignId);
        ArgumentCaptor<String> outScopeCaptor = ArgumentCaptor.forClass(String.class);
        verify(stateService).recordUploadMismatchRecovery(eq(outScopeAssetId), outScopeCaptor.capture());
        MediaMismatchRecoveryDetails outScopeDetails =
                MediaMismatchRecoveryDetails.tryParse(outScopeCaptor.getValue()).orElseThrow();
        assertThat(outScopeDetails.providerReportedPublicId()).isEqualTo(foreignId);
        assertThat(outScopeDetails.withinNamespace()).isFalse();
        assertThat(outScopeDetails.compensationStatus()).isEqualTo(MediaMismatchRecoveryDetails.STATUS_SKIPPED_OUTSIDE_NAMESPACE);

        // 4. Structured mismatch error in MediaAsset must NOT be overwritten by generic failure notes
        MediaAsset pending = MediaAsset.createUploadPending("cookly/test/recipes/2026/12/x", MediaAssetScope.RECIPE_IMAGE, actorId, FIXED_NOW.plusSeconds(120));
        pending.recordMismatchRecoveryPending(outScopeCaptor.getValue());
        pending.recordPendingUploadFailureNote("Generic follow-up timeout");
        assertThat(MediaMismatchRecoveryDetails.tryParse(pending.getLastError()))
                .isPresent()
                .get()
                .satisfies(d -> assertThat(d.providerReportedPublicId()).isEqualTo(foreignId));

        // 5. Collision with another non-deleted asset in DB -> skips destroyImage safely
        UUID collidingAssetId = UUID.randomUUID();
        String existingOtherId = "cookly/test/recipes/2026/12/existing-other-user";
        when(stateService.reserveUploadPending(eq(actorId), eq(MediaAssetScope.RECIPE_IMAGE), anyString(), any()))
                .thenAnswer(inv -> {
                    MediaAsset a = MediaAsset.createUploadPending(inv.getArgument(2), MediaAssetScope.RECIPE_IMAGE, actorId, FIXED_NOW.plusSeconds(120));
                    ReflectionTestUtils.setField(a, "id", collidingAssetId);
                    return a;
                });
        when(storageProvider.uploadImage(eq(validated.bytes()), anyString(), anyString()))
                .thenAnswer(inv -> new MediaUploadResult(
                        existingOtherId,
                        "https://res.cloudinary.com/demo/image/upload/v1/" + existingOtherId + ".jpg",
                        "jpg", 100, 100, 3L
                ));
        when(stateService.isPublicIdClaimedByAnotherAsset(existingOtherId, collidingAssetId)).thenReturn(true);

        assertThatThrownBy(() -> mediaService.uploadStaged(actorId, false, MediaAssetScope.RECIPE_IMAGE, file))
                .isInstanceOf(MediaPublicIdMismatchException.class);
        verify(storageProvider, never()).destroyImage(existingOtherId);
        ArgumentCaptor<String> collisionCaptor = ArgumentCaptor.forClass(String.class);
        verify(stateService).recordUploadMismatchRecovery(eq(collidingAssetId), collisionCaptor.capture());
        assertThat(MediaMismatchRecoveryDetails.tryParse(collisionCaptor.getValue()).orElseThrow().compensationStatus())
                .isEqualTo(MediaMismatchRecoveryDetails.STATUS_SKIPPED_COLLIDES_WITH_EXISTING_ASSET);

        // 6. Compensation destroy throws upstream failure -> retains UPLOAD_PENDING and actual publicId
        UUID compFailAssetId = UUID.randomUUID();
        String compFailActualId = "cookly/test/recipes/2026/12/comp-fail-actual";
        when(stateService.reserveUploadPending(eq(actorId), eq(MediaAssetScope.RECIPE_IMAGE), anyString(), any()))
                .thenAnswer(inv -> {
                    MediaAsset a = MediaAsset.createUploadPending(inv.getArgument(2), MediaAssetScope.RECIPE_IMAGE, actorId, FIXED_NOW.plusSeconds(120));
                    ReflectionTestUtils.setField(a, "id", compFailAssetId);
                    return a;
                });
        when(storageProvider.uploadImage(eq(validated.bytes()), anyString(), anyString()))
                .thenAnswer(inv -> {
                    throw new MediaPublicIdMismatchException("upload", inv.getArgument(1) + "/" + inv.getArgument(2), compFailActualId);
                });
        when(stateService.isPublicIdClaimedByAnotherAsset(compFailActualId, compFailAssetId)).thenReturn(false);
        when(storageProvider.destroyImage(compFailActualId))
                .thenThrow(new MediaStorageException(MediaStorageErrorKind.TIMEOUT, HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_TIMEOUT", "Timeout"));

        assertThatThrownBy(() -> mediaService.uploadStaged(actorId, false, MediaAssetScope.RECIPE_IMAGE, file))
                .isInstanceOf(MediaPublicIdMismatchException.class);
        verify(stateService, never()).markUploadMismatchCompensatedDeleted(eq(compFailAssetId), any(), any());
        ArgumentCaptor<String> compFailCaptor = ArgumentCaptor.forClass(String.class);
        verify(stateService).recordUploadMismatchRecovery(eq(compFailAssetId), compFailCaptor.capture());
        MediaMismatchRecoveryDetails compFailDetails = MediaMismatchRecoveryDetails.tryParse(compFailCaptor.getValue()).orElseThrow();
        assertThat(compFailDetails.providerReportedPublicId()).isEqualTo(compFailActualId);
        assertThat(compFailDetails.compensationStatus()).isEqualTo(MediaMismatchRecoveryDetails.STATUS_DESTROY_FAILED);
        assertThat(compFailDetails.detailCode()).isEqualTo("MEDIA_STORAGE_TIMEOUT");
    }
}
