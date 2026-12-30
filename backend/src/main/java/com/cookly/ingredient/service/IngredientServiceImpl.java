package com.cookly.ingredient.service;

import com.cookly.ingredient.dto.IngredientDashboardStatistics;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.util.NormalizationUtils;
import com.cookly.common.util.PaginationUtils;
import com.cookly.common.util.PostgresConstraintUtils;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.dto.IngredientSummaryResponse;
import com.cookly.ingredient.dto.UpdateIngredientRequest;
import com.cookly.ingredient.entity.Ingredient;
import com.cookly.ingredient.entity.IngredientGroup;
import com.cookly.ingredient.mapper.IngredientMapper;
import com.cookly.ingredient.repository.IngredientRepository;
import com.cookly.ingredient.repository.IngredientSpecifications;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.service.MediaAssetBindingService;
import com.cookly.media.service.ResolvedCatalogImage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class IngredientServiceImpl implements IngredientService {

    private static final double DEFAULT_TRGM_MIN_SIMILARITY = 0.2d;
    private static final double DISABLED_TRGM_SIMILARITY = 1.1d;
    private static final int MIN_SEARCH_KEYWORD_LENGTH = 2;
    private static final int MAX_SEARCH_KEYWORD_LENGTH = 100;
    private static final int MIN_FUZZY_TRIGRAM_LENGTH = 3;
    private static final int MAX_ALLOWED_UNITS = 30;
    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Z0-9][A-Z0-9_-]*$");
    private static final Pattern GROUP_PATTERN = Pattern.compile("^[A-Z0-9][A-Z0-9_]*$");
    private static final Sort DEFAULT_SORT = Sort.by(Sort.Order.asc("name"));
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of(
            "name", "code", "ingredientGroup", "active", "createdAt", "updatedAt"
    );

    private final IngredientRepository ingredientRepository;
    private final IngredientMapper ingredientMapper;
    private final Clock clock;
    private final List<IngredientDeletionGuard> deletionGuards;
    private final MediaAssetBindingService mediaAssetBindingService;

    public IngredientServiceImpl(
            IngredientRepository ingredientRepository,
            IngredientMapper ingredientMapper,
            Clock clock
    ) {
        this(ingredientRepository, ingredientMapper, clock, List.of(), null);
    }

    public IngredientServiceImpl(
            IngredientRepository ingredientRepository,
            IngredientMapper ingredientMapper,
            Clock clock,
            List<IngredientDeletionGuard> deletionGuards
    ) {
        this(ingredientRepository, ingredientMapper, clock, deletionGuards, null);
    }

    @Autowired
    public IngredientServiceImpl(
            IngredientRepository ingredientRepository,
            IngredientMapper ingredientMapper,
            Clock clock,
            List<IngredientDeletionGuard> deletionGuards,
            MediaAssetBindingService mediaAssetBindingService
    ) {
        this.ingredientRepository = Objects.requireNonNull(ingredientRepository, "ingredientRepository must not be null");
        this.ingredientMapper = Objects.requireNonNull(ingredientMapper, "ingredientMapper must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.deletionGuards = deletionGuards == null ? List.of() : List.copyOf(deletionGuards);
        this.mediaAssetBindingService = mediaAssetBindingService;
    }

    @Override
    @Transactional
    public IngredientResponse create(CreateIngredientRequest request) {
        return create(null, request);
    }

    @Override
    @Transactional
    public IngredientResponse create(UUID adminActorId, CreateIngredientRequest request) {
        Objects.requireNonNull(request, "CreateIngredientRequest must not be null");

        String normalizedCode = normalizeAndValidateCode(request.code());
        String displayName = normalizeAndValidateName(request.name());
        String normalizedName = deriveNormalizedNameOrThrow(displayName);
        String group = normalizeGroupOrDefault(request.ingredientGroup());
        String defaultUnit = normalizeAndValidateUnit(request.defaultUnit(), "defaultUnit");
        List<String> allowedUnits = normalizeAllowedUnits(defaultUnit, request.allowedUnits());
        String rawImageUrl = NormalizationUtils.normalizeHttpUrl(request.imageUrl(), "imageUrl");
        String rawImagePublicId = NormalizationUtils.trimToNull(request.imagePublicId(), 255, "imagePublicId");
        boolean active = request.active() == null || request.active();

        assertUniqueForCreate(normalizedCode, normalizedName);

        ResolvedCatalogImage resolvedImage = mediaAssetBindingService != null
                ? mediaAssetBindingService.resolveCatalogImageForCreate(
                        adminActorId,
                        true,
                        MediaAssetScope.INGREDIENT_IMAGE,
                        rawImagePublicId,
                        rawImageUrl
                )
                : new ResolvedCatalogImage(rawImagePublicId, rawImageUrl);

        Ingredient ingredient = new Ingredient(
                normalizedCode,
                displayName,
                normalizedName,
                group,
                defaultUnit,
                allowedUnits,
                resolvedImage.imageUrl(),
                resolvedImage.publicId(),
                active
        );
        Ingredient saved = persistIngredient(ingredient);
        return ingredientMapper.toResponse(saved);
    }

    @Override
    @Transactional
    public IngredientResponse update(UUID ingredientId, UpdateIngredientRequest request) {
        return update(null, ingredientId, request);
    }

    @Override
    @Transactional
    public IngredientResponse update(UUID adminActorId, UUID ingredientId, UpdateIngredientRequest request) {
        Objects.requireNonNull(request, "UpdateIngredientRequest must not be null");
        if (ingredientId == null) {
            throw new BadRequestException("Ingredient ID must not be null");
        }
        Ingredient ingredient = ingredientRepository.findByIdAndDeletedAtIsNullForUpdate(ingredientId)
                .orElseThrow(() -> new ResourceNotFoundException("Ingredient not found"));

        String normalizedCode = normalizeAndValidateCode(request.code());
        String displayName = normalizeAndValidateName(request.name());
        String normalizedName = deriveNormalizedNameOrThrow(displayName);
        String group = normalizeGroupOrDefault(request.ingredientGroup());
        String defaultUnit = normalizeAndValidateUnit(request.defaultUnit(), "defaultUnit");
        List<String> allowedUnits = normalizeAllowedUnits(defaultUnit, request.allowedUnits());
        String rawImageUrl = NormalizationUtils.normalizeHttpUrl(request.imageUrl(), "imageUrl");
        String rawImagePublicId = NormalizationUtils.trimToNull(request.imagePublicId(), 255, "imagePublicId");
        boolean active = request.active() != null ? request.active() : ingredient.isActive();

        assertUniqueForUpdate(ingredient.getId(), normalizedCode, normalizedName);

        String previousPublicId = NormalizationUtils.trimToNull(ingredient.getImagePublicId());
        ResolvedCatalogImage resolvedImage = mediaAssetBindingService != null
                ? mediaAssetBindingService.resolveCatalogImageForUpdate(
                        adminActorId,
                        true,
                        MediaAssetScope.INGREDIENT_IMAGE,
                        previousPublicId,
                        ingredient.getImageUrl(),
                        rawImagePublicId,
                        rawImageUrl
                )
                : new ResolvedCatalogImage(rawImagePublicId, rawImageUrl);

        ingredient.setCode(normalizedCode);
        ingredient.setName(displayName);
        ingredient.setNormalizedName(normalizedName);
        ingredient.setIngredientGroup(group);
        ingredient.setDefaultUnit(defaultUnit);
        ingredient.setAllowedUnits(allowedUnits);
        ingredient.setImageUrl(resolvedImage.imageUrl());
        ingredient.setImagePublicId(resolvedImage.publicId());
        ingredient.setActive(active);

        Ingredient saved = persistIngredient(ingredient);
        if (mediaAssetBindingService != null
                && previousPublicId != null
                && !Objects.equals(previousPublicId, saved.getImagePublicId())) {
            mediaAssetBindingService.releaseRemovedAssets(List.of(previousPublicId));
        }
        return ingredientMapper.toResponse(saved);
    }

    @Override
    @Transactional
    public IngredientResponse updateStatus(UUID ingredientId, boolean active) {
        Ingredient ingredient = findNonDeletedOrThrow(ingredientId);
        ingredient.setActive(active);
        Ingredient saved = persistIngredient(ingredient);
        return ingredientMapper.toResponse(saved);
    }

    @Override
    @Transactional
    public void softDelete(UUID ingredientId) {
        if (ingredientId == null) {
            throw new BadRequestException("Ingredient ID must not be null");
        }
        Ingredient ingredient = ingredientRepository.findByIdAndDeletedAtIsNullForUpdate(ingredientId)
                .orElseThrow(() -> new ResourceNotFoundException("Ingredient not found"));
        for (IngredientDeletionGuard guard : deletionGuards) {
            guard.assertCanSoftDelete(ingredient.getId());
        }
        ingredient.softDelete(clock.instant());
        ingredientRepository.saveAndFlush(ingredient);
    }

    @Override
    @Transactional(readOnly = true)
    public IngredientResponse getById(UUID ingredientId) {
        return ingredientMapper.toResponse(findNonDeletedOrThrow(ingredientId));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<IngredientSummaryResponse> searchActiveIngredients(
            String keyword,
            String ingredientGroup,
            Pageable pageable
    ) {
        return executeSearch(keyword, ingredientGroup, Boolean.TRUE, true, pageable)
                .map(ingredientMapper::toSummaryResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<IngredientResponse> searchIngredients(
            String keyword,
            String ingredientGroup,
            Boolean active,
            Pageable pageable
    ) {
        boolean activeOnly = Boolean.TRUE.equals(active);
        if (keyword != null && !keyword.isBlank() && Boolean.FALSE.equals(active)) {
            // Admin filtering explicitly for inactive rows with keyword uses Specification in memory-safe SQL
            // because searchByKeywordTrgm applies activeOnly OR all non-deleted rows.
            Pageable sortedPageable = PaginationUtils.normalizePageable(
                    pageable, DEFAULT_SORT, ALLOWED_SORT_FIELDS, "ingredient");
            String normalizedGroup = normalizeOptionalGroupFilter(ingredientGroup);
            return executeKeywordFilteredInactiveOnly(keyword, normalizedGroup, sortedPageable)
                    .map(ingredientMapper::toResponse);
        }
        return executeSearch(keyword, ingredientGroup, active, activeOnly, pageable)
                .map(ingredientMapper::toResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public Ingredient requireUsableIngredient(UUID ingredientId) {
        if (ingredientId == null) {
            throw new BadRequestException("Ingredient ID must not be null");
        }
        Ingredient ingredient = findNonDeletedOrThrow(ingredientId);
        if (!ingredient.isActive()) {
            throw new BadRequestException("INGREDIENT_INACTIVE", "Ingredient is currently inactive");
        }
        return ingredient;
    }

    @Override
    @Transactional
    public Ingredient requireUsableIngredientForReference(UUID ingredientId) {
        if (ingredientId == null) {
            throw new BadRequestException("Ingredient ID must not be null");
        }
        Ingredient ingredient = ingredientRepository.findByIdAndDeletedAtIsNullForShare(ingredientId)
                .orElseThrow(() -> new ResourceNotFoundException("Ingredient not found"));
        if (!ingredient.isActive()) {
            throw new BadRequestException("INGREDIENT_INACTIVE", "Ingredient is currently inactive");
        }
        return ingredient;
    }

    @Override
    @Transactional(readOnly = true)
    public Ingredient requireUsableIngredientByCode(String code) {
        String normalizedCode = NormalizationUtils.normalizeCode(code);
        if (normalizedCode == null) {
            throw new BadRequestException("Ingredient code must not be blank");
        }
        Ingredient ingredient = ingredientRepository.findByCodeIgnoreCaseAndDeletedAtIsNull(normalizedCode)
                .orElseThrow(() -> new ResourceNotFoundException("Ingredient not found for code: " + normalizedCode));
        if (!ingredient.isActive()) {
            throw new BadRequestException("INGREDIENT_INACTIVE", "Ingredient is currently inactive: " + normalizedCode);
        }
        return ingredient;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Ingredient> findUsableByCodes(Collection<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return Map.of();
        }
        Set<String> upperCodes = new LinkedHashSet<>();
        for (String raw : codes) {
            String normalized = NormalizationUtils.normalizeCode(raw);
            if (normalized != null) {
                upperCodes.add(normalized);
            }
        }
        if (upperCodes.isEmpty()) {
            return Map.of();
        }
        return ingredientRepository.findAllActiveByUpperCodes(upperCodes).stream()
                .collect(Collectors.toMap(
                        ingredient -> ingredient.getCode().toUpperCase(Locale.ROOT),
                        Function.identity()
                ));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Ingredient> findNonDeletedByCodes(Collection<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return Map.of();
        }
        Set<String> upperCodes = new LinkedHashSet<>();
        for (String raw : codes) {
            String normalized = NormalizationUtils.normalizeCode(raw);
            if (normalized != null) {
                upperCodes.add(normalized);
            }
        }
        if (upperCodes.isEmpty()) {
            return Map.of();
        }
        return ingredientRepository.findAllNonDeletedByUpperCodes(upperCodes).stream()
                .collect(Collectors.toMap(
                        ingredient -> ingredient.getCode().toUpperCase(Locale.ROOT),
                        Function.identity()
                ));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Ingredient> findUsableByIds(Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        Set<UUID> validIds = ids.stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (validIds.isEmpty()) {
            return Map.of();
        }
        return ingredientRepository.findAllActiveByIds(validIds).stream()
                .collect(Collectors.toMap(Ingredient::getId, Function.identity()));
    }

    @Override
    @Transactional
    public Map<UUID, Ingredient> findUsableByIdsForReference(Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        // Sort lexicographically to match PostgreSQL unsigned uuid ORDER BY id ASC lock acquisition order.
        List<UUID> sortedIds = ids.stream()
                .filter(Objects::nonNull)
                .distinct()
                .sorted(Comparator.comparing(UUID::toString))
                .toList();
        if (sortedIds.isEmpty()) {
            return Map.of();
        }
        return ingredientRepository.findAllActiveByIdsForShare(sortedIds).stream()
                .collect(Collectors.toMap(
                        Ingredient::getId,
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
    }

    private Page<Ingredient> executeSearch(
            String keyword,
            String ingredientGroup,
            Boolean activeFilter,
            boolean activeOnly,
            Pageable pageable
    ) {
        String normalizedGroup = normalizeOptionalGroupFilter(ingredientGroup);
        String trimmedKeyword = NormalizationUtils.collapseWhitespace(keyword);

        if (trimmedKeyword == null) {
            Pageable sortedPageable = PaginationUtils.normalizePageable(
                    pageable, DEFAULT_SORT, ALLOWED_SORT_FIELDS, "ingredient");
            return ingredientRepository.findAll(
                    IngredientSpecifications.buildFilter(normalizedGroup, activeFilter),
                    sortedPageable
            );
        }

        KeywordSearchInput searchInput = validateAndPrepareKeyword(trimmedKeyword);
        String groupFilterParam = normalizedGroup == null ? "" : normalizedGroup;
        // Disable pg_trgm similarity matching on 2-character Vietnamese words (e.g. "ga", "bo", "ot")
        // so exact substring matches still succeed without overly broad fuzzy matches.
        double effectiveMinSimilarity = searchInput.effectiveNameQuery().length() >= MIN_FUZZY_TRIGRAM_LENGTH
                ? DEFAULT_TRGM_MIN_SIMILARITY
                : DISABLED_TRGM_SIMILARITY;

        Pageable unsortedPageable = PaginationUtils.normalizeUnsortedPageable(pageable);
        return ingredientRepository.searchByKeywordTrgm(
                searchInput.effectiveNameQuery(),
                searchInput.escapedNameLike(),
                searchInput.rawLowerQuery(),
                searchInput.escapedCodeLike(),
                groupFilterParam,
                activeOnly,
                effectiveMinSimilarity,
                unsortedPageable
        );
    }

    private Page<Ingredient> executeKeywordFilteredInactiveOnly(
            String keyword,
            String normalizedGroup,
            Pageable pageable
    ) {
        String trimmedKeyword = NormalizationUtils.collapseWhitespace(keyword);
        KeywordSearchInput searchInput = validateAndPrepareKeyword(trimmedKeyword);
        String namePattern = "%" + searchInput.escapedNameLike() + "%";
        String codePattern = "%" + searchInput.escapedCodeLike() + "%";

        return ingredientRepository.findAll(
                IngredientSpecifications.buildFilter(normalizedGroup, Boolean.FALSE).and((root, query, cb) -> cb.or(
                        cb.like(cb.lower(root.get("normalizedName")), namePattern, '\\'),
                        cb.like(cb.lower(root.get("code")), codePattern, '\\')
                )),
                pageable
        );
    }

    private KeywordSearchInput validateAndPrepareKeyword(String trimmedKeyword) {
        if (trimmedKeyword.length() < MIN_SEARCH_KEYWORD_LENGTH) {
            throw new BadRequestException(
                    "SEARCH_KEYWORD_TOO_SHORT",
                    "Search keyword must be at least " + MIN_SEARCH_KEYWORD_LENGTH + " characters"
            );
        }
        if (trimmedKeyword.length() > MAX_SEARCH_KEYWORD_LENGTH) {
            throw new BadRequestException(
                    "SEARCH_KEYWORD_TOO_LONG",
                    "Search keyword must not exceed " + MAX_SEARCH_KEYWORD_LENGTH + " characters"
            );
        }

        String rawLowerQuery = trimmedKeyword.toLowerCase(Locale.ROOT);
        String normalizedQuery = NormalizationUtils.normalizeSearchText(trimmedKeyword);
        if (normalizedQuery != null && normalizedQuery.length() < MIN_SEARCH_KEYWORD_LENGTH) {
            throw new BadRequestException(
                    "SEARCH_KEYWORD_TOO_SHORT",
                    "Search keyword must contain at least " + MIN_SEARCH_KEYWORD_LENGTH + " alphanumeric characters"
            );
        }
        String effectiveNameQuery = normalizedQuery != null ? normalizedQuery : rawLowerQuery;
        return new KeywordSearchInput(
                effectiveNameQuery,
                NormalizationUtils.escapeSqlLike(effectiveNameQuery),
                rawLowerQuery,
                NormalizationUtils.escapeSqlLike(rawLowerQuery)
        );
    }

    private record KeywordSearchInput(
            String effectiveNameQuery,
            String escapedNameLike,
            String rawLowerQuery,
            String escapedCodeLike
    ) {
    }

    private Ingredient findNonDeletedOrThrow(UUID ingredientId) {
        if (ingredientId == null) {
            throw new BadRequestException("Ingredient ID must not be null");
        }
        return ingredientRepository.findByIdAndDeletedAtIsNull(ingredientId)
                .orElseThrow(() -> new ResourceNotFoundException("Ingredient not found"));
    }

    private void assertUniqueForCreate(String code, String normalizedName) {
        if (ingredientRepository.existsByCodeIgnoreCaseAndDeletedAtIsNull(code)) {
            throw new DuplicateResourceException("INGREDIENT_CODE_ALREADY_EXISTS", "Ingredient code already exists");
        }
        if (ingredientRepository.existsByNormalizedNameIgnoreCaseAndDeletedAtIsNull(normalizedName)) {
            throw new DuplicateResourceException(
                    "INGREDIENT_NAME_ALREADY_EXISTS",
                    "An active ingredient with the same normalized name already exists"
            );
        }
    }

    private void assertUniqueForUpdate(UUID ingredientId, String code, String normalizedName) {
        if (ingredientRepository.existsByCodeIgnoreCaseAndDeletedAtIsNullAndIdNot(code, ingredientId)) {
            throw new DuplicateResourceException("INGREDIENT_CODE_ALREADY_EXISTS", "Ingredient code already exists");
        }
        if (ingredientRepository.existsByNormalizedNameIgnoreCaseAndDeletedAtIsNullAndIdNot(normalizedName, ingredientId)) {
            throw new DuplicateResourceException(
                    "INGREDIENT_NAME_ALREADY_EXISTS",
                    "An active ingredient with the same normalized name already exists"
            );
        }
    }

    private Ingredient persistIngredient(Ingredient ingredient) {
        try {
            return ingredientRepository.saveAndFlush(ingredient);
        } catch (DataIntegrityViolationException ex) {
            String constraint = PostgresConstraintUtils.findUniqueConstraintViolationName(ex).orElse("");
            switch (constraint) {
                case "uq_ingredients_code_active" -> throw new DuplicateResourceException(
                        "INGREDIENT_CODE_ALREADY_EXISTS", "Ingredient code already exists");
                case "uq_ingredients_normalized_name_active" -> throw new DuplicateResourceException(
                        "INGREDIENT_NAME_ALREADY_EXISTS",
                        "An active ingredient with the same normalized name already exists");
                default -> throw ex;
            }
        }
    }

    private String normalizeAndValidateCode(String rawCode) {
        String code = NormalizationUtils.normalizeCode(rawCode);
        if (code == null) {
            throw new BadRequestException("Ingredient code must not be blank");
        }
        if (code.length() > 60) {
            throw new BadRequestException("Ingredient code must not exceed 60 characters");
        }
        if (!CODE_PATTERN.matcher(code).matches()) {
            throw new BadRequestException(
                    "INGREDIENT_CODE_INVALID",
                    "Ingredient code may only contain letters, digits, underscores, and hyphens"
            );
        }
        return code;
    }

    private String normalizeAndValidateName(String rawName) {
        String name = NormalizationUtils.collapseWhitespace(rawName);
        if (name == null) {
            throw new BadRequestException("Ingredient name must not be blank");
        }
        if (name.length() > 120) {
            throw new BadRequestException("Ingredient name must not exceed 120 characters");
        }
        return NormalizationUtils.rejectHtmlMarkup(name, "name");
    }

    private String deriveNormalizedNameOrThrow(String displayName) {
        String normalizedName = NormalizationUtils.normalizeSearchText(displayName);
        if (normalizedName == null || normalizedName.length() > 120) {
            throw new BadRequestException(
                    "INVALID_INGREDIENT_NAME",
                    "Ingredient name must contain valid alphanumeric text within 120 characters"
            );
        }
        return normalizedName;
    }

    private String normalizeGroupOrDefault(String rawGroup) {
        String normalized = normalizeGroupToken(rawGroup);
        return normalized != null ? normalized : IngredientGroup.OTHER.name();
    }

    private String normalizeOptionalGroupFilter(String rawGroup) {
        return normalizeGroupToken(rawGroup);
    }

    private String normalizeGroupToken(String rawGroup) {
        String trimmed = NormalizationUtils.trimToNull(rawGroup);
        if (trimmed == null) {
            return null;
        }
        String canonical = trimmed.replace('-', '_').toUpperCase(Locale.ROOT);
        if (canonical.length() > 60 || !GROUP_PATTERN.matcher(canonical).matches()) {
            throw new BadRequestException(
                    "INVALID_INGREDIENT_GROUP",
                    "Ingredient group may only contain letters, digits, underscores, and hyphens within 60 characters"
            );
        }
        return canonical;
    }

    private String normalizeAndValidateUnit(String rawUnit, String fieldName) {
        String unit = NormalizationUtils.collapseWhitespace(rawUnit);
        if (unit == null) {
            throw new BadRequestException(fieldName + " must not be blank");
        }
        if (unit.length() > 30) {
            throw new BadRequestException(fieldName + " must not exceed 30 characters");
        }
        return NormalizationUtils.rejectHtmlMarkup(unit, fieldName);
    }

    private List<String> normalizeAllowedUnits(String defaultUnit, List<String> rawAllowedUnits) {
        Map<String, String> deduplicated = new LinkedHashMap<>();
        // Always include defaultUnit first so recipes and shopping-list aggregation stay consistent.
        deduplicated.put(defaultUnit.toLowerCase(Locale.ROOT), defaultUnit);

        if (rawAllowedUnits != null) {
            for (String rawItem : rawAllowedUnits) {
                String unit = normalizeAndValidateUnit(rawItem, "allowedUnits entry");
                deduplicated.putIfAbsent(unit.toLowerCase(Locale.ROOT), unit);
                if (deduplicated.size() > MAX_ALLOWED_UNITS) {
                    throw new BadRequestException("Allowed units list must not exceed " + MAX_ALLOWED_UNITS + " entries");
                }
            }
        }
        return List.copyOf(deduplicated.values());
    }

    @Override
    @Transactional(readOnly = true)
    public IngredientDashboardStatistics getAdminIngredientStatistics() {
        IngredientRepository.IngredientAggregateCountsProjection counts =
                ingredientRepository.fetchDashboardAggregateCounts();
        return new IngredientDashboardStatistics(
                counts.getTotalCount(),
                counts.getActiveCount(),
                counts.getInactiveCount()
        );
    }
}
