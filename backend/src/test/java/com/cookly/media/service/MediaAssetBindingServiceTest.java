package com.cookly.media.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.media.config.MediaProperties;
import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.entity.MediaAssetStatus;
import com.cookly.media.repository.MediaAssetRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MediaAssetBindingServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-25T14:00:00Z");

    @Mock
    private MediaAssetRepository mediaAssetRepository;

    @Mock
    private MediaAssetReferenceChecker referenceChecker;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private MediaProperties mediaProperties;
    private MediaAssetBindingServiceImpl bindingService;

    @BeforeEach
    void setUp() {
        mediaProperties = new MediaProperties();
        mediaProperties.setStrictAssetVerification(true);

        bindingService = new MediaAssetBindingServiceImpl(
                mediaProperties,
                mediaAssetRepository,
                List.of(referenceChecker),
                eventPublisher,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void bindingMethodsMustDeclareMandatoryTransactionPropagation() throws Exception {
        for (String methodName : List.of(
                "claimRecipeImages",
                "resolveExistingRecipeImageUrls",
                "resolveCatalogImageForCreate",
                "resolveCatalogImageForUpdate",
                "releaseRemovedAssets"
        )) {
            Method method = findMethodByName(MediaAssetBindingServiceImpl.class, methodName);
            Transactional tx = method.getAnnotation(Transactional.class);
            assertThat(tx).as("@Transactional missing on %s", methodName).isNotNull();
            assertThat(tx.propagation()).isEqualTo(Propagation.MANDATORY);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldClaimOwnStagedAssetsInDeterministicSortedOrderAndReturnTrustedSecureUrls() {
        UUID ownerId = UUID.randomUUID();
        String pubZ = "cookly/test/recipes/2026/12/z-last";
        String pubA = "cookly/test/recipes/2026/12/a-first";

        MediaAsset assetA = createStagedAsset(pubA, "https://res.cloudinary.com/demo/a.webp", MediaAssetScope.RECIPE_IMAGE, ownerId);
        MediaAsset assetZ = createStagedAsset(pubZ, "https://res.cloudinary.com/demo/z.webp", MediaAssetScope.RECIPE_IMAGE, ownerId);

        when(mediaAssetRepository.findAllByPublicIdInOrderByPublicIdAscForUpdate(anyCollection()))
                .thenReturn(List.of(assetA, assetZ));

        Map<String, ClaimedMediaAsset> claimed =
                bindingService.claimRecipeImages(ownerId, false, List.of(pubZ, pubA, pubZ));

        ArgumentCaptor<List<String>> lockIdsCaptor = ArgumentCaptor.forClass(List.class);
        verify(mediaAssetRepository).findAllByPublicIdInOrderByPublicIdAscForUpdate(lockIdsCaptor.capture());
        assertThat(lockIdsCaptor.getValue()).containsExactly(pubA, pubZ);

        assertThat(claimed).containsOnlyKeys(pubA, pubZ);
        assertThat(claimed.get(pubA).secureUrl()).isEqualTo("https://res.cloudinary.com/demo/a.webp");
        assertThat(assetA.getStatus()).isEqualTo(MediaAssetStatus.ATTACHED);
        assertThat(assetA.getAttachedAt()).isEqualTo(FIXED_NOW);
        assertThat(assetZ.getStatus()).isEqualTo(MediaAssetStatus.ATTACHED);
    }

    @Test
    void shouldRejectClaimWhenOtherOwnerWrongScopeNonStagedExpiredOrMissingUnderStrictMode() {
        UUID uploaderId = UUID.randomUUID();
        UUID otherUserId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();

        String foreignPub = "cookly/test/recipes/2026/12/foreign";
        MediaAsset foreignAsset = createStagedAsset(foreignPub, "https://res.cloudinary.com/demo/f.jpg", MediaAssetScope.RECIPE_IMAGE, uploaderId);
        when(mediaAssetRepository.findAllByPublicIdInOrderByPublicIdAscForUpdate(List.of(foreignPub)))
                .thenReturn(List.of(foreignAsset));

        assertThatThrownBy(() -> bindingService.claimRecipeImages(otherUserId, false, List.of(foreignPub)))
                .isInstanceOf(ForbiddenException.class)
                .satisfies(ex -> assertThat(((ForbiddenException) ex).getErrorCode()).isEqualTo("MEDIA_ASSET_FORBIDDEN"));

        // ADMIN can claim another user's STAGED asset of the matching scope
        Map<String, ClaimedMediaAsset> adminClaimed =
                bindingService.claimRecipeImages(adminId, true, List.of(foreignPub));
        assertThat(adminClaimed).containsKey(foreignPub);

        // Wrong scope blocked even for ADMIN
        String catPub = "cookly/test/categories/2026/12/cat";
        MediaAsset catAsset = createStagedAsset(catPub, "https://res.cloudinary.com/demo/cat.jpg", MediaAssetScope.CATEGORY_IMAGE, adminId);
        when(mediaAssetRepository.findAllByPublicIdInOrderByPublicIdAscForUpdate(List.of(catPub)))
                .thenReturn(List.of(catAsset));
        assertThatThrownBy(() -> bindingService.claimRecipeImages(adminId, true, List.of(catPub)))
                .isInstanceOf(BadRequestException.class)
                .satisfies(ex -> assertThat(((BadRequestException) ex).getErrorCode()).isEqualTo("MEDIA_SCOPE_MISMATCH"));

        // Non-STAGED statuses (ATTACHED, DELETE_PENDING, DELETED, UPLOAD_PENDING) rejected with 409
        for (MediaAssetStatus nonStaged : List.of(
                MediaAssetStatus.ATTACHED,
                MediaAssetStatus.DELETE_PENDING,
                MediaAssetStatus.DELETED,
                MediaAssetStatus.UPLOAD_PENDING
        )) {
            String pub = "cookly/test/recipes/2026/12/" + nonStaged.name();
            MediaAsset nonStagedAsset = createStagedAsset(pub, "https://res.cloudinary.com/demo/x.jpg", MediaAssetScope.RECIPE_IMAGE, uploaderId);
            if (nonStaged == MediaAssetStatus.ATTACHED) {
                nonStagedAsset.markAttached(FIXED_NOW.minusSeconds(10));
            } else if (nonStaged == MediaAssetStatus.DELETE_PENDING) {
                nonStagedAsset.markDeletePending(FIXED_NOW.plusSeconds(10), "pending");
            } else if (nonStaged == MediaAssetStatus.DELETED) {
                nonStagedAsset.markDeleted(FIXED_NOW);
            } else {
                ReflectionTestUtils.setField(nonStagedAsset, "status", MediaAssetStatus.UPLOAD_PENDING);
            }
            when(mediaAssetRepository.findAllByPublicIdInOrderByPublicIdAscForUpdate(List.of(pub)))
                    .thenReturn(List.of(nonStagedAsset));

            assertThatThrownBy(() -> bindingService.claimRecipeImages(uploaderId, false, List.of(pub)))
                    .isInstanceOf(ConflictException.class)
                    .satisfies(ex -> assertThat(((ConflictException) ex).getErrorCode()).isEqualTo("MEDIA_ASSET_NOT_STAGED"));
        }

        // Expired STAGED asset rejected
        String expiredPub = "cookly/test/recipes/2026/12/expired";
        MediaAsset expiredAsset = createStagedAsset(expiredPub, "https://res.cloudinary.com/demo/exp.jpg", MediaAssetScope.RECIPE_IMAGE, uploaderId);
        ReflectionTestUtils.setField(expiredAsset, "stagedExpiresAt", FIXED_NOW.minusSeconds(1));
        when(mediaAssetRepository.findAllByPublicIdInOrderByPublicIdAscForUpdate(List.of(expiredPub)))
                .thenReturn(List.of(expiredAsset));
        assertThatThrownBy(() -> bindingService.claimRecipeImages(uploaderId, false, List.of(expiredPub)))
                .isInstanceOf(ConflictException.class)
                .satisfies(ex -> assertThat(((ConflictException) ex).getErrorCode()).isEqualTo("MEDIA_ASSET_EXPIRED"));

        // Missing record rejected when strict=true
        String missingPub = "cookly/test/recipes/2026/12/missing";
        when(mediaAssetRepository.findAllByPublicIdInOrderByPublicIdAscForUpdate(List.of(missingPub)))
                .thenReturn(List.of());
        assertThatThrownBy(() -> bindingService.claimRecipeImages(uploaderId, false, List.of(missingPub)))
                .isInstanceOf(BadRequestException.class)
                .satisfies(ex -> assertThat(((BadRequestException) ex).getErrorCode()).isEqualTo("MEDIA_ASSET_NOT_FOUND"));
    }

    @Test
    void shouldKeepUnchangedAttachedAssetWithoutReclaimingAndOverrideTamperedClientUrl() {
        UUID adminId = UUID.randomUUID();
        String catPub = "cookly/test/categories/2026/12/cat-kept";
        MediaAsset attachedCat = createStagedAsset(
                catPub,
                "https://res.cloudinary.com/cookly/image/upload/v1/trusted.webp",
                MediaAssetScope.CATEGORY_IMAGE,
                adminId
        );
        attachedCat.markAttached(FIXED_NOW.minusSeconds(100));

        when(mediaAssetRepository.findByPublicId(catPub)).thenReturn(Optional.of(attachedCat));

        ResolvedCatalogImage kept = bindingService.resolveCatalogImageForUpdate(
                adminId,
                true,
                MediaAssetScope.CATEGORY_IMAGE,
                catPub,
                "https://res.cloudinary.com/cookly/image/upload/v1/trusted.webp",
                catPub,
                "https://evil-client.example.com/spoof.webp"
        );

        assertThat(kept.publicId()).isEqualTo(catPub);
        assertThat(kept.imageUrl()).isEqualTo("https://res.cloudinary.com/cookly/image/upload/v1/trusted.webp");
        verify(mediaAssetRepository, never()).findAllByPublicIdInOrderByPublicIdAscForUpdate(any());

        // Strict mode forbids URL without publicId
        assertThatThrownBy(() -> bindingService.resolveCatalogImageForCreate(
                adminId, true, MediaAssetScope.CATEGORY_IMAGE, null, "https://evil.example/a.jpg"))
                .isInstanceOf(BadRequestException.class)
                .satisfies(ex -> assertThat(((BadRequestException) ex).getErrorCode()).isEqualTo("MEDIA_PUBLIC_ID_REQUIRED"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldCheckReferencesBeforeReleasingRemovedAssetsAndEmitAfterCommitEvent() {
        String stillReferenced = "cookly/test/recipes/2026/12/shared";
        String unreferenced = "cookly/test/recipes/2026/12/orphan";

        MediaAsset orphanAsset = createStagedAsset(
                unreferenced,
                "https://res.cloudinary.com/demo/orphan.jpg",
                MediaAssetScope.RECIPE_IMAGE,
                UUID.randomUUID()
        );
        orphanAsset.markAttached(FIXED_NOW.minusSeconds(60));

        when(referenceChecker.findPublicIdsInUse(List.of(unreferenced, stillReferenced)))
                .thenReturn(Set.of(stillReferenced));
        when(mediaAssetRepository.findAllByPublicIdInOrderByPublicIdAscForUpdate(List.of(unreferenced)))
                .thenReturn(List.of(orphanAsset));

        bindingService.releaseRemovedAssets(List.of(stillReferenced, unreferenced));

        InOrder order = inOrder(referenceChecker, mediaAssetRepository, eventPublisher);
        order.verify(referenceChecker).findPublicIdsInUse(List.of(unreferenced, stillReferenced));
        order.verify(mediaAssetRepository).findAllByPublicIdInOrderByPublicIdAscForUpdate(List.of(unreferenced));
        order.verify(mediaAssetRepository).saveAllAndFlush(List.of(orphanAsset));
        order.verify(eventPublisher).publishEvent(any(MediaAssetCleanupRequestedEvent.class));

        assertThat(orphanAsset.getStatus()).isEqualTo(MediaAssetStatus.DELETE_PENDING);
    }

    private static MediaAsset createStagedAsset(String publicId, String url, MediaAssetScope scope, UUID uploaderId) {
        MediaAsset asset = MediaAsset.createUploadPending(publicId, scope, uploaderId, FIXED_NOW.plusSeconds(120));
        ReflectionTestUtils.setField(asset, "id", UUID.randomUUID());
        asset.markStaged(url, "webp", 800, 600, 12345L, FIXED_NOW.plusSeconds(3600));
        return asset;
    }

    private static Method findMethodByName(Class<?> type, String name) {
        for (Method m : type.getDeclaredMethods()) {
            if (m.getName().equals(name)) {
                return m;
            }
        }
        throw new AssertionError("Method not found: " + name);
    }
}
