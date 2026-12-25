package com.cookly.media.service;

import com.cookly.common.exception.ForbiddenException;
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
import com.cookly.media.repository.MediaAssetRepository;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.service.UserService;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class MediaUploadIntegrationTest {

    @Autowired
    private MediaService mediaService;

    @Autowired
    private MediaAssetRepository mediaAssetRepository;

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private MediaActorAuthorizationPort mediaActorAuthorizationPort;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private MediaStorageProvider mediaStorageProvider;

    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanup() {
        reset(mediaStorageProvider);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM media_assets WHERE uploaded_by = ?", userId);
                jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        createdUserIds.clear();
    }

    @Test
    void shouldCommitUploadPendingBeforeProviderCallRunProviderOutsideTxAndTransitionToStaged() throws Exception {
        UserResponse user = createUser("wp07c.upload@cookly.vn", "Upload Chef");
        byte[] pngBytes = createPngBytes(64, 48);
        MockMultipartFile file = new MockMultipartFile("file", "client-ignored.png", "image/png", pngBytes);

        AtomicBoolean txActiveDuringUpload = new AtomicBoolean(true);
        AtomicReference<MediaAssetStatus> observedStatusBeforeProvider = new AtomicReference<>();
        AtomicReference<Instant> observedLeaseBeforeProvider = new AtomicReference<>();

        when(mediaStorageProvider.uploadImage(any(byte[].class), anyString(), anyString()))
                .thenAnswer(inv -> {
                    txActiveDuringUpload.set(TransactionSynchronizationManager.isActualTransactionActive());
                    String folder = inv.getArgument(1);
                    String leaf = inv.getArgument(2);
                    String fullPublicId = folder + "/" + leaf;

                    TransactionTemplate separateTx = new TransactionTemplate(transactionManager);
                    separateTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                    MediaAsset pendingRow = separateTx.execute(s ->
                            mediaAssetRepository.findByPublicId(fullPublicId).orElseThrow()
                    );
                    observedStatusBeforeProvider.set(pendingRow.getStatus());
                    observedLeaseBeforeProvider.set(pendingRow.getUploadLeaseExpiresAt());

                    return new MediaUploadResult(
                            fullPublicId,
                            "https://res.cloudinary.com/demo/image/upload/v1/" + fullPublicId + ".png",
                            "png",
                            64,
                            48,
                            pngBytes.length
                    );
                });

        Instant beforeUpload = Instant.now();
        MediaUploadResponse response = mediaService.uploadStaged(user.id(), false, MediaAssetScope.RECIPE_IMAGE, file);

        assertThat(txActiveDuringUpload.get()).isFalse();
        assertThat(observedStatusBeforeProvider.get()).isEqualTo(MediaAssetStatus.UPLOAD_PENDING);
        assertThat(observedLeaseBeforeProvider.get()).isAfter(beforeUpload.plusSeconds(60));

        MediaAsset persisted = mediaAssetRepository.findById(response.assetId()).orElseThrow();
        assertThat(persisted.getStatus()).isEqualTo(MediaAssetStatus.STAGED);
        assertThat(persisted.getPublicId()).isEqualTo(response.publicId());
        assertThat(persisted.getPublicId()).doesNotContain("client-ignored");
        assertThat(persisted.getPublicId()).startsWith("cookly/test/recipes/");
        assertThat(persisted.getSecureUrl()).isEqualTo(response.imageUrl());
        assertThat(persisted.getFormat()).isEqualTo("png");
        assertThat(persisted.getWidth()).isEqualTo(64);
        assertThat(persisted.getHeight()).isEqualTo(48);
        assertThat(persisted.getBytes()).isEqualTo(pngBytes.length);
        assertThat(persisted.getUploadLeaseExpiresAt()).isNull();
        assertThat(Duration.between(beforeUpload, persisted.getStagedExpiresAt()))
                .isBetween(Duration.ofHours(23).plusMinutes(58), Duration.ofHours(24).plusMinutes(2));
    }

    @Test
    void shouldRetainUploadPendingOnTimeoutAndMarkDeletedOnlyOnDefinitiveRejection() throws Exception {
        UserResponse admin = createAdmin("wp07c.recovery@cookly.vn", "Recovery Admin");
        byte[] pngBytes = createPngBytes(32, 32);

        AtomicReference<String> timeoutPublicId = new AtomicReference<>();
        when(mediaStorageProvider.uploadImage(any(byte[].class), anyString(), anyString()))
                .thenAnswer(inv -> {
                    timeoutPublicId.set(inv.getArgument(1) + "/" + inv.getArgument(2));
                    throw new MediaStorageException(
                            MediaStorageErrorKind.TIMEOUT,
                            HttpStatus.SERVICE_UNAVAILABLE,
                            "MEDIA_STORAGE_TIMEOUT",
                            "Read timeout"
                    );
                });

        assertThatThrownBy(() -> mediaService.uploadStagedBytes(admin.id(), MediaAssetScope.CATEGORY_IMAGE, pngBytes, "cat.png"))
                .isInstanceOf(MediaStorageException.class);

        MediaAsset retainedPending = mediaAssetRepository.findByPublicId(timeoutPublicId.get()).orElseThrow();
        assertThat(retainedPending.getStatus()).isEqualTo(MediaAssetStatus.UPLOAD_PENDING);
        assertThat(retainedPending.getUploadLeaseExpiresAt()).isNotNull();
        assertThat(retainedPending.getLastError()).contains("MEDIA_STORAGE_TIMEOUT");

        reset(mediaStorageProvider);
        AtomicReference<String> rejectedPublicId = new AtomicReference<>();
        when(mediaStorageProvider.uploadImage(any(byte[].class), anyString(), anyString()))
                .thenAnswer(inv -> {
                    rejectedPublicId.set(inv.getArgument(1) + "/" + inv.getArgument(2));
                    throw new MediaStorageException(
                            MediaStorageErrorKind.INVALID_REQUEST,
                            HttpStatus.BAD_REQUEST,
                            "MEDIA_STORAGE_BAD_REQUEST",
                            "Rejected before storage"
                    );
                });

        assertThatThrownBy(() -> mediaService.uploadStagedBytes(admin.id(), MediaAssetScope.INGREDIENT_IMAGE, pngBytes, "ing.png"))
                .isInstanceOf(MediaStorageException.class);

        MediaAsset rejectedAsset = mediaAssetRepository.findByPublicId(rejectedPublicId.get()).orElseThrow();
        assertThat(rejectedAsset.getStatus()).isEqualTo(MediaAssetStatus.DELETED);
        assertThat(rejectedAsset.getDeletedAt()).isNotNull();
    }

    @Test
    void shouldCommitDeletePendingBeforeDestroyRunOutsideTxAndHandleOkNotFoundAndFailureRetention() throws Exception {
        UserResponse owner = createUser("wp07c.discard@cookly.vn", "Discard Chef");
        byte[] pngBytes = createPngBytes(32, 32);

        when(mediaStorageProvider.uploadImage(any(byte[].class), anyString(), anyString()))
                .thenAnswer(inv -> {
                    String fullId = inv.getArgument(1) + "/" + inv.getArgument(2);
                    return new MediaUploadResult(
                            fullId,
                            "https://res.cloudinary.com/demo/image/upload/v1/" + fullId + ".png",
                            "png", 32, 32, pngBytes.length
                    );
                });

        MediaUploadResponse asset1 = mediaService.uploadStagedBytes(owner.id(), MediaAssetScope.RECIPE_IMAGE, pngBytes, "a1.png");
        MediaUploadResponse asset2 = mediaService.uploadStagedBytes(owner.id(), MediaAssetScope.RECIPE_IMAGE, pngBytes, "a2.png");
        MediaUploadResponse asset3 = mediaService.uploadStagedBytes(owner.id(), MediaAssetScope.RECIPE_IMAGE, pngBytes, "a3.png");

        // 1. Successful destroy ("ok") commits DELETE_PENDING first outside TX, then DELETED
        AtomicBoolean txActiveDuringDestroy = new AtomicBoolean(true);
        AtomicReference<MediaAssetStatus> statusSeenInDestroy = new AtomicReference<>();
        when(mediaStorageProvider.destroyImage(asset1.publicId())).thenAnswer(inv -> {
            txActiveDuringDestroy.set(TransactionSynchronizationManager.isActualTransactionActive());
            TransactionTemplate separateTx = new TransactionTemplate(transactionManager);
            separateTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            MediaAsset row = separateTx.execute(s -> mediaAssetRepository.findById(asset1.assetId()).orElseThrow());
            statusSeenInDestroy.set(row.getStatus());
            return new MediaDeleteResult(asset1.publicId(), true, false, "ok");
        });

        mediaService.discardStagedAsset(owner.id(), false, asset1.assetId());
        assertThat(txActiveDuringDestroy.get()).isFalse();
        assertThat(statusSeenInDestroy.get()).isEqualTo(MediaAssetStatus.DELETE_PENDING);
        assertThat(mediaAssetRepository.findById(asset1.assetId()).orElseThrow().getStatus())
                .isEqualTo(MediaAssetStatus.DELETED);

        // Idempotent repeat discard on DELETED succeeds without calling provider again
        mediaService.discardStagedAsset(owner.id(), false, asset1.assetId());
        verify(mediaStorageProvider, times(1)).destroyImage(asset1.publicId());

        // 2. "not found" destroy handled idempotently -> DELETED
        when(mediaStorageProvider.destroyImage(asset2.publicId()))
                .thenReturn(new MediaDeleteResult(asset2.publicId(), false, true, "not found"));
        mediaService.discardStagedAsset(owner.id(), false, asset2.assetId());
        assertThat(mediaAssetRepository.findById(asset2.assetId()).orElseThrow().getStatus())
                .isEqualTo(MediaAssetStatus.DELETED);

        // 3. Upstream failure preserves DELETE_PENDING with retry metadata and does NOT mark DELETED
        when(mediaStorageProvider.destroyImage(asset3.publicId()))
                .thenThrow(new MediaStorageException(
                        MediaStorageErrorKind.UPSTREAM_SERVER_ERROR,
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "MEDIA_STORAGE_UNAVAILABLE",
                        "Upstream 503"
                ));
        assertThatThrownBy(() -> mediaService.discardStagedAsset(owner.id(), false, asset3.assetId()))
                .isInstanceOf(MediaStorageException.class);
        MediaAsset failedDelete = mediaAssetRepository.findById(asset3.assetId()).orElseThrow();
        assertThat(failedDelete.getStatus()).isEqualTo(MediaAssetStatus.DELETE_PENDING);
        assertThat(failedDelete.getDeleteAttempts()).isEqualTo(1);
        assertThat(failedDelete.getNextDeleteAttemptAt()).isNotNull();
    }

    @Test
    void shouldVerifyActorAdapterMetadataStrippingAndMismatchRecoveryEndToEndInPostgres() throws Exception {
        UserResponse activeUser = createUser("wp07c.adapter.user@cookly.vn", "Active User");
        UserResponse activeAdmin = createAdmin("wp07c.adapter.admin@cookly.vn", "Active Admin");

        var userAuthority = mediaActorAuthorizationPort.findActorAuthority(activeUser.id()).orElseThrow();
        assertThat(userAuthority.active()).isTrue();
        assertThat(userAuthority.admin()).isFalse();

        var adminAuthority = mediaActorAuthorizationPort.findActorAuthority(activeAdmin.id()).orElseThrow();
        assertThat(adminAuthority.active()).isTrue();
        assertThat(adminAuthority.admin()).isTrue();

        assertThat(mediaActorAuthorizationPort.findActorAuthority(UUID.randomUUID())).isEmpty();

        // Locked user cannot execute internal uploadStagedBytes
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            var user = userRepository.findById(activeUser.id()).orElseThrow();
            user.setStatus(UserStatus.LOCKED);
            userRepository.saveAndFlush(user);
        });
        byte[] jpegWithMetadata = injectExifGpsAndXmpIntoJpeg(createJpegBytes(40, 30));
        assertThatThrownBy(() -> mediaService.uploadStagedBytes(
                activeUser.id(), MediaAssetScope.RECIPE_IMAGE, jpegWithMetadata, "dish.jpg"))
                .isInstanceOf(ForbiddenException.class)
                .satisfies(ex -> assertThat(((ForbiddenException) ex).getErrorCode()).isEqualTo("ACCOUNT_NOT_ACTIVE"));

        // Re-activate user and verify metadata is stripped BEFORE bytes reach provider.uploadImage(...)
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            var user = userRepository.findById(activeUser.id()).orElseThrow();
            user.setStatus(UserStatus.ACTIVE);
            userRepository.saveAndFlush(user);
        });

        when(mediaStorageProvider.uploadImage(any(byte[].class), anyString(), anyString()))
                .thenAnswer(inv -> {
                    String fullId = inv.getArgument(1) + "/" + inv.getArgument(2);
                    return new MediaUploadResult(
                            fullId,
                            "https://res.cloudinary.com/demo/image/upload/v1/" + fullId + ".jpg",
                            "jpg", 40, 30, ((byte[]) inv.getArgument(0)).length
                    );
                });

        mediaService.uploadStaged(
                activeUser.id(),
                false,
                MediaAssetScope.RECIPE_IMAGE,
                new MockMultipartFile("file", "gps-dish.jpg", "image/jpeg", jpegWithMetadata)
        );
        ArgumentCaptor<byte[]> uploadedBytesCaptor = ArgumentCaptor.forClass(byte[].class);
        verify(mediaStorageProvider).uploadImage(uploadedBytesCaptor.capture(), anyString(), anyString());
        String uploadedAscii = new String(uploadedBytesCaptor.getValue(), StandardCharsets.ISO_8859_1);
        assertThat(uploadedAscii)
                .doesNotContain("Exif")
                .doesNotContain("GPS_LAT")
                .doesNotContain("ns.adobe.com/xap");

        reset(mediaStorageProvider);

        // Mismatch within namespace with failed compensation destroy -> durable UPLOAD_PENDING preserves actual publicId
        String reportedOrphan = "cookly/test/recipes/2026/12/orphan-actual-persist";
        AtomicReference<String> expectedIdRef = new AtomicReference<>();
        when(mediaStorageProvider.uploadImage(any(byte[].class), anyString(), anyString()))
                .thenAnswer(inv -> {
                    String expectedId = inv.getArgument(1) + "/" + inv.getArgument(2);
                    expectedIdRef.set(expectedId);
                    throw new MediaPublicIdMismatchException("upload", expectedId, reportedOrphan);
                });
        when(mediaStorageProvider.destroyImage(reportedOrphan))
                .thenThrow(new MediaStorageException(
                        MediaStorageErrorKind.UPSTREAM_SERVER_ERROR,
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "MEDIA_STORAGE_UNAVAILABLE",
                        "Compensation outage"
                ));

        assertThatThrownBy(() -> mediaService.uploadStagedBytes(
                activeAdmin.id(), MediaAssetScope.RECIPE_IMAGE, createPngBytes(24, 24), "mismatch.png"))
                .isInstanceOf(MediaPublicIdMismatchException.class);

        MediaAsset retainedRow = mediaAssetRepository.findByPublicId(expectedIdRef.get()).orElseThrow();
        assertThat(retainedRow.getStatus()).isEqualTo(MediaAssetStatus.UPLOAD_PENDING);
        MediaMismatchRecoveryDetails recovered =
                MediaMismatchRecoveryDetails.tryParse(retainedRow.getLastError()).orElseThrow();
        assertThat(recovered.expectedPublicId()).isEqualTo(expectedIdRef.get());
        assertThat(recovered.providerReportedPublicId()).isEqualTo(reportedOrphan);
        assertThat(recovered.withinNamespace()).isTrue();
        assertThat(recovered.compensationStatus()).isEqualTo(MediaMismatchRecoveryDetails.STATUS_DESTROY_FAILED);
        assertThat(recovered.detailCode()).isEqualTo("MEDIA_STORAGE_UNAVAILABLE");

        // Out-of-namespace mismatch -> destroyImage NEVER called, UPLOAD_PENDING retains structured out-of-scope details
        reset(mediaStorageProvider);
        String foreignId = "other-env/bucket/foreign-img";
        AtomicReference<String> expectedForeignRef = new AtomicReference<>();
        when(mediaStorageProvider.uploadImage(any(byte[].class), anyString(), anyString()))
                .thenAnswer(inv -> {
                    String expectedId = inv.getArgument(1) + "/" + inv.getArgument(2);
                    expectedForeignRef.set(expectedId);
                    throw new MediaPublicIdMismatchException("upload", expectedId, foreignId);
                });

        assertThatThrownBy(() -> mediaService.uploadStagedBytes(
                activeAdmin.id(), MediaAssetScope.CATEGORY_IMAGE, createPngBytes(24, 24), "foreign.png"))
                .isInstanceOf(MediaPublicIdMismatchException.class);

        verify(mediaStorageProvider, never()).destroyImage(anyString());
        MediaAsset foreignRow = mediaAssetRepository.findByPublicId(expectedForeignRef.get()).orElseThrow();
        assertThat(foreignRow.getStatus()).isEqualTo(MediaAssetStatus.UPLOAD_PENDING);
        MediaMismatchRecoveryDetails foreignRecovered =
                MediaMismatchRecoveryDetails.tryParse(foreignRow.getLastError()).orElseThrow();
        assertThat(foreignRecovered.providerReportedPublicId()).isEqualTo(foreignId);
        assertThat(foreignRecovered.withinNamespace()).isFalse();
        assertThat(foreignRecovered.compensationStatus()).isEqualTo(MediaMismatchRecoveryDetails.STATUS_SKIPPED_OUTSIDE_NAMESPACE);
    }

    private static byte[] createJpegBytes(int width, int height) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(210, 90, 40));
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", out);
        return out.toByteArray();
    }

    private static byte[] injectExifGpsAndXmpIntoJpeg(byte[] jpeg) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(jpeg.length + 256);
        out.write(jpeg, 0, 2);
        byte[] exif = "Exif\0\0GPS_LAT=10.76".getBytes(StandardCharsets.US_ASCII);
        out.write(0xFF);
        out.write(0xE1);
        out.write(((exif.length + 2) >>> 8) & 0xFF);
        out.write((exif.length + 2) & 0xFF);
        out.write(exif);
        byte[] xmp = "http://ns.adobe.com/xap/1.0/\0<x:xmpmeta/>".getBytes(StandardCharsets.UTF_8);
        out.write(0xFF);
        out.write(0xE1);
        out.write(((xmp.length + 2) >>> 8) & 0xFF);
        out.write((xmp.length + 2) & 0xFF);
        out.write(xmp);
        out.write(jpeg, 2, jpeg.length - 2);
        return out.toByteArray();
    }

    private UserResponse createUser(String email, String fullName) {
        UserResponse created = userService.createUser(new CreateUserRequest(email, null, "StrongPass!99", fullName));
        createdUserIds.add(created.id());
        return created;
    }

    private UserResponse createAdmin(String email, String fullName) {
        UserResponse created = createUser(email, fullName);
        userService.assignRole(created.id(), RoleName.ADMIN);
        return created;
    }

    private static byte[] createPngBytes(int width, int height) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(46, 125, 50));
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }
}
