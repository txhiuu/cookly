package com.cookly.recipeimport.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.common.util.PaginationUtils;
import com.cookly.media.dto.MediaUploadResponse;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.service.MediaService;
import com.cookly.recipe.dto.CookingStepRequest;
import com.cookly.recipe.dto.ImportRecipeUpsertCommand;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeImageRequest;
import com.cookly.recipe.dto.RecipeIngredientRequest;
import com.cookly.recipe.dto.RecipeNutritionRequest;
import com.cookly.recipe.service.RecipeService;
import com.cookly.recipeimport.config.RecipeImportProperties;
import com.cookly.recipeimport.dto.ImportBatchDetailResponse;
import com.cookly.recipeimport.dto.ImportBatchItemResponse;
import com.cookly.recipeimport.dto.ImportBatchSummaryResponse;
import com.cookly.recipeimport.entity.ImportBatch;
import com.cookly.recipeimport.entity.ImportBatchAction;
import com.cookly.recipeimport.entity.ImportBatchItem;
import com.cookly.recipeimport.entity.ImportBatchItemStatus;
import com.cookly.recipeimport.entity.ImportBatchStatus;
import com.cookly.recipeimport.excel.ParsedImportWorkbook;
import com.cookly.recipeimport.excel.StrictWorkbookParser;
import com.cookly.recipeimport.model.ImportBatchResultPayload;
import com.cookly.recipeimport.model.ImportBatchResultPayload.ImportedRecipeOutcome;
import com.cookly.recipeimport.model.NormalizedImportPayload;
import com.cookly.recipeimport.model.UploadedImportMediaRecord;
import com.cookly.recipeimport.repository.ImportBatchItemRepository;
import com.cookly.recipeimport.repository.ImportBatchRepository;
import com.cookly.recipeimport.storage.ImportArchiveStorage;
import com.cookly.recipeimport.storage.LocalImportArchiveStorage;
import com.cookly.recipeimport.storage.StoredImportArchive;
import com.cookly.recipeimport.validation.RecipeImportPreviewValidator;
import com.cookly.recipeimport.validation.RecipeImportValidationOutcome;
import com.cookly.recipeimport.validation.RecipeImportValidationOutcome.ValidatedRecipeItem;
import com.cookly.recipeimport.zip.ExtractedImportArchive;
import com.cookly.recipeimport.zip.ExtractedImportArchive.ExtractedZipImage;
import com.cookly.recipeimport.zip.SecureZipImportExtractor;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Coordinates 2-phase bulk ZIP/Excel recipe imports with strict separation between
 * DB transactions and external Cloudinary uploads, deterministic lock ordering on Confirm,
 * idempotent replay protection, compensating cleanup on failure, and stale lease recovery.
 */
@Service
public class RecipeImportServiceImpl implements RecipeImportService {

    private static final Logger log = LoggerFactory.getLogger(RecipeImportServiceImpl.class);

    private static final int MAX_FILENAME_LENGTH = 255;
    private static final int MAX_FAILURE_REASON_LENGTH = 500;
    private static final Sort DEFAULT_HISTORY_SORT = RecipeImportService.DEFAULT_HISTORY_SORT;
    private static final Set<String> ALLOWED_HISTORY_SORT_FIELDS = RecipeImportService.ALLOWED_HISTORY_SORT_FIELDS;

    private final RecipeImportProperties properties;
    private final SecureZipImportExtractor zipExtractor;
    private final StrictWorkbookParser workbookParser;
    private final RecipeImportPreviewValidator previewValidator;
    private final ImportArchiveStorage importArchiveStorage;
    private final ImportBatchRepository importBatchRepository;
    private final ImportBatchItemRepository importBatchItemRepository;
    private final RecipeService recipeService;
    private final MediaService mediaService;
    private final UserRepository userRepository;
    private final TransactionTemplate writeTx;
    private final TransactionTemplate requiresNewTx;
    private final Clock clock;

    public RecipeImportServiceImpl(
            RecipeImportProperties properties,
            SecureZipImportExtractor zipExtractor,
            StrictWorkbookParser workbookParser,
            RecipeImportPreviewValidator previewValidator,
            ImportArchiveStorage importArchiveStorage,
            ImportBatchRepository importBatchRepository,
            ImportBatchItemRepository importBatchItemRepository,
            RecipeService recipeService,
            MediaService mediaService,
            UserRepository userRepository,
            PlatformTransactionManager transactionManager,
            Clock clock
    ) {
        this.properties = properties;
        this.zipExtractor = zipExtractor;
        this.workbookParser = workbookParser;
        this.previewValidator = previewValidator;
        this.importArchiveStorage = importArchiveStorage;
        this.importBatchRepository = importBatchRepository;
        this.importBatchItemRepository = importBatchItemRepository;
        this.recipeService = recipeService;
        this.mediaService = mediaService;
        this.userRepository = userRepository;
        this.writeTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ImportBatchDetailResponse previewImport(UUID adminUserId, MultipartFile zipFile) {
        requireActiveAdmin(adminUserId);

        ExtractedImportArchive archive = zipExtractor.extractFromMultipart(zipFile);
        ParsedImportWorkbook workbook = workbookParser.parse(archive.workbookBytes());
        RecipeImportValidationOutcome validation = previewValidator.validate(workbook, archive);

        boolean previewPassed = validation.canConfirm();
        ImportBatchStatus initialStatus = previewPassed
                ? ImportBatchStatus.PREVIEWED
                : ImportBatchStatus.PREVIEW_FAILED;

        StoredImportArchive stored = previewPassed
                ? importArchiveStorage.store(archive.archiveBytes())
                : null;
        String storedArchiveKey = stored != null ? stored.storageKey() : null;
        String archiveSha256 = stored != null
                ? stored.sha256Hex()
                : LocalImportArchiveStorage.sha256Hex(archive.archiveBytes());
        long archiveSizeBytes = stored != null ? stored.sizeBytes() : archive.archiveBytes().length;

        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.getPreviewTtlHours(), ChronoUnit.HOURS);
        String safeOriginalFilename = sanitizeFilenameForMetadata(zipFile.getOriginalFilename());

        final ImportBatchDetailResponse response;
        try {
            response = writeTx.execute(status -> {
                User uploader = requireActiveAdmin(adminUserId);
                ImportBatch batch = new ImportBatch(
                        uploader,
                        safeOriginalFilename,
                        archiveSha256,
                        archiveSizeBytes,
                        storedArchiveKey,
                        initialStatus,
                        validation.totalRecipes(),
                        validation.validCount(),
                        validation.warningCount(),
                        validation.errorCount(),
                        previewPassed,
                        expiresAt,
                        validation.globalErrors()
                );
                for (ValidatedRecipeItem validated : validation.items()) {
                    batch.addItem(new ImportBatchItem(
                            validated.rowNumber(),
                            validated.recipeCode(),
                            validated.title(),
                            validated.action(),
                            validated.status(),
                            validated.targetRecipeId(),
                            validated.targetRecipeVersion(),
                            validated.targetStatus(),
                            validated.normalizedPayload(),
                            validated.errors(),
                            validated.warnings()
                    ));
                }
                ImportBatch saved = importBatchRepository.saveAndFlush(batch);
                return toDetailResponse(saved, saved.getItems());
            });
        } catch (RuntimeException ex) {
            if (storedArchiveKey != null) {
                importArchiveStorage.deleteIfExists(storedArchiveKey);
            }
            throw ex;
        }
        return response;
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ImportBatchResultPayload confirmImport(UUID batchId, UUID adminUserId) {
        if (batchId == null) {
            throw new BadRequestException("Import batch ID must not be null");
        }
        Instant now = clock.instant();

        ConfirmLeaseAcquisition lease = requiresNewTx.execute(status -> acquireConfirmLeaseOrThrow(batchId, adminUserId, now));
        if (lease.idempotentResult() != null) {
            return lease.idempotentResult();
        }
        if (lease.staleRecovery() != null) {
            executePostTxStaleRecoveryCleanup(lease.staleRecovery());
            throw new ConflictException(
                    "IMPORT_CONFIRM_LEASE_EXPIRED",
                    "Previous import confirmation timed out and staged uploads were rolled back; please upload a new preview"
            );
        }
        if (lease.expiredArchiveKeyToDelete() != null) {
            importArchiveStorage.deleteIfExists(lease.expiredArchiveKeyToDelete());
            throw new ConflictException(
                    "IMPORT_BATCH_EXPIRED",
                    "Import batch preview has expired; please upload and preview again"
            );
        }

        List<UploadedImportMediaRecord> allCreatedMediaRecords = new ArrayList<>();
        Map<UUID, Map<String, UploadedImportMediaRecord>> mediaByItemId = new HashMap<>();

        try {
            byte[] zipBytes = importArchiveStorage.loadVerified(
                    lease.stagingArchiveKey(),
                    lease.archiveSha256(),
                    lease.archiveSizeBytes()
            );
            ExtractedImportArchive extractedArchive = zipExtractor.extractFromBytes(zipBytes);

            List<ConfirmItemPlan> orderedByCode = lease.items().stream()
                    .sorted(Comparator.comparing(ConfirmItemPlan::recipeCode))
                    .toList();

            // External Cloudinary uploads happen strictly OUTSIDE any PostgreSQL transaction.
            for (ConfirmItemPlan itemPlan : orderedByCode) {
                if (!renewConfirmLeaseIfOwned(batchId, lease.attemptId(), clock.instant())) {
                    throw new ConflictException(
                            "IMPORT_CONFIRM_FENCING_CONFLICT",
                            "Confirm attempt lease expired or ownership was transferred to another worker"
                    );
                }

                Map<String, UploadedImportMediaRecord> itemMediaByPath = new LinkedHashMap<>();
                List<UploadedImportMediaRecord> itemRecords = new ArrayList<>();

                for (NormalizedImportPayload.NormalizedImage imageSpec : itemPlan.payload().images()) {
                    String path = imageSpec.normalizedZipPath();
                    if (itemMediaByPath.containsKey(path)) {
                        continue;
                    }
                    ExtractedZipImage zipImg = extractedArchive.imagesByNormalizedPath().get(path);
                    if (zipImg == null) {
                        throw new UnprocessableEntityException(
                                "IMAGE_FILE_NOT_FOUND",
                                "Staged archive is missing referenced image '" + path + "'"
                        );
                    }
                    MediaUploadResponse uploaded = mediaService.uploadStagedBytes(
                            adminUserId,
                            MediaAssetScope.RECIPE_IMAGE,
                            zipImg.bytes(),
                            zipImg.fileName()
                    );
                    UploadedImportMediaRecord record = new UploadedImportMediaRecord(
                            lease.attemptId(),
                            path,
                            uploaded.assetId(),
                            uploaded.publicId(),
                            uploaded.imageUrl(),
                            true
                    );
                    itemMediaByPath.put(path, record);
                    itemRecords.add(record);
                    allCreatedMediaRecords.add(record);
                }

                mediaByItemId.put(itemPlan.itemId(), itemMediaByPath);
                if (!itemRecords.isEmpty()) {
                    persistUploadedMediaForItemIfOwned(
                            batchId,
                            itemPlan.itemId(),
                            lease.attemptId(),
                            itemRecords,
                            clock.instant()
                    );
                }
            }

            // Final atomic relational transaction committing all recipes, claiming STAGED -> ATTACHED,
            // writing IMPORT_CREATE / IMPORT_UPDATE moderation logs, and sealing result_json.
            ImportBatchResultPayload result = requiresNewTx.execute(status ->
                    commitConfirmedRecipesAtomically(
                            batchId,
                            adminUserId,
                            lease.attemptId(),
                            lease.confirmedAt(),
                            mediaByItemId
                    )
            );

            importArchiveStorage.deleteIfExists(lease.stagingArchiveKey());
            return result;
        } catch (RuntimeException ex) {
            discardBatchStagedAssetsSafely(adminUserId, allCreatedMediaRecords);
            boolean markedFailedByThisAttempt = markBatchFailedIfOwned(batchId, lease.attemptId(), summarizeFailureReason(ex));
            if (markedFailedByThisAttempt) {
                importArchiveStorage.deleteIfExists(lease.stagingArchiveKey());
            }
            throw ex;
        }
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ImportBatchDetailResponse cancelBatch(UUID batchId, UUID adminUserId) {
        if (batchId == null) {
            throw new BadRequestException("Import batch ID must not be null");
        }
        Instant now = clock.instant();

        CancelOutcome outcome = writeTx.execute(status -> {
            requireActiveAdmin(adminUserId);
            ImportBatch batch = importBatchRepository.findByIdForUpdate(batchId)
                    .orElseThrow(() -> new ResourceNotFoundException("Import batch not found"));

            if (batch.getStatus() == ImportBatchStatus.CANCELLED) {
                return new CancelOutcome(toDetailResponse(batch, importBatchItemRepository.findAllByBatchIdOrderByRowNumberAsc(batchId)), null, false);
            }
            if (batch.getStatus() == ImportBatchStatus.COMPLETED) {
                throw new ConflictException("IMPORT_BATCH_ALREADY_COMPLETED", "Completed import batches cannot be cancelled");
            }
            if (batch.getStatus() == ImportBatchStatus.CONFIRMING) {
                throw new ConflictException("IMPORT_CONFIRM_IN_PROGRESS", "Cannot cancel an import batch while confirmation is running");
            }
            if (batch.getStatus() == ImportBatchStatus.FAILED || batch.getStatus() == ImportBatchStatus.EXPIRED) {
                throw new ConflictException(
                        "IMPORT_BATCH_NOT_CANCELLABLE",
                        "Import batch in status " + batch.getStatus() + " can no longer be cancelled"
                );
            }

            if (!batch.getExpiresAt().isAfter(now)) {
                String expiredKey = batch.getStagingArchiveKey();
                batch.setStatus(ImportBatchStatus.EXPIRED);
                batch.setCanConfirm(false);
                batch.setStagingArchiveKey(null);
                importBatchRepository.saveAndFlush(batch);
                return new CancelOutcome(null, expiredKey, true);
            }

            String keyToDelete = batch.getStagingArchiveKey();
            batch.setStatus(ImportBatchStatus.CANCELLED);
            batch.setCanConfirm(false);
            batch.setCancelledAt(now);
            batch.setStagingArchiveKey(null);
            ImportBatch saved = importBatchRepository.saveAndFlush(batch);
            List<ImportBatchItem> items = importBatchItemRepository.findAllByBatchIdOrderByRowNumberAsc(batchId);
            return new CancelOutcome(toDetailResponse(saved, items), keyToDelete, false);
        });

        if (outcome.archiveKeyToDelete() != null) {
            importArchiveStorage.deleteIfExists(outcome.archiveKeyToDelete());
        }
        if (outcome.expired()) {
            throw new ConflictException("IMPORT_BATCH_EXPIRED", "Import batch preview has expired");
        }
        return outcome.detailResponse();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ImportBatchSummaryResponse> listBatches(ImportBatchStatus status, Pageable pageable) {
        Pageable normalized = PaginationUtils.normalizePageable(
                pageable,
                DEFAULT_HISTORY_SORT,
                ALLOWED_HISTORY_SORT_FIELDS,
                "import batch"
        );
        Page<ImportBatch> page = status == null
                ? importBatchRepository.findAllWithActorsByOrderByCreatedAtDescIdAsc(normalized)
                : importBatchRepository.findAllWithActorsByStatusOrderByCreatedAtDescIdAsc(status, normalized);
        return page.map(RecipeImportServiceImpl::toSummaryResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public ImportBatchDetailResponse getBatchDetail(UUID batchId) {
        if (batchId == null) {
            throw new BadRequestException("Import batch ID must not be null");
        }
        ImportBatch batch = importBatchRepository.findWithActorsById(batchId)
                .orElseThrow(() -> new ResourceNotFoundException("Import batch not found"));
        List<ImportBatchItem> items = importBatchItemRepository.findAllByBatchIdOrderByRowNumberAsc(batchId);
        return toDetailResponse(batch, items);
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public int runCleanupCycle() {
        Instant now = clock.instant();
        int batchSize = properties.getCleanup().getBatchSize();

        CleanupWorkBatch cleanupWork = writeTx.execute(status -> {
            if (!importBatchRepository.tryAcquireAdvisoryXactLock(properties.getCleanup().getLockKey())) {
                return CleanupWorkBatch.empty();
            }

            List<String> archivesToDelete = new ArrayList<>();
            List<StaleRecoveryWork> staleRecoveries = new ArrayList<>();
            int handled = 0;

            // 1. Reclaim expired PREVIEWED / PREVIEW_FAILED batches -> EXPIRED (COMPLETED history is never modified).
            List<UUID> expiredPreviewIds = importBatchRepository.findExpiredPreviewBatchIdsForUpdateSkipLocked(now, batchSize);
            for (UUID id : expiredPreviewIds) {
                ImportBatch batch = importBatchRepository.findById(id).orElse(null);
                if (batch == null
                        || (batch.getStatus() != ImportBatchStatus.PREVIEWED && batch.getStatus() != ImportBatchStatus.PREVIEW_FAILED)
                        || batch.getExpiresAt().isAfter(now)) {
                    continue;
                }
                if (batch.getStagingArchiveKey() != null) {
                    archivesToDelete.add(batch.getStagingArchiveKey());
                }
                batch.setStatus(ImportBatchStatus.EXPIRED);
                batch.setCanConfirm(false);
                batch.setStagingArchiveKey(null);
                importBatchRepository.saveAndFlush(batch);
                handled++;
            }

            // 2. Recover stale CONFIRMING leases -> FAILED + schedule external discard of unclaimed STAGED assets.
            List<UUID> staleIds = importBatchRepository.findStaleConfirmingBatchIdsForUpdateSkipLocked(now, batchSize);
            for (UUID id : staleIds) {
                ImportBatch batch = importBatchRepository.findById(id).orElse(null);
                if (batch == null || batch.getStatus() != ImportBatchStatus.CONFIRMING
                        || batch.getConfirmLeaseExpiresAt() == null || batch.getConfirmLeaseExpiresAt().isAfter(now)) {
                    continue;
                }
                StaleRecoveryWork recovery = transitionStaleConfirmingBatchToFailed(batch);
                staleRecoveries.add(recovery);
                handled++;
            }

            // 3. Reap orphan staging archive keys left behind on expired terminal batches.
            List<UUID> orphanArchiveIds = importBatchRepository.findTerminalBatchIdsWithOrphanStagingArchive(now, batchSize);
            for (UUID id : orphanArchiveIds) {
                ImportBatch batch = importBatchRepository.findById(id).orElse(null);
                if (batch == null || batch.getStagingArchiveKey() == null) {
                    continue;
                }
                archivesToDelete.add(batch.getStagingArchiveKey());
                batch.setStagingArchiveKey(null);
                importBatchRepository.saveAndFlush(batch);
                handled++;
            }

            return new CleanupWorkBatch(handled, List.copyOf(archivesToDelete), List.copyOf(staleRecoveries));
        });

        if (cleanupWork == null || cleanupWork.handledCount() == 0) {
            return 0;
        }

        for (String key : cleanupWork.archivesToDelete()) {
            importArchiveStorage.deleteIfExists(key);
        }
        for (StaleRecoveryWork recovery : cleanupWork.staleRecoveries()) {
            executePostTxStaleRecoveryCleanup(recovery);
        }
        return cleanupWork.handledCount();
    }

    ConfirmLeaseAcquisition acquireConfirmLeaseOrThrow(UUID batchId, UUID adminUserId, Instant now) {
        User admin = requireActiveAdmin(adminUserId);
        ImportBatch batch = importBatchRepository.findByIdForUpdate(batchId)
                .orElseThrow(() -> new ResourceNotFoundException("Import batch not found"));

        ImportBatchStatus status = batch.getStatus();
        if (status == ImportBatchStatus.COMPLETED) {
            if (batch.getResultJson() == null) {
                throw new IllegalStateException("Completed import batch is missing result_json payload");
            }
            return ConfirmLeaseAcquisition.idempotent(batch.getResultJson());
        }
        if (status == ImportBatchStatus.PREVIEW_FAILED) {
            throw new UnprocessableEntityException(
                    "IMPORT_BATCH_HAS_ERRORS",
                    "Import batch contains blocking validation errors and cannot be confirmed"
            );
        }
        if (status == ImportBatchStatus.CANCELLED) {
            throw new ConflictException("IMPORT_BATCH_CANCELLED", "Import batch has been cancelled");
        }
        if (status == ImportBatchStatus.EXPIRED) {
            throw new ConflictException("IMPORT_BATCH_EXPIRED", "Import batch has expired");
        }
        if (status == ImportBatchStatus.FAILED) {
            throw new ConflictException(
                    "IMPORT_BATCH_FAILED",
                    "Import batch previously failed: " + Objects.toString(batch.getFailureReason(), "unknown error")
            );
        }
        if (status == ImportBatchStatus.CONFIRMING) {
            if (batch.getConfirmLeaseExpiresAt() != null && batch.getConfirmLeaseExpiresAt().isAfter(now)) {
                throw new ConflictException(
                        "IMPORT_CONFIRM_IN_PROGRESS",
                        "Import batch confirmation is already in progress"
                );
            }
            StaleRecoveryWork staleRecovery = transitionStaleConfirmingBatchToFailed(batch);
            return ConfirmLeaseAcquisition.stale(staleRecovery);
        }
        if (status != ImportBatchStatus.PREVIEWED) {
            throw new ConflictException(
                    "IMPORT_STATE_CONFLICT",
                    "Import batch cannot be confirmed from status " + status
            );
        }

        if (!batch.getExpiresAt().isAfter(now)) {
            String expiredKey = batch.getStagingArchiveKey();
            batch.setStatus(ImportBatchStatus.EXPIRED);
            batch.setCanConfirm(false);
            batch.setStagingArchiveKey(null);
            importBatchRepository.saveAndFlush(batch);
            return ConfirmLeaseAcquisition.expired(expiredKey);
        }

        if (!batch.isCanConfirm() || batch.getErrorCount() > 0 || !batch.getErrorsJson().isEmpty() || batch.getTotalRecipes() <= 0) {
            throw new UnprocessableEntityException(
                    "IMPORT_BATCH_HAS_ERRORS",
                    "Import batch contains blocking validation errors and cannot be confirmed"
            );
        }
        if (batch.getStagingArchiveKey() == null) {
            throw new ConflictException(
                    "IMPORT_STAGING_ARCHIVE_UNAVAILABLE",
                    "Staged import archive is no longer available; please upload and preview again"
            );
        }

        List<ImportBatchItem> items = importBatchItemRepository.findAllByBatchIdOrderByRowNumberAsc(batchId);
        List<ConfirmItemPlan> itemPlans = new ArrayList<>(items.size());
        for (ImportBatchItem item : items) {
            if (item.getStatus() != ImportBatchItemStatus.VALID
                    || (item.getAction() != ImportBatchAction.CREATE && item.getAction() != ImportBatchAction.UPDATE)
                    || item.getNormalizedPayloadJson() == null) {
                throw new UnprocessableEntityException(
                        "IMPORT_BATCH_HAS_ERRORS",
                        "Import batch contains non-confirmable item at row " + item.getRowNumber()
                );
            }
            itemPlans.add(new ConfirmItemPlan(item.getId(), item.getRowNumber(), item.getRecipeCode(), item.getNormalizedPayloadJson()));
        }

        UUID attemptId = UUID.randomUUID();
        batch.setStatus(ImportBatchStatus.CONFIRMING);
        batch.setCanConfirm(false);
        batch.setConfirmedBy(admin);
        batch.setConfirmedAt(now);
        batch.setConfirmAttemptId(attemptId);
        batch.setConfirmLeaseExpiresAt(now.plusSeconds(properties.getConfirmingLeaseSeconds()));
        importBatchRepository.saveAndFlush(batch);

        return ConfirmLeaseAcquisition.acquired(
                attemptId,
                batch.getStagingArchiveKey(),
                batch.getArchiveSha256(),
                batch.getArchiveSizeBytes(),
                now,
                List.copyOf(itemPlans)
        );
    }

    boolean renewConfirmLeaseIfOwned(UUID batchId, UUID attemptId, Instant now) {
        if (batchId == null || attemptId == null || now == null) {
            return false;
        }
        Instant nextLeaseExpiry = now.plusSeconds(properties.getConfirmingLeaseSeconds());
        Integer updated = requiresNewTx.execute(status ->
                importBatchRepository.renewConfirmLeaseIfOwned(batchId, attemptId, now, nextLeaseExpiry)
        );
        return updated != null && updated == 1;
    }

    void persistUploadedMediaForItemIfOwned(
            UUID batchId,
            UUID itemId,
            UUID attemptId,
            List<UploadedImportMediaRecord> records,
            Instant now
    ) {
        requiresNewTx.executeWithoutResult(status -> {
            ImportBatch batch = importBatchRepository.findByIdForUpdate(batchId)
                    .orElseThrow(() -> new ResourceNotFoundException("Import batch not found"));
            assertOwnedActiveConfirmAttempt(batch, attemptId, now);

            ImportBatchItem item = importBatchItemRepository.findById(itemId)
                    .orElseThrow(() -> new ResourceNotFoundException("Import batch item not found"));
            if (!Objects.equals(item.getBatch().getId(), batchId)) {
                throw new ConflictException("IMPORT_CONFIRM_FENCING_CONFLICT", "Import item does not belong to target batch");
            }
            item.setUploadedMediaJson(records);
            batch.setConfirmLeaseExpiresAt(now.plusSeconds(properties.getConfirmingLeaseSeconds()));
            importBatchItemRepository.saveAndFlush(item);
            importBatchRepository.saveAndFlush(batch);
        });
    }

    ImportBatchResultPayload commitConfirmedRecipesAtomically(
            UUID batchId,
            UUID adminUserId,
            UUID attemptId,
            Instant confirmedAt,
            Map<UUID, Map<String, UploadedImportMediaRecord>> mediaByItemId
    ) {
        requireActiveAdmin(adminUserId);
        ImportBatch batch = importBatchRepository.findByIdForUpdate(batchId)
                .orElseThrow(() -> new ResourceNotFoundException("Import batch not found"));

        assertOwnedActiveConfirmAttempt(batch, attemptId, clock.instant());

        List<ImportBatchItem> sortedByCode = importBatchItemRepository.findAllByBatchIdOrderByRecipeCodeAsc(batchId);
        Map<UUID, ImportedRecipeOutcome> outcomesByItemId = new HashMap<>();

        for (ImportBatchItem item : sortedByCode) {
            NormalizedImportPayload payload = item.getNormalizedPayloadJson();
            if (payload == null) {
                throw new UnprocessableEntityException("IMPORT_PAYLOAD_MISSING", "Missing normalized import payload for row " + item.getRowNumber());
            }
            Map<String, UploadedImportMediaRecord> uploadedMap = mediaByItemId.getOrDefault(item.getId(), Map.of());
            ImportRecipeUpsertCommand command = buildUpsertCommand(payload, uploadedMap);

            final RecipeDetailResponse savedRecipe;
            if (item.getAction() == ImportBatchAction.CREATE) {
                savedRecipe = recipeService.importCreateRecipe(adminUserId, command);
                item.setTargetRecipeId(savedRecipe.id());
                item.setTargetRecipeVersion(savedRecipe.version());
            } else if (item.getAction() == ImportBatchAction.UPDATE) {
                savedRecipe = recipeService.importUpdateRecipe(
                        item.getTargetRecipeId(),
                        adminUserId,
                        item.getTargetRecipeVersion(),
                        command
                );
                item.setTargetRecipeVersion(savedRecipe.version());
            } else {
                throw new UnprocessableEntityException("IMPORT_INVALID_ACTION", "Unexpected import action: " + item.getAction());
            }

            item.setStatus(ImportBatchItemStatus.APPLIED);
            outcomesByItemId.put(item.getId(), new ImportedRecipeOutcome(
                    item.getRowNumber(),
                    savedRecipe.recipeCode(),
                    item.getAction(),
                    savedRecipe.id(),
                    savedRecipe.slug(),
                    savedRecipe.status().name(),
                    savedRecipe.version(),
                    uploadedMap.size()
            ));
        }

        int createdCount = 0;
        int updatedCount = 0;
        List<ImportedRecipeOutcome> orderedOutcomes = sortedByCode.stream()
                .sorted(Comparator.comparingInt(ImportBatchItem::getRowNumber))
                .map(item -> outcomesByItemId.get(item.getId()))
                .toList();
        for (ImportedRecipeOutcome outcome : orderedOutcomes) {
            if (outcome.action() == ImportBatchAction.CREATE) {
                createdCount++;
            } else if (outcome.action() == ImportBatchAction.UPDATE) {
                updatedCount++;
            }
        }

        Instant completedAt = clock.instant();
        ImportBatchResultPayload resultPayload = new ImportBatchResultPayload(
                batchId,
                ImportBatchStatus.COMPLETED,
                createdCount,
                updatedCount,
                0,
                confirmedAt != null ? confirmedAt.toString() : null,
                completedAt.toString(),
                orderedOutcomes
        );

        batch.setStatus(ImportBatchStatus.COMPLETED);
        batch.setCanConfirm(false);
        batch.setConfirmAttemptId(null);
        batch.setConfirmLeaseExpiresAt(null);
        batch.setCompletedAt(completedAt);
        batch.setResultJson(resultPayload);
        batch.setStagingArchiveKey(null);
        batch.setFailureReason(null);

        importBatchItemRepository.saveAll(sortedByCode);
        importBatchRepository.saveAndFlush(batch);
        return resultPayload;
    }

    private static void assertOwnedActiveConfirmAttempt(ImportBatch batch, UUID attemptId, Instant now) {
        if (batch.getStatus() != ImportBatchStatus.CONFIRMING) {
            throw new ConflictException(
                    "IMPORT_CONFIRM_FENCING_CONFLICT",
                    "Import batch is no longer in CONFIRMING state (current: " + batch.getStatus() + ")"
            );
        }
        if (attemptId == null || !Objects.equals(attemptId, batch.getConfirmAttemptId())) {
            throw new ConflictException(
                    "IMPORT_CONFIRM_FENCING_CONFLICT",
                    "Confirm attempt fencing token mismatch; ownership was transferred"
            );
        }
        if (batch.getConfirmLeaseExpiresAt() == null || !batch.getConfirmLeaseExpiresAt().isAfter(now)) {
            throw new ConflictException(
                    "IMPORT_CONFIRM_LEASE_EXPIRED",
                    "Import confirmation lease expired before commit; aborting stale attempt"
            );
        }
    }

    private static ImportRecipeUpsertCommand buildUpsertCommand(
            NormalizedImportPayload payload,
            Map<String, UploadedImportMediaRecord> uploadedMediaByPath
    ) {
        List<RecipeIngredientRequest> ingredients = payload.ingredients().stream()
                .map(ing -> new RecipeIngredientRequest(
                        ing.ingredientId(),
                        ing.ingredientName(),
                        ing.groupName(),
                        ing.quantity(),
                        ing.unit(),
                        ing.preparationNote(),
                        ing.optional(),
                        ing.sortOrder()
                ))
                .toList();

        List<CookingStepRequest> steps = payload.cookingSteps().stream()
                .map(step -> new CookingStepRequest(
                        step.stepNumber(),
                        step.title(),
                        step.instruction(),
                        step.durationSeconds(),
                        step.tip()
                ))
                .toList();

        List<RecipeImageRequest> images = payload.images().stream()
                .map(img -> {
                    UploadedImportMediaRecord uploaded = uploadedMediaByPath.get(img.normalizedZipPath());
                    if (uploaded == null) {
                        throw new IllegalStateException("Missing uploaded media record for path: " + img.normalizedZipPath());
                    }
                    return new RecipeImageRequest(
                            img.imageType(),
                            img.stepNumber(),
                            uploaded.publicId(),
                            uploaded.secureUrl(),
                            img.altText(),
                            img.primary(),
                            img.sortOrder()
                    );
                })
                .toList();

        RecipeNutritionRequest nutrition = null;
        if (payload.nutrition() != null) {
            nutrition = new RecipeNutritionRequest(
                    payload.nutrition().calories(),
                    payload.nutrition().proteinG(),
                    payload.nutrition().carbsG(),
                    payload.nutrition().fatG(),
                    payload.nutrition().fiberG(),
                    null,
                    null,
                    null
            );
        }

        return new ImportRecipeUpsertCommand(
                payload.recipeCode(),
                payload.title(),
                payload.explicitSlug(),
                payload.summary(),
                payload.description(),
                payload.categoryId(),
                payload.difficulty(),
                payload.prepTimeMinutes(),
                payload.cookTimeMinutes(),
                payload.servings(),
                ingredients,
                steps,
                images,
                nutrition,
                payload.tags(),
                payload.targetStatus()
        );
    }

    boolean markBatchFailedIfOwned(UUID batchId, UUID attemptId, String failureReason) {
        try {
            Boolean updated = requiresNewTx.execute(status -> {
                ImportBatch batch = importBatchRepository.findByIdForUpdate(batchId).orElse(null);
                if (batch == null
                        || batch.getStatus() != ImportBatchStatus.CONFIRMING
                        || attemptId == null
                        || !Objects.equals(attemptId, batch.getConfirmAttemptId())) {
                    return Boolean.FALSE;
                }
                batch.setStatus(ImportBatchStatus.FAILED);
                batch.setCanConfirm(false);
                batch.setConfirmAttemptId(null);
                batch.setConfirmLeaseExpiresAt(null);
                batch.setStagingArchiveKey(null);
                batch.setFailureReason(failureReason);

                List<ImportBatchItem> items = importBatchItemRepository.findAllByBatchIdOrderByRowNumberAsc(batchId);
                for (ImportBatchItem item : items) {
                    if (item.getStatus() != ImportBatchItemStatus.APPLIED && item.getStatus() != ImportBatchItemStatus.INVALID) {
                        item.setStatus(ImportBatchItemStatus.FAILED);
                    }
                }
                importBatchItemRepository.saveAll(items);
                importBatchRepository.saveAndFlush(batch);
                return Boolean.TRUE;
            });
            return Boolean.TRUE.equals(updated);
        } catch (RuntimeException dbEx) {
            log.warn("Failed marking import batchId={} as FAILED: {}", batchId, dbEx.getMessage());
            return false;
        }
    }

    private StaleRecoveryWork transitionStaleConfirmingBatchToFailed(ImportBatch batch) {
        String archiveKey = batch.getStagingArchiveKey();
        UUID staleAttemptId = batch.getConfirmAttemptId();
        UUID cleanupActorId = batch.getConfirmedBy() != null
                ? batch.getConfirmedBy().getId()
                : batch.getUploadedBy().getId();

        List<ImportBatchItem> items = importBatchItemRepository.findAllByBatchIdOrderByRowNumberAsc(batch.getId());
        List<UploadedImportMediaRecord> recordsToDiscard = new ArrayList<>();
        for (ImportBatchItem item : items) {
            for (UploadedImportMediaRecord mediaRecord : item.getUploadedMediaJson()) {
                if (mediaRecord.createdInBatch()
                        && mediaRecord.assetId() != null
                        && (staleAttemptId == null || mediaRecord.belongsToAttempt(staleAttemptId))) {
                    recordsToDiscard.add(mediaRecord);
                }
            }
            if (item.getStatus() != ImportBatchItemStatus.APPLIED && item.getStatus() != ImportBatchItemStatus.INVALID) {
                item.setStatus(ImportBatchItemStatus.FAILED);
            }
        }

        batch.setStatus(ImportBatchStatus.FAILED);
        batch.setCanConfirm(false);
        batch.setConfirmAttemptId(null);
        batch.setConfirmLeaseExpiresAt(null);
        batch.setStagingArchiveKey(null);
        batch.setFailureReason("Confirmation lease expired prior to completion; orphaned staged media cleaned up");
        importBatchItemRepository.saveAll(items);
        importBatchRepository.saveAndFlush(batch);

        return new StaleRecoveryWork(cleanupActorId, archiveKey, List.copyOf(recordsToDiscard));
    }

    private void executePostTxStaleRecoveryCleanup(StaleRecoveryWork work) {
        if (work.archiveKey() != null) {
            importArchiveStorage.deleteIfExists(work.archiveKey());
        }
        discardBatchStagedAssetsSafely(work.actorId(), work.mediaRecords());
    }

    private void discardBatchStagedAssetsSafely(UUID actorId, List<UploadedImportMediaRecord> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        for (UploadedImportMediaRecord record : records) {
            if (!record.createdInBatch() || record.assetId() == null) {
                continue;
            }
            try {
                mediaService.discardStagedAsset(actorId, true, record.assetId());
            } catch (RuntimeException ex) {
                log.warn(
                        "Failed discarding staged import assetId={} publicId={}: {}",
                        record.assetId(),
                        record.publicId(),
                        ex.getMessage()
                );
            }
        }
    }

    private User requireActiveAdmin(UUID adminUserId) {
        if (adminUserId == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        User user = userRepository.findByIdAndDeletedAtIsNull(adminUserId)
                .orElseThrow(() -> new UnauthorizedException("Authenticated admin user not found or deleted"));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new ForbiddenException("ACCOUNT_NOT_ACTIVE", "Administrator account is not active");
        }
        return user;
    }

    private static String sanitizeFilenameForMetadata(String rawFilename) {
        if (rawFilename == null || rawFilename.isBlank()) {
            return "import.zip";
        }
        String normalized = rawFilename.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        String baseName = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        String trimmed = baseName.trim();
        if (trimmed.isEmpty()) {
            return "import.zip";
        }
        return trimmed.length() > MAX_FILENAME_LENGTH ? trimmed.substring(0, MAX_FILENAME_LENGTH) : trimmed;
    }

    private static String summarizeFailureReason(Throwable ex) {
        String raw = ex.getMessage();
        String base = raw == null || raw.isBlank() ? ex.getClass().getSimpleName() : raw.trim();
        return base.length() > MAX_FAILURE_REASON_LENGTH ? base.substring(0, MAX_FAILURE_REASON_LENGTH) : base;
    }

    private static ImportBatchSummaryResponse toSummaryResponse(ImportBatch batch) {
        return new ImportBatchSummaryResponse(
                batch.getId(),
                batch.getStatus(),
                batch.getOriginalFilename(),
                batch.getArchiveSha256(),
                batch.getArchiveSizeBytes(),
                batch.getTotalRecipes(),
                batch.getValidCount(),
                batch.getWarningCount(),
                batch.getErrorCount(),
                batch.getErrorsJson().size(),
                batch.isCanConfirm(),
                batch.getUploadedBy().getId(),
                batch.getUploadedBy().getEmail(),
                batch.getConfirmedBy() != null ? batch.getConfirmedBy().getId() : null,
                batch.getConfirmedBy() != null ? batch.getConfirmedBy().getEmail() : null,
                batch.getExpiresAt(),
                batch.getConfirmedAt(),
                batch.getCompletedAt(),
                batch.getCancelledAt(),
                batch.getFailureReason(),
                batch.getVersion(),
                batch.getCreatedAt(),
                batch.getUpdatedAt()
        );
    }

    private static ImportBatchDetailResponse toDetailResponse(ImportBatch batch, List<ImportBatchItem> items) {
        int createCount = 0;
        int updateCount = 0;
        int errorItemCount = 0;
        List<ImportBatchItemResponse> itemResponses = new ArrayList<>(items.size());

        for (ImportBatchItem item : items) {
            switch (item.getAction()) {
                case CREATE -> createCount++;
                case UPDATE -> updateCount++;
                case ERROR -> errorItemCount++;
            }
            NormalizedImportPayload payload = item.getNormalizedPayloadJson();
            itemResponses.add(new ImportBatchItemResponse(
                    item.getId(),
                    item.getRowNumber(),
                    item.getRecipeCode(),
                    item.getTitle(),
                    item.getAction(),
                    item.getStatus(),
                    item.getTargetRecipeId(),
                    item.getTargetRecipeVersion(),
                    item.getTargetStatus(),
                    payload != null ? payload.ingredients().size() : 0,
                    payload != null ? payload.cookingSteps().size() : 0,
                    payload != null ? payload.images().size() : 0,
                    item.getErrorsJson(),
                    item.getWarningsJson()
            ));
        }

        return new ImportBatchDetailResponse(
                batch.getId(),
                batch.getStatus(),
                batch.getOriginalFilename(),
                batch.getArchiveSha256(),
                batch.getArchiveSizeBytes(),
                batch.getTotalRecipes(),
                createCount,
                updateCount,
                errorItemCount,
                batch.getValidCount(),
                batch.getWarningCount(),
                batch.getErrorCount(),
                batch.isCanConfirm(),
                batch.getUploadedBy().getId(),
                batch.getUploadedBy().getEmail(),
                batch.getConfirmedBy() != null ? batch.getConfirmedBy().getId() : null,
                batch.getConfirmedBy() != null ? batch.getConfirmedBy().getEmail() : null,
                batch.getExpiresAt(),
                batch.getConfirmedAt(),
                batch.getCompletedAt(),
                batch.getCancelledAt(),
                batch.getFailureReason(),
                batch.getVersion(),
                batch.getCreatedAt(),
                batch.getUpdatedAt(),
                batch.getErrorsJson(),
                List.copyOf(itemResponses),
                batch.getResultJson()
        );
    }

    record ConfirmLeaseAcquisition(
            ImportBatchResultPayload idempotentResult,
            StaleRecoveryWork staleRecovery,
            String expiredArchiveKeyToDelete,
            UUID attemptId,
            String stagingArchiveKey,
            String archiveSha256,
            long archiveSizeBytes,
            Instant confirmedAt,
            List<ConfirmItemPlan> items
    ) {
        static ConfirmLeaseAcquisition idempotent(ImportBatchResultPayload result) {
            return new ConfirmLeaseAcquisition(result, null, null, null, null, null, 0L, null, List.of());
        }

        static ConfirmLeaseAcquisition stale(StaleRecoveryWork recovery) {
            return new ConfirmLeaseAcquisition(null, recovery, null, null, null, null, 0L, null, List.of());
        }

        static ConfirmLeaseAcquisition expired(String archiveKey) {
            return new ConfirmLeaseAcquisition(null, null, archiveKey, null, null, null, 0L, null, List.of());
        }

        static ConfirmLeaseAcquisition acquired(
                UUID attemptId,
                String stagingArchiveKey,
                String archiveSha256,
                long archiveSizeBytes,
                Instant confirmedAt,
                List<ConfirmItemPlan> items
        ) {
            return new ConfirmLeaseAcquisition(
                    null,
                    null,
                    null,
                    attemptId,
                    stagingArchiveKey,
                    archiveSha256,
                    archiveSizeBytes,
                    confirmedAt,
                    items
            );
        }
    }

    record ConfirmItemPlan(
            UUID itemId,
            int rowNumber,
            String recipeCode,
            NormalizedImportPayload payload
    ) {
    }

    private record CancelOutcome(
            ImportBatchDetailResponse detailResponse,
            String archiveKeyToDelete,
            boolean expired
    ) {
    }

    private record StaleRecoveryWork(
            UUID actorId,
            String archiveKey,
            List<UploadedImportMediaRecord> mediaRecords
    ) {
    }

    private record CleanupWorkBatch(
            int handledCount,
            List<String> archivesToDelete,
            List<StaleRecoveryWork> staleRecoveries
    ) {
        static CleanupWorkBatch empty() {
            return new CleanupWorkBatch(0, List.of(), List.of());
        }
    }
}
